package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Admin admin, Generation generation, Edit edit,
                            Preview preview, Deploy deploy) {

    public record Jwt(String secret, long ttlSeconds, String cookieName, boolean cookieSecure) {
    }

    public record Admin(String account, String password) {
    }

    public record Generation(int maxFileRetries, int timeoutSeconds) {
    }

    /** 编辑工具循环的硬上限：步数与总时长，防止模型反复读文件或跑飞。 */
    public record Edit(int maxSteps, int maxSeconds) {
    }

    public record Preview(int port, String address, String baseUrl) {
    }

    /** 部署产物写到独立目录，由预览服务按 /apps/{key}/ 提供访问。 */
    public record Deploy(String root, String baseUrl) {

        public java.nio.file.Path resolvedRoot() {
            return java.nio.file.Paths.get(root).toAbsolutePath().normalize();
        }

        /** 没配部署域名时沿用预览源，两者本来就该是同一个独立源。 */
        public String resolvedBaseUrl(String previewBaseUrl) {
            String base = org.springframework.util.StringUtils.hasText(baseUrl)
                    ? baseUrl : previewBaseUrl;
            if (!org.springframework.util.StringUtils.hasText(base)) {
                return "";
            }
            return org.springframework.util.StringUtils.trimTrailingCharacter(
                    base.trim(), '/');
        }
    }
}
