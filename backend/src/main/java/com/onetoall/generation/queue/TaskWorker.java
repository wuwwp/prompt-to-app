package com.onetoall.generation.queue;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.service.EditService;
import com.onetoall.generation.service.GenerationService;
import com.onetoall.generation.service.TaskService;
import com.onetoall.generation.sse.GenerationSink;
import com.onetoall.generation.sse.SseGenerationSink;
import com.onetoall.generation.sse.TaskEventStore;
import com.onetoall.quota.service.QuotaService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 后台任务消费者：从 Redis Stream 取任务执行，与 SSE 连接完全解耦。
 * 崩溃恢复靠三件事：状态扫描重投排队任务、存活键判失联、配额结算标记防重复。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskWorker {

    private static final Duration BLOCK = Duration.ofSeconds(2);
    private static final Duration ALIVE_REFRESH = Duration.ofSeconds(20);
    private static final Duration STALE_PENDING = Duration.ofMinutes(5);
    private static final int SWEEP_LIMIT = 20;

    private final TaskQueue queue;
    private final TaskRuntime taskRuntime;
    private final TaskService taskService;
    private final QuotaService quotaService;
    private final GenerationService generationService;
    private final EditService editService;
    private final TaskEventStore eventStore;
    private final StringRedisTemplate redis;
    private final AppProperties properties;

    private final AtomicBoolean stopped = new AtomicBoolean();
    private final List<Thread> threads = new ArrayList<>();
    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "task-worker-scheduler");
                thread.setDaemon(true);
                return thread;
            });

    private String consumerPrefix;

    @PostConstruct
    public void start() {
        try {
            queue.ensureGroup();
        } catch (RuntimeException ex) {
            // Redis 暂时不可用不能让整个应用起不来；消费者稍后会自己重试
            log.warn("failed to ensure task group at startup: {}", ex.toString());
        }
        consumerPrefix = consumerPrefix();
        int consumers = Math.max(1, properties.queue().consumers());
        for (int i = 0; i < consumers; i++) {
            String name = consumerPrefix + "-" + i;
            Thread thread = new Thread(() -> consume(name), "task-worker-" + i);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
        scheduler.scheduleWithFixedDelay(this::sweepSafely, 10, 15, TimeUnit.SECONDS);
        log.info("task worker started, consumers={}", consumers);
    }

    @PreDestroy
    public void stop() {
        stopped.set(true);
        for (Thread thread : threads) {
            thread.interrupt();
        }
        scheduler.shutdownNow();
    }

    private void consume(String consumer) {
        StreamReadOptions options = StreamReadOptions.empty().count(1).block(BLOCK);
        while (!stopped.get()) {
            try {
                List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(
                        Consumer.from(TaskQueue.GROUP, consumer), options,
                        StreamOffset.create(TaskQueue.STREAM_KEY, ReadOffset.lastConsumed()));
                if (records == null) {
                    continue;
                }
                for (MapRecord<String, Object, Object> record : records) {
                    try {
                        Long taskId = taskIdOf(record);
                        if (taskId != null) {
                            handle(taskId);
                        }
                    } finally {
                        acknowledge(record.getId());
                    }
                }
            } catch (RuntimeException ex) {
                if (!stopped.get()) {
                    // Redis 短暂不可用或消费组被清空：稍后重试，任务本身还在数据库里
                    log.warn("task consumer {} read failed: {}", consumer, ex.toString());
                    if (ex.toString().contains("NOGROUP")) {
                        queue.ensureGroup();
                    }
                    sleep(1_000);
                }
            }
        }
    }

    private void handle(Long taskId) {
        GenerationTask task = taskService.findById(taskId);
        if (task == null || task.isFinished()) {
            return;
        }
        if (!taskService.claim(taskId)) {
            // 另一个消费者已经接手，或任务刚刚结束
            return;
        }
        taskRuntime.markAlive(taskId);
        ScheduledFuture<?> heartbeat = scheduler.scheduleWithFixedDelay(
                () -> taskRuntime.markAlive(taskId),
                ALIVE_REFRESH.toSeconds(), ALIVE_REFRESH.toSeconds(), TimeUnit.SECONDS);
        try {
            GenerationSink sink = new SseGenerationSink(taskId, eventStore);
            if ("edit".equals(task.getType())) {
                editService.run(task, sink);
            } else {
                generationService.run(task, sink);
            }
        } catch (Throwable ex) {
            log.error("task crashed, taskId={}", taskId, ex);
            failCrashed(task);
        } finally {
            heartbeat.cancel(false);
            settle(taskId);
            taskRuntime.clearAlive(taskId);
            taskRuntime.clearCancel(taskId);
        }
    }

    private void failCrashed(GenerationTask task) {
        String message = "任务执行异常，请稍后重试";
        taskService.markFailed(task.getId(), message, 0, 0);
        eventStore.append(task.getId(), "error",
                SseGenerationSink.errorData("INTERNAL_ERROR", message));
    }

    /**
     * 按最终状态结算配额：成功按 token 多退少补，失败或取消全额退还。只结算一次。
     */
    private void settle(Long taskId) {
        GenerationTask latest = taskService.findById(taskId);
        if (latest == null) {
            return;
        }
        if (GenerationTask.STATUS_SUCCEEDED.equals(latest.getStatus())) {
            quotaService.settle(latest);
        } else if (latest.isFinished()) {
            quotaService.refund(latest);
        }
    }

    private void sweepSafely() {
        if (stopped.get()) {
            return;
        }
        try {
            sweep();
        } catch (RuntimeException ex) {
            log.warn("task sweep failed: {}", ex.toString());
        }
    }

    private void sweep() {
        requeueStuckQueued();
        failStaleRunning();
        reclaimAbandonedMessages();
        settleUnfinished();
    }

    /** 提交后发布失败、或进程在发布前退出留下的排队任务，重新投递；重复投递不会重复执行。 */
    private void requeueStuckQueued() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.queue().requeueSeconds());
        for (GenerationTask task : taskService.tasksInStatusBefore(
                GenerationTask.STATUS_QUEUED, before, SWEEP_LIMIT)) {
            log.info("requeue stuck task, taskId={}", task.getId());
            queue.enqueue(task.getId());
        }
    }

    /** 消费者进程崩溃后，状态还停在运行中但存活键已经过期。 */
    private void failStaleRunning() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.queue().staleSeconds());
        for (GenerationTask task : taskService.runningTasksBefore(before, SWEEP_LIMIT)) {
            if (!taskRuntime.isAlive(task.getId())) {
                log.warn("task lost its worker, marking failed, taskId={}", task.getId());
                taskService.failStale(task);
            }
        }
    }

    /** 消费者没来得及确认的消息，改投给当前存活的消费者。 */
    private void reclaimAbandonedMessages() {
        PendingMessages pending = redis.opsForStream().pending(
                TaskQueue.STREAM_KEY, TaskQueue.GROUP, Range.unbounded(),
                SWEEP_LIMIT, STALE_PENDING);
        if (pending == null || pending.isEmpty()) {
            return;
        }
        List<RecordId> ids = new ArrayList<>();
        for (PendingMessage message : pending) {
            ids.add(message.getId());
        }
        List<MapRecord<String, Object, Object>> claimed = redis.opsForStream().claim(
                TaskQueue.STREAM_KEY, TaskQueue.GROUP, consumerPrefix + "-sweeper",
                STALE_PENDING, ids.toArray(new RecordId[0]));
        if (claimed == null) {
            return;
        }
        for (MapRecord<String, Object, Object> record : claimed) {
            Long taskId = taskIdOf(record);
            if (taskId != null) {
                GenerationTask task = taskService.findById(taskId);
                if (task != null && !task.isFinished()
                        && GenerationTask.STATUS_QUEUED.equals(task.getStatus())) {
                    queue.enqueue(taskId);
                }
            }
            acknowledge(record.getId());
        }
    }

    /** 进程在结束状态写完之后、结算之前中断，把欠的结算补上。 */
    private void settleUnfinished() {
        LocalDateTime before = LocalDateTime.now().minusMinutes(1);
        LocalDateTime createdAfter = LocalDateTime.now().minusDays(1);
        for (GenerationTask task : taskService.unsettledTasks(before, createdAfter, SWEEP_LIMIT)) {
            if (GenerationTask.STATUS_SUCCEEDED.equals(task.getStatus())) {
                quotaService.settle(task);
            } else {
                quotaService.refund(task);
            }
        }
    }

    private void acknowledge(RecordId recordId) {
        try {
            redis.opsForStream().acknowledge(
                    TaskQueue.STREAM_KEY, TaskQueue.GROUP, recordId);
        } catch (RuntimeException ex) {
            log.warn("failed to acknowledge record {}: {}", recordId, ex.toString());
        }
    }

    private static Long taskIdOf(MapRecord<String, Object, Object> record) {
        Object raw = record.getValue().get(TaskQueue.FIELD_TASK_ID);
        if (raw == null) {
            return null;
        }
        try {
            return Long.valueOf(raw.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String consumerPrefix() {
        try {
            return "worker-" + InetAddress.getLocalHost().getHostName() + "-" + ProcessHandle.current().pid();
        } catch (Exception ex) {
            return "worker-" + ProcessHandle.current().pid();
        }
    }
}
