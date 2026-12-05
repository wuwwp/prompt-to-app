package com.onetoall.messaging.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 本地消息表的一行：业务事务里先落这条记录，转发员再把它发到 RabbitMQ。
 * 发送成功前一直留在 pending，进程或中间件中断都不会丢任务。
 */
@Data
@TableName("outbox_message")
public class OutboxMessage {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_SENT = "sent";

    @TableId(type = IdType.AUTO)
    private Long id;
    private String type;
    private String payload;
    private String status;
    private Integer attempts;
    private LocalDateTime nextAttemptAt;
    private String lastError;
    private LocalDateTime sentAt;
    private LocalDateTime createdAt;
}
