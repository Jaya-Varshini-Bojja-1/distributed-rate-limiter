package com.ratelimiter.core.metrics;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends one captured delta snapshot with {@code HINCRBY}, then refreshes the metric-key TTL.
 * The snapshot is dropped only after every command returns. A failure or a lost reply restores
 * the whole snapshot, so a later flush can double-count. This is best-effort, not exactly-once.
 */
public final class MetricsFlusher {

    public static final Duration TTL = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(MetricsFlusher.class);

    public void flush(MetricsDeltaBuffer buffer, MetricsSink sink) {
        if (buffer == null) {
            throw new IllegalArgumentException("buffer is required");
        }
        if (sink == null) {
            throw new IllegalArgumentException("sink is required");
        }
        Map<MetricsDeltaBuffer.DeltaKey, Long> snapshot = buffer.capture();
        if (snapshot.isEmpty()) {
            return;
        }
        try {
            for (Map.Entry<MetricsDeltaBuffer.DeltaKey, Long> entry : ordered(snapshot)) {
                MetricsDeltaBuffer.DeltaKey key = entry.getKey();
                sink.increment(MetricNames.redisKey(key.kind()), key.field(), entry.getValue());
            }
            sink.expire(MetricNames.ALLOWED, TTL);
            sink.expire(MetricNames.DENIED, TTL);
            sink.expire(MetricNames.FAIL_OPEN, TTL);
        } catch (RuntimeException exception) {
            buffer.restore(snapshot);
            log.warn("Metrics flush failed: {}", exception.toString());
        }
    }

    private static List<Map.Entry<MetricsDeltaBuffer.DeltaKey, Long>> ordered(
            Map<MetricsDeltaBuffer.DeltaKey, Long> snapshot) {
        List<Map.Entry<MetricsDeltaBuffer.DeltaKey, Long>> entries = new ArrayList<>(snapshot.entrySet());
        entries.sort(Comparator
                .comparing((Map.Entry<MetricsDeltaBuffer.DeltaKey, Long> entry) -> entry.getKey().kind().name())
                .thenComparing(entry -> entry.getKey().field()));
        return entries;
    }
}
