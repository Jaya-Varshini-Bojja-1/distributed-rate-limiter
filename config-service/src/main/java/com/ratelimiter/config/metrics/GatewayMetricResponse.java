package com.ratelimiter.config.metrics;

public record GatewayMetricResponse(String instanceId, long snapshotAgeSeconds) {
}
