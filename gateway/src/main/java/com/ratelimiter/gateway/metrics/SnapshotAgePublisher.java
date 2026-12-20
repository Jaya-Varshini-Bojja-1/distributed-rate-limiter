package com.ratelimiter.gateway.metrics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.ratelimiter.core.metrics.MetricsFlusher;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Overwrites this gateway's snapshot age. A Redis failure is logged and swallowed.
 * This is not a counter and it does not touch the delta buffer or the token bucket.
 */
public final class SnapshotAgePublisher {

    private static final Logger log = LoggerFactory.getLogger(SnapshotAgePublisher.class);

    private final String instanceId;
    private final SnapshotHolder holder;
    private final Clock clock;
    private final SnapshotAgeStore store;

    public SnapshotAgePublisher(String instanceId, SnapshotHolder holder, Clock clock, SnapshotAgeStore store) {
        this.instanceId = InstanceIds.parse(instanceId);
        if (holder == null) {
            throw new IllegalArgumentException("holder is required");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        if (store == null) {
            throw new IllegalArgumentException("store is required");
        }
        this.holder = holder;
        this.clock = clock;
        this.store = store;
    }

    public void publish() {
        try {
            Instant refreshedAt = holder.lastSuccessfulRefreshAt();
            if (refreshedAt == null) {
                return;
            }
            long ageSeconds = Duration.between(refreshedAt, clock.instant()).toSeconds();
            if (ageSeconds < 0) {
                ageSeconds = 0;
            }
            store.setWithTtl(InstanceIds.redisKey(instanceId), Long.toString(ageSeconds), MetricsFlusher.TTL);
        } catch (RuntimeException exception) {
            log.warn("Snapshot age publish failed: {}", exception.toString());
        }
    }
}
