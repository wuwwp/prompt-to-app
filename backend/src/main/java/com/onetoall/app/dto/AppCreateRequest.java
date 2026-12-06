package com.onetoall.app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AppCreateRequest(
        @NotBlank(message = "应用名不能为空")
        @Size(max = 64, message = "应用名最多 64 字")
        String name,

        @NotBlank(message = "需求描述不能为空")
        String initPrompt,

        @Size(max = 512, message = "简介最多 512 字")
        String description
) {
}
