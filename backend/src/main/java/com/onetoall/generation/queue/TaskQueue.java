package com.onetoall.generation.queue;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;

/**
 * 任务队列：任务 id 写进 Redis Stream，后台消费者组取出来执行。
 * 发布失败或进程在提交与发布之间退出时，由 TaskWorker 的状态扫描重新投递。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskQueue {

    public static final String STREAM_KEY = "onetoall:tasks";
    public static final String GROUP = "onetoall-workers";
    public static final String FIELD_TASK_ID = "taskId";

    /** 只保留最近一批消息，已确认的旧消息不无限堆积。 */
    private static final long MAX_LENGTH = 10_000;

    private final StringRedisTemplate redis;

    public void enqueue(Long taskId) {
        try {
            RecordId id = redis.opsForStream().add(StreamRecords.newRecord()
                    .in(STREAM_KEY)
                    .ofMap(Map.of(FIELD_TASK_ID, String.valueOf(taskId))));
            redis.opsForStream().trim(STREAM_KEY, MAX_LENGTH, true);
            log.debug("task enqueued, taskId={}, recordId={}", taskId, id);
        } catch (RuntimeException ex) {
            // 不抛出：任务已经落库，扫描器会在下一轮把它重新投递
            log.warn("failed to enqueue task {}, sweeper will retry", taskId, ex);
        }
    }

    /**
     * 事务提交后再投递，避免消费者先于提交读到任务。
     */
    public void enqueueAfterCommit(Long taskId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(taskId);
                }
            });
        } else {
            enqueue(taskId);
        }
    }

    public void ensureGroup() {
        try {
            redis.opsForStream().createGroup(STREAM_KEY, ReadOffset.from("$"), GROUP);
            log.info("created task consumer group {}", GROUP);
        } catch (RuntimeException ex) {
            if (!isBusyGroup(ex)) {
                log.warn("failed to create task consumer group", ex);
            }
        }
    }

    private static boolean isBusyGroup(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
        }
        return false;
    }
}
