package com.ratelimiter.gateway.metrics;

import java.util.regex.Pattern;

/**
 * Gateway process identity for snapshot-age keys. Traffic counters stay global.
 */
public final class InstanceIds {

    public static final String KEY_PREFIX = "rl:metrics:snapshot_age:";

    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$");

    private InstanceIds() {
    }

    public static String parse(String raw) {
        if (raw == null || !ID.matcher(raw).matches()) {
            throw new IllegalArgumentException(
                    "GATEWAY_INSTANCE_ID must match [A-Za-z0-9][A-Za-z0-9_-]{0,31}");
        }
        return raw;
    }

    public static String redisKey(String instanceId) {
        return KEY_PREFIX + parse(instanceId);
    }
}
