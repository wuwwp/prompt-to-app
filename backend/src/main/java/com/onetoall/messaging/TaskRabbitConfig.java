package com.onetoall.messaging;

import com.onetoall.config.AppProperties;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 任务队列拓扑：
 * 主队列处理失败后被拒绝 → 死信交换机 → 重试队列；重试队列 TTL 到期 → 主交换机 → 主队列。
 * 连续失败超过上限时由消费端主动投到死信路由，进入 DLQ 做最终补偿。
 */
@Configuration
public class TaskRabbitConfig {

    public static final String EXCHANGE = "onetoall.task.exchange";
    public static final String TASK_QUEUE = "onetoall.task.queue";
    public static final String TASK_ROUTING_KEY = "task.run";

    public static final String DLX = "onetoall.task.dlx";
    public static final String RETRY_QUEUE = "onetoall.task.retry";
    public static final String RETRY_ROUTING_KEY = "task.retry";

    public static final String DEAD_ROUTING_KEY = "task.dead";
    public static final String DEAD_QUEUE = "onetoall.task.dlq";

    @Bean
    public Declarables taskTopology(AppProperties properties) {
        DirectExchange exchange = new DirectExchange(EXCHANGE, true, false);
        DirectExchange deadLetterExchange = new DirectExchange(DLX, true, false);

        Queue taskQueue = QueueBuilder.durable(TASK_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(RETRY_ROUTING_KEY)
                .build();
        Queue retryQueue = QueueBuilder.durable(RETRY_QUEUE)
                .ttl((int) (properties.queue().retryTtlSeconds() * 1000))
                .deadLetterExchange(EXCHANGE)
                .deadLetterRoutingKey(TASK_ROUTING_KEY)
                .build();
        // 只停车、不消费；保留 7 天供排查，过期自动清理
        Queue deadQueue = QueueBuilder.durable(DEAD_QUEUE)
                .ttl((int) Duration.ofDays(7).toMillis())
                .build();

        Binding taskBinding = BindingBuilder.bind(taskQueue).to(exchange).with(TASK_ROUTING_KEY);
        Binding retryBinding = BindingBuilder.bind(retryQueue).to(deadLetterExchange)
                .with(RETRY_ROUTING_KEY);
        Binding deadBinding = BindingBuilder.bind(deadQueue).to(deadLetterExchange)
                .with(DEAD_ROUTING_KEY);

        return new Declarables(exchange, deadLetterExchange, taskQueue, retryQueue, deadQueue,
                taskBinding, retryBinding, deadBinding);
    }
}
