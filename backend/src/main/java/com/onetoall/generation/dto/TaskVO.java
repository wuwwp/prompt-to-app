package com.onetoall.generation.dto;

import com.onetoall.generation.entity.GenerationTask;

import java.time.LocalDateTime;

public record TaskVO(
        Long id,
        Long appId,
        String type,
        String status,
        Integer progress,
        String model,
        String errorMessage,
        Integer agentSteps,
        Integer repairRounds,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt
) {

    public static TaskVO from(GenerationTask task) {
        return new TaskVO(task.getId(), task.getAppId(), task.getType(), task.getStatus(),
                task.getProgress(), task.getModel(), task.getErrorMessage(),
                task.getAgentSteps(), task.getRepairRounds(),
                task.getStartedAt(), task.getFinishedAt(), task.getCreatedAt());
    }
}
