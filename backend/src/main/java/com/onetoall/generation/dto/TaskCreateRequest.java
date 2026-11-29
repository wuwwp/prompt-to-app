package com.onetoall.generation.dto;

import jakarta.validation.constraints.Size;

public record TaskCreateRequest(
        String type,
        @Size(max = 4000, message = "需求最多 4000 字") String instruction
) {
}
