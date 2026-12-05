package com.onetoall.generation.queue;

import com.onetoall.messaging.TaskMessage;
import com.onetoall.messaging.entity.OutboxMessage;
import com.onetoall.messaging.mapper.OutboxMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

/**
 * 任务投递入口：只往本地消息表写一行，和任务在同一个事务里提交。
 * 真正发到 RabbitMQ 由 OutboxRelay 负责，提交成功而发送失败的窗口不会丢任务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskQueue {

    private final OutboxMessageMapper outbox;
    private final ObjectMapper objectMapper;

    public void enqueue(Long taskId) {
        OutboxMessage message = new OutboxMessage();
        message.setType(TaskMessage.TYPE);
        message.setPayload(objectMapper.writeValueAsString(new TaskMessage(taskId)));
        message.setNextAttemptAt(LocalDateTime.now());
        // status / attempts / last_error / created_at 由表默认值补齐
        outbox.insert(message);
        log.debug("task message recorded in outbox, taskId={}, outboxId={}",
                taskId, message.getId());
    }
}
