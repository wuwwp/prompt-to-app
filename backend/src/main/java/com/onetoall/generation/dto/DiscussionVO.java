package com.onetoall.generation.dto;

/**
 * 一轮讨论的结果：前端只展示 reply；action=generate 时用 messageId 发起生成任务。
 */
public record DiscussionVO(String reply, String action, String instruction, Long messageId,
                           Long replyMessageId) {

    public static final String ACTION_DISCUSS = "discuss";
    public static final String ACTION_GENERATE = "generate";
}
