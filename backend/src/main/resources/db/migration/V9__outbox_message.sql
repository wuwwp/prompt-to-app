create table outbox_message
(
    id              bigint       not null auto_increment comment '主键，同时作为消息 id',
    type            varchar(64)  not null comment '消息类型，决定发送目标，目前只有 task.run',
    payload         text         not null comment '消息体 JSON',
    status          varchar(16)  not null default 'pending' comment 'pending / sent',
    attempts        int          not null default 0 comment '已尝试发送次数',
    next_attempt_at datetime     not null comment '下一次允许发送的时间，失败后按指数退避',
    last_error      varchar(500) not null default '' comment '最近一次发送失败的原因',
    sent_at         datetime     null comment '确认发送成功的时间',
    created_at      datetime     not null default current_timestamp,
    primary key (id),
    key idx_outbox_due (status, next_attempt_at)
) engine = innodb
  default charset = utf8mb4 comment '本地消息表：与任务同事务写入，由转发员发往 RabbitMQ';
