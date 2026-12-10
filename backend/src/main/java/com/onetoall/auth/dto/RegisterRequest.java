package com.onetoall.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "邮箱不能为空")
        @jakarta.validation.constraints.Email(message = "邮箱格式不正确")
        @Size(max = 64, message = "邮箱最多 64 个字符")
        String email,

        @NotBlank(message = "验证码不能为空")
        @Pattern(regexp = "[0-9]{6}", message = "验证码需为 6 位数字")
        String verificationCode,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度需为 8-64 位")
        String password,

        @Size(max = 32, message = "昵称最多 32 字")
        String nickname
) {
}
