package com.onetoall.generation.queue;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 进行中任务的存活与取消标记，都放在 Redis 里：
 * 存活键证明这个任务还有消费者在跑，取消键由执行方在下一个检查点读取。
 */
@Component
@RequiredArgsConstructor
public class TaskRuntime {

    /** 心跳每 20 秒刷新一次；60 秒没刷新就认为执行方已经不在了。 */
    private static final Duration ALIVE_TTL = Duration.ofSeconds(60);
    private static final Duration CANCEL_TTL = Duration.ofHours(1);

    private final StringRedisTemplate redis;

    public void markAlive(Long taskId) {
        redis.opsForValue().set(aliveKey(taskId), "1", ALIVE_TTL);
    }

    public boolean isAlive(Long taskId) {
        return Boolean.TRUE.equals(redis.hasKey(aliveKey(taskId)));
    }

    public void clearAlive(Long taskId) {
        redis.delete(aliveKey(taskId));
    }

    public void requestCancel(Long taskId) {
        redis.opsForValue().set(cancelKey(taskId), "1", CANCEL_TTL);
    }

    public boolean isCancelRequested(Long taskId) {
        return Boolean.TRUE.equals(redis.hasKey(cancelKey(taskId)));
    }

    public void clearCancel(Long taskId) {
        redis.delete(cancelKey(taskId));
    }

    private static String aliveKey(Long taskId) {
        return "task:alive:" + taskId;
    }

    private static String cancelKey(Long taskId) {
        return "task:cancel:" + taskId;
    }
}
