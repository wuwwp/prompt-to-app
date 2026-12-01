package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Admin admin, Generation generation, Preview preview,
                            RuntimeCheck runtimeCheck) {

    public record Jwt(String secret, long ttlSeconds, String cookieName, boolean cookieSecure) {
    }

    public record Admin(String account, String password) {
    }

    public record Generation(int maxFileRetries, int timeoutSeconds) {
    }

    public record Preview(int port, String address, String baseUrl) {
    }

    public record RuntimeCheck(boolean enabled, String channel, int timeoutSeconds,
                               int maxRepairRounds) {
    }
}
