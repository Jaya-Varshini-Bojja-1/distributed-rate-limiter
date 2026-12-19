package com.ratelimiter.gateway.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(Redis redis, String demoBaseUrl, Http http) {

    public GatewayProperties {
        if (redis == null) {
            redis = new Redis("localhost", 6379, null);
        }
        if (demoBaseUrl == null || demoBaseUrl.isBlank()) {
            demoBaseUrl = "http://localhost:8082";
        }
        if (http == null) {
            http = new Http(Duration.ofSeconds(2), Duration.ofSeconds(10));
        }
    }

    public record Redis(String host, int port, String password) {
    }

    /**
     * Timeouts for the HTTP client that forwards to demo-service.
     * These are not the Redis command or connection timeouts.
     */
    public record Http(Duration connectTimeout, Duration responseTimeout) {
    }
}
