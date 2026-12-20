package com.ratelimiter.gateway.metrics;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.ratelimiter.core.metrics.MetricsDeltaBuffer;
import com.ratelimiter.core.metrics.MetricsFlusher;
import com.ratelimiter.core.metrics.MetricsSink;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

/**
 * One non-daemon thread. Flushes do not overlap. A flush failure stays on this thread
 * and does not change rate-limit decisions. Snapshot age is published after every flush,
 * including an empty buffer and a failed delta flush.
 */
public final class MetricsFlushScheduler implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(MetricsFlushScheduler.class);

    private final MetricsDeltaBuffer buffer;
    private final MetricsSink sink;
    private final SnapshotAgePublisher snapshotAge;
    private final MetricsFlusher flusher = new MetricsFlusher();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final ScheduledExecutorService executor;

    public MetricsFlushScheduler(
            MetricsDeltaBuffer buffer,
            MetricsSink sink,
            Duration interval,
            SnapshotAgePublisher snapshotAge) {
        if (buffer == null) {
            throw new IllegalArgumentException("buffer is required");
        }
        if (sink == null) {
            throw new IllegalArgumentException("sink is required");
        }
        if (interval == null || interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        if (snapshotAge == null) {
            throw new IllegalArgumentException("snapshotAge is required");
        }
        this.buffer = buffer;
        this.sink = sink;
        this.snapshotAge = snapshotAge;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "metrics-flush");
            thread.setDaemon(false);
            return thread;
        });
        long delay = interval.toMillis();
        executor.scheduleWithFixedDelay(this::flush, delay, delay, TimeUnit.MILLISECONDS);
    }

    @Override
    public void destroy() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }
        executor.shutdownNow();
        try {
            executor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void flush() {
        if (stopped.get()) {
            return;
        }
        try {
            flusher.flush(buffer, sink);
        } catch (RuntimeException exception) {
            log.warn("Metrics flush failed: {}", exception.toString());
        } finally {
            publishAge();
        }
    }

    private void publishAge() {
        try {
            snapshotAge.publish();
        } catch (RuntimeException exception) {
            log.warn("Snapshot age publish failed: {}", exception.toString());
        }
    }
}
