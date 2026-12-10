package com.onetoall.generation.dto;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.onetoall.generation.entity.GenerationTask;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TaskVO(
        Long id,
        Long appId,
        String type,
        String status,
        Integer progress,
        String model,
        Integer promptTokens,
        Integer completionTokens,
        BigDecimal cost,
        @JsonRawValue String acceptanceReport,
        String errorMessage,
        Integer agentSteps,
        Integer repairRounds,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt
) {

    public static TaskVO from(GenerationTask task) {
        return new TaskVO(task.getId(), task.getAppId(), task.getType(), task.getStatus(),
                task.getProgress(), task.getModel(), task.getPromptTokens(), task.getCompletionTokens(),
                task.getCost(), task.getAcceptanceReport(), task.getErrorMessage(), task.getAgentSteps(), task.getRepairRounds(),
                task.getStartedAt(), task.getFinishedAt(), task.getCreatedAt());
    }
}
