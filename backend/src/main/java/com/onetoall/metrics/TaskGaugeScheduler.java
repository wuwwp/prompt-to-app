package com.onetoall.metrics;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import com.onetoall.messaging.entity.OutboxMessage;
import com.onetoall.messaging.mapper.OutboxMessageMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 队列与待发消息的积压量。Prometheus 抓取时直接读本地计数器，
 * 不把数据库查询放进抓取路径；后台每 30 秒刷新一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskGaugeScheduler {

    private static final long REFRESH_MILLIS = 30_000;

    private final GenerationTaskMapper taskMapper;
    private final OutboxMessageMapper outboxMapper;
    private final MeterRegistry registry;

    private final AtomicLong queued = new AtomicLong();
    private final AtomicLong running = new AtomicLong();
    private final AtomicLong outboxPending = new AtomicLong();

    @PostConstruct
    void register() {
        Gauge.builder("onetoall.task.queue_depth", queued, AtomicLong::get)
                .description("仍在排队的任务数")
                .tag("status", GenerationTask.STATUS_QUEUED)
                .register(registry);
        Gauge.builder("onetoall.task.queue_depth", running, AtomicLong::get)
                .description("正在执行的任务数")
                .tag("status", GenerationTask.STATUS_RUNNING)
                .register(registry);
        Gauge.builder("onetoall.outbox.pending", outboxPending, AtomicLong::get)
                .description("本地消息表中尚未发送的消息数")
                .register(registry);
    }

    @Scheduled(fixedDelay = REFRESH_MILLIS, initialDelay = 5_000)
    public void refresh() {
        try {
            queued.set(countTasks(GenerationTask.STATUS_QUEUED));
            running.set(countTasks(GenerationTask.STATUS_RUNNING));
            Long pending = outboxMapper.selectCount(Wrappers.<OutboxMessage>lambdaQuery()
                    .eq(OutboxMessage::getStatus, OutboxMessage.STATUS_PENDING));
            outboxPending.set(pending == null ? 0 : pending);
        } catch (RuntimeException ex) {
            // 数据库短暂不可用时保留上一次的数字，监控不能反过来拖垮主流程
            log.warn("failed to refresh task gauges: {}", ex.toString());
        }
    }

    private long countTasks(String status) {
        Long count = taskMapper.selectCount(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getStatus, status));
        return count == null ? 0 : count;
    }
}
