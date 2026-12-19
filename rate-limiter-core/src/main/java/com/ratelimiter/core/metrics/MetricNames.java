package com.ratelimiter.core.metrics;

/**
 * Redis hashes for best-effort gateway metrics. These are not bucket keys.
 * {@code config-service} copies the same strings and must not depend on this module.
 */
public final class MetricNames {

    public static final String ALLOWED = "rl:metrics:allowed";
    public static final String DENIED = "rl:metrics:denied";
    public static final String FAIL_OPEN = "rl:metrics:fail_open";
    public static final String FAIL_OPEN_FIELD = "total";

    private MetricNames() {
    }

    public static String redisKey(MetricsDeltaBuffer.Kind kind) {
        if (kind == null) {
            throw new IllegalArgumentException("kind is required");
        }
        return switch (kind) {
            case ALLOWED -> ALLOWED;
            case DENIED -> DENIED;
            case FAIL_OPEN -> FAIL_OPEN;
        };
    }

    public static String policyField(long policyId) {
        if (policyId <= 0) {
            throw new IllegalArgumentException("policyId must be positive");
        }
        return Long.toString(policyId);
    }
}
