package com.onetoall.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 往 RabbitMQ 发任务消息。发送后等待发布确认：
 * 只有 broker 确认收到才算成功，否则本地消息表会重试，宁可重复也不丢。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskMessagePublisher {

    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final RabbitTemplate rabbitTemplate;

    public void publish(String payload, String messageId) {
        send(TaskRabbitConfig.EXCHANGE, TaskRabbitConfig.TASK_ROUTING_KEY, payload, messageId);
    }

    /** 重试次数用尽：把消息停到死信队列，供排查与清理，不再消费。 */
    public void publishDead(String payload, String messageId) {
        send(TaskRabbitConfig.DLX, TaskRabbitConfig.DEAD_ROUTING_KEY, payload, messageId);
    }

    private void send(String exchange, String routingKey, String payload, String messageId) {
        Message message = message(payload, messageId);
        CorrelationData correlation = correlation(messageId);
        rabbitTemplate.send(exchange, routingKey, message, correlation);
        awaitConfirm(correlation);
    }

    /** 外部投进来的消息可能没有 messageId，确认对象仍需要唯一 id。 */
    private static CorrelationData correlation(String messageId) {
        String id = messageId == null || messageId.isBlank()
                ? UUID.randomUUID().toString() : messageId;
        return new CorrelationData(id);
    }

    private void awaitConfirm(CorrelationData correlation) {
        try {
            CorrelationData.Confirm confirm = correlation.getFuture()
                    .get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("broker nack: " + confirm.getReason());
            }
            if (correlation.getReturned() != null) {
                throw new IllegalStateException(
                        "message unroutable: " + correlation.getReturned().getReplyText());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for publisher confirm", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("publisher confirm failed", ex);
        }
    }

    private static Message message(String payload, String messageId) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(messageId);
        return new Message(payload.getBytes(StandardCharsets.UTF_8), properties);
    }
}
