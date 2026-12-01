package com.onetoall.generation.dto;

import com.onetoall.generation.entity.AppVersion;

import java.time.LocalDateTime;

public record VersionVO(Long id, Integer versionNo, String source, Integer sourceVersionNo,
                        boolean abandoned, Long taskId, Integer fileCount, Integer sizeBytes,
                        LocalDateTime createdAt) {

    public static VersionVO from(AppVersion version) {
        return new VersionVO(version.getId(), version.getVersionNo(), version.getSource(),
                version.getSourceVersionNo(), Integer.valueOf(1).equals(version.getAbandoned()),
                version.getTaskId(), version.getFileCount(), version.getSizeBytes(),
                version.getCreatedAt());
    }
}
