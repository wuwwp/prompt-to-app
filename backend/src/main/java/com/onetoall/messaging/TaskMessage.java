package com.onetoall.messaging;

/** 任务消息只带任务 id，任务内容以数据库为准；重复投递由消费端幂等兜底。 */
public record TaskMessage(Long taskId) {

    public static final String TYPE = "task.run";
}
