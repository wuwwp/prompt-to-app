package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.runtime-check")
public record RuntimeCheckProperties(boolean enabled, String channel, int timeoutSeconds,
                                     int maxRepairRounds) {
}
