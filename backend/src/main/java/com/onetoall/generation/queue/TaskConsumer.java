package com.onetoall.generation.queue;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.ModelBudget;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.service.EditService;
import com.onetoall.generation.service.GenerationService;
import com.onetoall.generation.service.TaskService;
import com.onetoall.generation.sse.GenerationSink;
import com.onetoall.generation.sse.SseGenerationSink;
import com.onetoall.generation.sse.TaskEventStore;
import com.onetoall.messaging.TaskMessage;
import com.onetoall.messaging.TaskMessagePublisher;
import com.onetoall.messaging.TaskRabbitConfig;
import com.onetoall.quota.service.QuotaService;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;

/**
 * 任务消费者：手动 ACK，一条失败先走重试队列；重试耗尽时结束任务，并把消息停到死信队列。
 * 执行本身与 SSE 连接无关；重复投递靠 queued → running 条件更新挡住，不会写出两个版本。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskConsumer {

    private static final Duration ALIVE_REFRESH = Duration.ofSeconds(20);

    private final TaskService taskService;
    private final ModelBudget budget;
    private final QuotaService quotaService;
    private final GenerationService generationService;
    private final EditService editService;
    private final TaskEventStore eventStore;
    private final TaskRuntime taskRuntime;
    private final TaskMessagePublisher publisher;
    private final TaskScheduler taskScheduler;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    @RabbitListener(queues = TaskRabbitConfig.TASK_QUEUE)
    public void onTask(Message message, Channel channel) throws IOException {
        Long taskId = null;
        try {
            TaskMessage payload = objectMapper.readValue(message.getBody(), TaskMessage.class);
            if (payload == null || payload.taskId() == null) {
                throw new IllegalArgumentException("task message has no taskId");
            }
            taskId = payload.taskId();
            handle(taskId);
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Throwable ex) {
            retryOrDeadLetter(message, channel, taskId, ex);
        }
    }

    /**
     * 重试与死信都由消费端显式决定：没超过上限就 nack，让 broker 按队列配置投到重试队列；
     * 超过上限先结束任务，再把消息停到死信队列，避免同一条毒消息无限循环。
     */
    private void retryOrDeadLetter(Message message, Channel channel, Long taskId, Throwable error)
            throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        int retries = retryCount(message);
        int maxRetries = Math.max(0, properties.queue().retryMaxAttempts());
        log.warn("task message failed, retries={}/{}, messageId={}: {}", retries, maxRetries,
                message.getMessageProperties().getMessageId(), error.toString());
        if (retries >= maxRetries) {
            terminate(taskId);
            try {
                publisher.publishDead(new String(message.getBody(), StandardCharsets.UTF_8),
                        message.getMessageProperties().getMessageId());
                channel.basicAck(tag, false);
                return;
            } catch (RuntimeException dlqError) {
                log.error("failed to publish task message to DLQ, retry later", dlqError);
            }
        }
        // requeue=false：交给主队列配置的死信交换机，进入 TTL 重试队列
        channel.basicNack(tag, false, false);
    }

    /** 重试耗尽时先结束任务；收尾失败不影响消息停车，扫描器会在依赖恢复后兜底。 */
    private void terminate(Long taskId) {
        if (taskId == null) {
            return;
        }
        try {
            taskService.failDead(taskId);
        } catch (RuntimeException ex) {
            log.error("failed to terminate task {} before dead-lettering", taskId, ex);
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
        try {
            quotaService.chargeExperience(task);
        } catch (com.onetoall.common.exception.BusinessException ex) {
            taskService.failRunning(taskId, ex.getCode(), ex.getMessage());
            return;
        }
        taskRuntime.markAlive(taskId);
        ScheduledFuture<?> heartbeat = taskScheduler.scheduleWithFixedDelay(
                () -> taskRuntime.markAlive(taskId),
                Instant.now().plus(ALIVE_REFRESH), ALIVE_REFRESH);
        try (var scope = budget.open(task.getAppId(), taskId)) {
            GenerationSink sink = new SseGenerationSink(taskId, eventStore);
            if ("edit".equals(task.getType())) {
                editService.run(task, sink);
            } else {
                generationService.run(task, sink);
            }
        } catch (Throwable ex) {
            log.error("task crashed, taskId={}", taskId, ex);
            taskService.failRunning(taskId, "INTERNAL_ERROR", "任务执行异常，请稍后重试");
        } finally {
            heartbeat.cancel(false);
            settle(taskId);
            taskRuntime.clearAlive(taskId);
            taskRuntime.clearCancel(taskId);
        }
    }

    private void settle(Long taskId) {
        quotaService.settleOrRefund(taskService.findById(taskId));
    }

    /**
     * x-death 里每一次经过重试队列（TTL 到期）都会记一条，累计即已重试次数。
     */
    static int retryCount(Message message) {
        List<Map<String, ?>> death = message.getMessageProperties().getXDeathHeader();
        if (death == null) {
            return 0;
        }
        int count = 0;
        for (Map<String, ?> entry : death) {
            if (TaskRabbitConfig.RETRY_QUEUE.equals(String.valueOf(entry.get("queue")))) {
                Object value = entry.get("count");
                count += value instanceof Number number ? number.intValue() : 1;
            }
        }
        return count;
    }
}
