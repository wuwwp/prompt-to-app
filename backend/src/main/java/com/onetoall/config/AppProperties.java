package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Admin admin, Generation generation, Preview preview,
                            Deploy deploy) {

    public record Jwt(String secret, long ttlSeconds, String cookieName, boolean cookieSecure) {
    }

    public record Admin(String account, String password) {
    }

    public record Generation(int maxFileRetries, int timeoutSeconds) {
    }

    public record Preview(int port, String address, String baseUrl) {
    }

    /** 部署产物写到独立目录，由预览服务按 /apps/{key}/ 提供访问。 */
    public record Deploy(String root, String baseUrl) {
    }
}
