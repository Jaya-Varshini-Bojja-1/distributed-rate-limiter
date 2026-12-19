package com.ratelimiter.core.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class MetricsDeltaBufferTest {

    @Test
    void captureDropsTheSnapshotOnlyWhenTheCallerKeepsIt() {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordAllowed(7);
        buffer.recordAllowed(7);
        buffer.recordDenied(7);
        buffer.recordFailOpen();

        Map<MetricsDeltaBuffer.DeltaKey, Long> snapshot = buffer.capture();

        assertEquals(2L, snapshot.get(allowed(7)));
        assertEquals(1L, snapshot.get(denied(7)));
        assertEquals(1L, snapshot.get(failOpen()));
        assertTrue(buffer.capture().isEmpty());
    }

    @Test
    void restoreMergesTheSnapshotWithIncrementsRecordedDuringTheFlush() {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordAllowed(4);
        Map<MetricsDeltaBuffer.DeltaKey, Long> snapshot = buffer.capture();
        buffer.recordAllowed(4);
        buffer.recordDenied(9);

        buffer.restore(snapshot);

        Map<MetricsDeltaBuffer.DeltaKey, Long> restored = buffer.capture();
        assertEquals(2L, restored.get(allowed(4)));
        assertEquals(1L, restored.get(denied(9)));
        assertEquals(2, restored.size());
    }

    @Test
    void concurrentRecordsAreAllInOneCapture() throws Exception {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        int threads = 32;
        int perThread = 50;
        CountDownLatch gate = new CountDownLatch(threads);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.countDown();
                    if (!gate.await(30, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to start");
                    }
                    for (int n = 0; n < perThread; n++) {
                        buffer.recordAllowed(5);
                        buffer.recordFailOpen();
                    }
                    return null;
                }));
            }
        }
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }

        Map<MetricsDeltaBuffer.DeltaKey, Long> snapshot = buffer.capture();
        long expected = (long) threads * perThread;
        assertEquals(expected, snapshot.get(allowed(5)));
        assertEquals(expected, snapshot.get(failOpen()));
    }

    @Test
    void emptyFlushDoesNotCallTheSink() {
        RecordingSink sink = new RecordingSink();
        new MetricsFlusher().flush(new MetricsDeltaBuffer(), sink);
        assertEquals(0, sink.calls.get());
    }

    @Test
    void aFailedFlushRestoresTheSameDeltasAndTheNextSuccessAppliesThemOnce() {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordAllowed(3);
        buffer.recordDenied(3);
        buffer.recordFailOpen();
        RecordingSink failing = new RecordingSink();
        failing.fail = true;
        MetricsFlusher flusher = new MetricsFlusher();

        flusher.flush(buffer, failing);

        assertEquals(1, failing.increments.size());
        assertTrue(failing.expires.isEmpty());
        Map<MetricsDeltaBuffer.DeltaKey, Long> stillPending = buffer.capture();
        buffer.restore(stillPending);

        RecordingSink succeeding = new RecordingSink();
        flusher.flush(buffer, succeeding);

        assertEquals(3, succeeding.increments.size());
        assertEquals(1L, succeeding.increments.get(MetricNames.ALLOWED).get("3"));
        assertEquals(1L, succeeding.increments.get(MetricNames.DENIED).get("3"));
        assertEquals(1L, succeeding.increments.get(MetricNames.FAIL_OPEN).get(MetricNames.FAIL_OPEN_FIELD));
        assertEquals(List.of(MetricNames.ALLOWED, MetricNames.DENIED, MetricNames.FAIL_OPEN), succeeding.expires);
        assertTrue(buffer.capture().isEmpty());

        flusher.flush(buffer, succeeding);
        assertEquals(3, succeeding.increments.size());
    }

    private static MetricsDeltaBuffer.DeltaKey allowed(long policyId) {
        return new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.ALLOWED, Long.toString(policyId));
    }

    private static MetricsDeltaBuffer.DeltaKey denied(long policyId) {
        return new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.DENIED, Long.toString(policyId));
    }

    private static MetricsDeltaBuffer.DeltaKey failOpen() {
        return new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD);
    }

    /**
     * Applies commands in memory. A failure after the first increment models a known Redis error,
     * not a lost acknowledgement. A lost acknowledgement can still double-count and is not asserted here.
     */
    private static final class RecordingSink implements MetricsSink {

        private final AtomicInteger calls = new AtomicInteger();
        private final Map<String, Map<String, Long>> increments = new HashMap<>();
        private final List<String> expires = new ArrayList<>();
        private boolean fail;

        @Override
        public void increment(String key, String field, long delta) {
            calls.incrementAndGet();
            increments.computeIfAbsent(key, ignored -> new HashMap<>()).merge(field, delta, Long::sum);
            if (fail) {
                throw new IllegalStateException("redis unavailable");
            }
        }

        @Override
        public void expire(String key, Duration ttl) {
            calls.incrementAndGet();
            assertEquals(MetricsFlusher.TTL, ttl);
            expires.add(key);
        }
    }
}
