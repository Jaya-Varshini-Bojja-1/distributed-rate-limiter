package com.ratelimiter.gateway.metrics;

import java.time.Duration;

/**
 * One Redis write of the current snapshot age. The value and its TTL go in the same command.
 */
public interface SnapshotAgeStore {

    void setWithTtl(String key, String value, Duration ttl);
}
