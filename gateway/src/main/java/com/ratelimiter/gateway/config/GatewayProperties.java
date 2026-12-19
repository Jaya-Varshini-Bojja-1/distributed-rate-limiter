package com.ratelimiter.gateway.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(
        Redis redis,
        String demoBaseUrl,
        Http http,
        String configBaseUrl,
        Snapshot snapshot,
        String internalToken,
        Metrics metrics) {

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
        if (configBaseUrl == null || configBaseUrl.isBlank()) {
            configBaseUrl = "http://localhost:8081";
        }
        if (snapshot == null) {
            snapshot = new Snapshot(true, null, null, null, null, null, null, null);
        }
        if (internalToken != null && internalToken.isBlank()) {
            internalToken = null;
        }
        if (metrics == null) {
            metrics = new Metrics(null);
        }
    }

    public record Redis(String host, int port, String password) {
    }

    /**
     * Timeouts for the HTTP client that forwards to demo-service.
     * These are not the Redis command or connection timeouts, and they are not the snapshot poll timeouts.
     */
    public record Http(Duration connectTimeout, Duration responseTimeout) {
    }

    /**
     * Snapshot poll timings. Null durations fall back to the approved defaults.
     * {@code enabled} is false only when configuration says so.
     */
    public record Snapshot(
            boolean enabled,
            Duration interval,
            Duration jitter,
            Duration connectTimeout,
            Duration readTimeout,
            Duration startupMin,
            Duration startupMax,
            Duration staleAfter) {

        public Snapshot {
            if (interval == null) {
                interval = Duration.ofSeconds(10);
            }
            if (jitter == null) {
                jitter = Duration.ofSeconds(2);
            }
            if (connectTimeout == null) {
                connectTimeout = Duration.ofSeconds(2);
            }
            if (readTimeout == null) {
                readTimeout = Duration.ofSeconds(5);
            }
            if (startupMin == null) {
                startupMin = Duration.ofSeconds(1);
            }
            if (startupMax == null) {
                startupMax = Duration.ofSeconds(30);
            }
            if (staleAfter == null) {
                staleAfter = Duration.ofMinutes(5);
            }
        }
    }

    /**
     * How often unsynced metric deltas are flushed. The default is 5 seconds.
     */
    public record Metrics(Duration flushInterval) {

        public Metrics {
            if (flushInterval == null || flushInterval.isZero() || flushInterval.isNegative()) {
                flushInterval = Duration.ofSeconds(5);
            }
        }
    }
}
