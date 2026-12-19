package com.ratelimiter.core.metrics;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Unsynced metric increments for one gateway. {@link #recordAllowed}, {@link #recordDenied},
 * and {@link #recordFailOpen} only touch this map. Redis I/O stays in the flusher, outside the lock.
 */
public class MetricsDeltaBuffer {

    private final Object lock = new Object();
    private Map<DeltaKey, Long> pending = new HashMap<>();

    public void recordAllowed(long policyId) {
        add(new DeltaKey(Kind.ALLOWED, MetricNames.policyField(policyId)), 1);
    }

    public void recordDenied(long policyId) {
        add(new DeltaKey(Kind.DENIED, MetricNames.policyField(policyId)), 1);
    }

    public void recordFailOpen() {
        add(new DeltaKey(Kind.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD), 1);
    }

    /**
     * Swaps out the pending map. Later records stay in the new map and are not part of this snapshot.
     */
    public Map<DeltaKey, Long> capture() {
        synchronized (lock) {
            if (pending.isEmpty()) {
                return Map.of();
            }
            Map<DeltaKey, Long> snapshot = pending;
            pending = new HashMap<>();
            return Collections.unmodifiableMap(snapshot);
        }
    }

    /**
     * Adds a snapshot back after Redis did not acknowledge the flush. Counts recorded during the flush are kept.
     */
    public void restore(Map<DeltaKey, Long> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        synchronized (lock) {
            for (Map.Entry<DeltaKey, Long> entry : snapshot.entrySet()) {
                pending.merge(entry.getKey(), entry.getValue(), Long::sum);
            }
        }
    }

    private void add(DeltaKey key, long amount) {
        synchronized (lock) {
            pending.merge(key, amount, Long::sum);
        }
    }

    public enum Kind {
        ALLOWED,
        DENIED,
        FAIL_OPEN
    }

    public record DeltaKey(Kind kind, String field) {
    }
}
