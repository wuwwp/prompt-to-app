package com.onetoall.deploy.dto;

import java.time.LocalDateTime;

public record DeployVO(
        Long id,
        Long versionId,
        Integer versionNo,
        String deployKey,
        String url,
        LocalDateTime createdAt
) {
}
