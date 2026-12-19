package com.ratelimiter.config.metrics;

public record PolicyMetricResponse(
        long policyId,
        String planCode,
        String pathPattern,
        String httpMethod,
        long allowed,
        long denied) {
}
