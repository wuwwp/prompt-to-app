package com.onetoall.deploy.dto;

import java.time.LocalDateTime;

/**
 * url 只在当前发布那一行有值；历史发布没有单独地址，只是记录。
 */
public record DeployVO(
        Long id,
        Long versionId,
        Integer versionNo,
        LocalDateTime createdAt,
        boolean current,
        String url
) {
}
