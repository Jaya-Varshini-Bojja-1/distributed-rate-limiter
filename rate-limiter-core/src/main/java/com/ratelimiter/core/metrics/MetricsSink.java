package com.ratelimiter.core.metrics;

import java.time.Duration;

/**
 * Redis writes for one flush. The caller holds no buffer lock across these methods.
 * A lost reply is not exactly-once: the flusher retries the same deltas.
 */
public interface MetricsSink {

    void increment(String key, String field, long delta);

    void expire(String key, Duration ttl);
}
