package com.onetoall.generation.queue;

import com.onetoall.messaging.TaskRabbitConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TaskConsumerTest {

    @Test
    void noDeathHeaderMeansNoRetry() {
        Message message = new Message(new byte[0], new MessageProperties());

        assertThat(TaskConsumer.retryCount(message)).isZero();
    }

    @Test
    void countsOnlyTimeSpentInRetryQueue() {
        MessageProperties properties = new MessageProperties();
        properties.setHeader("x-death", List.of(
                Map.of("queue", TaskRabbitConfig.TASK_QUEUE, "count", 3L),
                Map.of("queue", TaskRabbitConfig.RETRY_QUEUE, "count", 2L)));

        assertThat(TaskConsumer.retryCount(new Message(new byte[0], properties))).isEqualTo(2);
    }

    @Test
    void sumsRepeatedRetryQueueDeathEntries() {
        MessageProperties properties = new MessageProperties();
        properties.setHeader("x-death", List.of(
                Map.of("queue", TaskRabbitConfig.RETRY_QUEUE, "count", 1L),
                Map.of("queue", TaskRabbitConfig.RETRY_QUEUE, "count", 2L)));

        assertThat(TaskConsumer.retryCount(new Message(new byte[0], properties))).isEqualTo(3);
    }
}
