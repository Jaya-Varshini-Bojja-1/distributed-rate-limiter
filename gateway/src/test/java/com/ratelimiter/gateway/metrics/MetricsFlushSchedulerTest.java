package com.ratelimiter.gateway.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.ratelimiter.core.metrics.MetricsDeltaBuffer;
import com.ratelimiter.core.metrics.MetricsSink;

import org.junit.jupiter.api.Test;

class MetricsFlushSchedulerTest {

    @Test
    void oneThreadKeepsFlushingAfterAFailureAndDestroyStopsIt() throws Exception {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordFailOpen();
        AtomicInteger calls = new AtomicInteger();
        Set<String> names = ConcurrentHashMap.newKeySet();
        AtomicBoolean daemon = new AtomicBoolean(true);
        MetricsSink sink = new MetricsSink() {
            @Override
            public void increment(String key, String field, long delta) {
                names.add(Thread.currentThread().getName());
                daemon.set(Thread.currentThread().isDaemon());
                buffer.recordFailOpen();
                if (calls.incrementAndGet() < 3) {
                    throw new IllegalStateException("redis down");
                }
            }

            @Override
            public void expire(String key, Duration ttl) {
                buffer.recordFailOpen();
            }
        };
        MetricsFlushScheduler scheduler = new MetricsFlushScheduler(buffer, sink, Duration.ofMillis(30));
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
            while (calls.get() < 3 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(Set.of("metrics-flush"), names);
            assertFalse(daemon.get());
            assertTrue(calls.get() >= 3);
        } finally {
            scheduler.destroy();
        }
        Thread.sleep(40);
        int settled = calls.get();
        Thread.sleep(120);
        assertEquals(settled, calls.get());
    }
}
