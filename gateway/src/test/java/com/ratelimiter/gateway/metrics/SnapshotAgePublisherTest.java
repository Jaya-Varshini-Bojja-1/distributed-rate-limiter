package com.ratelimiter.gateway.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.ratelimiter.core.metrics.MetricsFlusher;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;

import org.junit.jupiter.api.Test;

class SnapshotAgePublisherTest {

    @Test
    void noSnapshotWritesNothing() {
        AtomicInteger writes = new AtomicInteger();
        publisher(new SnapshotHolder(), Instant.EPOCH, (key, value, ttl) -> writes.incrementAndGet()).publish();
        assertEquals(0, writes.get());
    }

    @Test
    void ageAndTtlAreWrittenTogether() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.recordUnchanged(Instant.parse("2026-12-20T00:00:00Z"));
        AtomicReference<String> key = new AtomicReference<>();
        AtomicReference<String> value = new AtomicReference<>();
        AtomicReference<Duration> ttl = new AtomicReference<>();
        publisher(holder, Instant.parse("2026-12-20T00:00:08Z"), (writtenKey, writtenValue, writtenTtl) -> {
            key.set(writtenKey);
            value.set(writtenValue);
            ttl.set(writtenTtl);
        }).publish();

        assertEquals("rl:metrics:snapshot_age:gw-1", key.get());
        assertEquals("8", value.get());
        assertEquals(Duration.ofHours(24), ttl.get());
        assertEquals(MetricsFlusher.TTL, ttl.get());
    }

    @Test
    void aFutureRefreshClampsAgeToZero() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.recordUnchanged(Instant.parse("2026-12-20T00:00:10Z"));
        AtomicReference<String> value = new AtomicReference<>();
        publisher(holder, Instant.parse("2026-12-20T00:00:08Z"), (key, written, ttl) -> value.set(written)).publish();
        assertEquals("0", value.get());
    }

    @Test
    void aRedisFailureIsSwallowed() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.recordChanged(Instant.EPOCH, "etag");
        SnapshotAgePublisher publisher = publisher(holder, Instant.EPOCH.plusSeconds(1), (key, value, ttl) -> {
            throw new IllegalStateException("redis down");
        });

        publisher.publish();
        assertTrue(holder.lastSuccessfulRefreshAt() != null);
    }

    private static SnapshotAgePublisher publisher(SnapshotHolder holder, Instant now, SnapshotAgeStore store) {
        return new SnapshotAgePublisher("gw-1", holder, Clock.fixed(now, ZoneOffset.UTC), store);
    }
}
