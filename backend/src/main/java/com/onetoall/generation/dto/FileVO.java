package com.onetoall.generation.dto;

import com.onetoall.generation.entity.AppFile;

import java.time.LocalDateTime;

public record FileVO(String path, int bytes, LocalDateTime updatedAt) {

    public static FileVO from(AppFile file) {
        int bytes = file.getContent() == null ? 0
                : file.getContent().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        return new FileVO(file.getPath(), bytes, file.getUpdatedAt());
    }
}
