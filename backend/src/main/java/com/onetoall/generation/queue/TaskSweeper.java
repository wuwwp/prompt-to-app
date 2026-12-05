package com.onetoall.generation.queue;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.service.TaskService;
import com.onetoall.quota.service.QuotaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 任务状态兜底扫描。消息重投由 RabbitMQ 负责，这里只处理队列管不到的状态：
 * 消费者失联、排队超时、结束却漏了配额结算。三类检查按各自阈值独立调度。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskSweeper {

    private static final int SWEEP_LIMIT = 20;

    private final TaskService taskService;
    private final QuotaService quotaService;
    private final TaskRuntime taskRuntime;
    private final AppProperties properties;

    @Scheduled(fixedDelay = 15_000, initialDelay = 10_000)
    public void failStaleRunning() {
        guard(this::doFailStaleRunning);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    public void failTimedOutQueued() {
        guard(this::doFailTimedOutQueued);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void settleUnfinished() {
        guard(this::doSettleUnfinished);
    }

    private void guard(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            log.warn("task sweep failed: {}", ex.toString());
        }
    }

    /** 消费者进程崩溃后，状态还停在运行中但存活键已经过期。 */
    private void doFailStaleRunning() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.queue().staleSeconds());
        for (GenerationTask task : taskService.runningTasksBefore(before, SWEEP_LIMIT)) {
            if (!taskRuntime.isAlive(task.getId())) {
                log.warn("task lost its worker, marking failed, taskId={}", task.getId());
                taskService.failStale(task.getId());
            }
        }
    }

    /** 消息长期投不出去或没人消费，不能让任务无限期占着应用的“进行中”名额。 */
    private void doFailTimedOutQueued() {
        LocalDateTime before = LocalDateTime.now()
                .minusSeconds(properties.queue().queuedTimeoutSeconds());
        for (GenerationTask task : taskService.tasksInStatusBefore(
                GenerationTask.STATUS_QUEUED, before, SWEEP_LIMIT)) {
            log.warn("task queued too long, marking failed, taskId={}", task.getId());
            taskService.failQueuedTimeout(task.getId());
        }
    }

    /** 进程在结束状态写完之后、结算之前中断，把欠的结算补上。 */
    private void doSettleUnfinished() {
        LocalDateTime before = LocalDateTime.now().minusMinutes(1);
        LocalDateTime createdAfter = LocalDateTime.now().minusDays(1);
        for (GenerationTask task : taskService.unsettledTasks(before, createdAfter, SWEEP_LIMIT)) {
            quotaService.settleOrRefund(task);
        }
    }
}
