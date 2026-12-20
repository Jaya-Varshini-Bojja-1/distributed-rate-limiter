package com.ratelimiter.config.metrics;

/**
 * Redis metric hashes. These strings match {@code com.ratelimiter.core.metrics.MetricNames}.
 * This module must not depend on rate-limiter-core.
 */
public final class MetricsKeys {

    public static final String ALLOWED = "rl:metrics:allowed";
    public static final String DENIED = "rl:metrics:denied";
    public static final String FAIL_OPEN = "rl:metrics:fail_open";
    public static final String FAIL_OPEN_FIELD = "total";
    /**
     * Per-gateway snapshot age. The gateway writes {@code rl:metrics:snapshot_age:<instanceId>}.
     * This copy stays here so config-service does not depend on rate-limiter-core.
     */
    public static final String SNAPSHOT_AGE_PREFIX = "rl:metrics:snapshot_age:";

    private MetricsKeys() {
    }
}
