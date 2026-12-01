package com.onetoall.generation.dto;

import com.onetoall.generation.entity.ChatMessage;

import java.time.LocalDateTime;

public record MessageVO(Long id, String role, String content, Long taskId, Integer versionNo,
                       LocalDateTime createdAt) {

    public static MessageVO from(ChatMessage message) {
        return new MessageVO(message.getId(), message.getRole(), message.getContent(),
                message.getTaskId(), message.getVersionNo(), message.getCreatedAt());
    }
}
