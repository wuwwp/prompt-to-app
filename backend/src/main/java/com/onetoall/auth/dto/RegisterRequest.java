package com.onetoall.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "账号不能为空")
        @Pattern(regexp = "[a-zA-Z0-9_]{4,32}", message = "账号需为 4-32 位字母、数字或下划线")
        String account,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度需为 8-64 位")
        String password,

        @Size(max = 32, message = "昵称最多 32 字")
        String nickname
) {
}
