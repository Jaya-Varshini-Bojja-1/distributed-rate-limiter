package com.ratelimiter.config.metrics;

public record MetricsSummaryResponse(long allowed, long denied, long failOpen) {
}
