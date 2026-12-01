package com.onetoall.generation.dto;

import jakarta.validation.constraints.Size;

public record TaskCreateRequest(
        String type,
        @Size(max = 64, message = "元素标识最多 64 字") String oid,
        Long retryMessageId,
        @Size(max = 4000, message = "需求最多 4000 字") String instruction
) {
}
