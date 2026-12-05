package com.onetoall.messaging;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.config.AppProperties;
import com.onetoall.messaging.entity.OutboxMessage;
import com.onetoall.messaging.mapper.OutboxMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.AmqpIOException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 本地消息表的转发员：扫描到期的 pending 消息，投递并等 broker 确认后标记已发送。
 * 失败按指数退避重试；已发送的旧记录定期清理，表不会无限增长。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private final OutboxMessageMapper mapper;
    private final TaskMessagePublisher publisher;
    private final AppProperties properties;

    @Scheduled(fixedDelayString = "${app.outbox.relay-interval-ms:1000}")
    public void relay() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<OutboxMessage> due = mapper.selectList(Wrappers.<OutboxMessage>lambdaQuery()
                    .eq(OutboxMessage::getStatus, OutboxMessage.STATUS_PENDING)
                    .le(OutboxMessage::getNextAttemptAt, now)
                    .orderByAsc(OutboxMessage::getNextAttemptAt)
                    .orderByAsc(OutboxMessage::getId)
                    .last("limit " + Math.max(1, properties.outbox().batchSize())));
            for (OutboxMessage message : due) {
                if (!deliver(message)) {
                    // 连接不通时后面的消息也发不出去，留到下一轮，别一条条等超时
                    break;
                }
            }
        } catch (RuntimeException ex) {
            log.warn("outbox relay failed: {}", ex.toString());
        }
    }

    /** @return false 表示 broker 连接不可用，本轮不应继续发送后面的消息。 */
    private boolean deliver(OutboxMessage row) {
        try {
            publisher.publish(row.getPayload(), String.valueOf(row.getId()));
            markSent(row);
            log.debug("outbox message sent, id={}", row.getId());
            return true;
        } catch (RuntimeException ex) {
            markFailed(row, ex);
            return !connectionFailed(ex);
        }
    }

    private static boolean connectionFailed(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof AmqpConnectException || current instanceof AmqpIOException) {
                return true;
            }
        }
        return false;
    }

    private void markSent(OutboxMessage row) {
        mapper.update(null, Wrappers.<OutboxMessage>lambdaUpdate()
                .eq(OutboxMessage::getId, row.getId())
                .eq(OutboxMessage::getStatus, OutboxMessage.STATUS_PENDING)
                .set(OutboxMessage::getStatus, OutboxMessage.STATUS_SENT)
                .set(OutboxMessage::getAttempts, row.getAttempts() + 1)
                .set(OutboxMessage::getLastError, "")
                .set(OutboxMessage::getSentAt, LocalDateTime.now()));
    }

    private void markFailed(OutboxMessage row, RuntimeException error) {
        int attempts = row.getAttempts() + 1;
        long backoff = backoffSeconds(attempts, properties.outbox().maxBackoffSeconds());
        String reason = StringUtils.truncate(String.valueOf(error.getMessage()), 500);
        mapper.update(null, Wrappers.<OutboxMessage>lambdaUpdate()
                .eq(OutboxMessage::getId, row.getId())
                .eq(OutboxMessage::getStatus, OutboxMessage.STATUS_PENDING)
                .set(OutboxMessage::getAttempts, attempts)
                .set(OutboxMessage::getNextAttemptAt,
                        LocalDateTime.now().plusSeconds(backoff))
                .set(OutboxMessage::getLastError, reason));
        log.warn("outbox message {} failed, attempts={}, retry in {}s: {}",
                row.getId(), attempts, backoff, error.toString());
    }

    /** 指数退避：第 n 次失败后等 2^n 秒，封顶 maxSeconds。 */
    static long backoffSeconds(int attempts, int maxSeconds) {
        long seconds = 1L << Math.min(Math.max(1, attempts), 16);
        return Math.min(Math.max(1, maxSeconds), seconds);
    }

    /** 已发送的消息只用于排查，保留一段时间后清掉；每批限量，避免一次删除锁表。 */
    @Scheduled(fixedDelay = 600_000)
    public void purgeSent() {
        try {
            mapper.delete(Wrappers.<OutboxMessage>lambdaQuery()
                    .eq(OutboxMessage::getStatus, OutboxMessage.STATUS_SENT)
                    .lt(OutboxMessage::getSentAt,
                            LocalDateTime.now().minusHours(properties.outbox().retainHours()))
                    .last("limit 500"));
        } catch (RuntimeException ex) {
            log.warn("outbox purge failed: {}", ex.toString());
        }
    }
}
