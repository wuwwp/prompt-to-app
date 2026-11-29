package com.onetoall.app.dto;

import com.onetoall.app.entity.App;

import java.time.LocalDateTime;

public record AppVO(
        Long id,
        String name,
        String description,
        String initPrompt,
        String genType,
        String status,
        String coverUrl,
        String deployKey,
        LocalDateTime deployedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static AppVO from(App app) {
        return new AppVO(app.getId(), app.getName(), app.getDescription(), app.getInitPrompt(),
                app.getGenType(), app.getStatus(), app.getCoverUrl(), app.getDeployKey(),
                app.getDeployedAt(), app.getCreatedAt(), app.getUpdatedAt());
    }
}
