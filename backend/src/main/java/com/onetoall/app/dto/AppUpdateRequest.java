package com.onetoall.app.dto;

import jakarta.validation.constraints.Size;

public record AppUpdateRequest(
        @Size(max = 64, message = "应用名最多 64 字") String name,
        @Size(max = 512, message = "简介最多 512 字") String description
) {
}
