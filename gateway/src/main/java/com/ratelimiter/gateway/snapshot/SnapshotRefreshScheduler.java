package com.ratelimiter.gateway.snapshot;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.gateway.config.GatewayProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

/**
 * One non-daemon thread. The first poll is queued immediately and does not block startup.
 * After the first accepted snapshot, failures stay on the steady interval.
 */
public final class SnapshotRefreshScheduler implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(SnapshotRefreshScheduler.class);

    private final Object lock = new Object();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final SnapshotClient client;
    private final SnapshotRefresher refresher;
    private final RefreshSchedule schedule;
    private final ScheduledExecutorService executor;
    private final Duration readTimeout;
    private final Runnable afterSuccessfulRefresh;
    private ScheduledFuture<?> pending;
    private boolean accepted;
    private int startupFailures;

    public SnapshotRefreshScheduler(
            GatewayProperties properties,
            SnapshotHolder holder,
            ObjectMapper mapper,
            Clock clock) {
        this(properties, holder, mapper, clock, null);
    }

    public SnapshotRefreshScheduler(
            GatewayProperties properties,
            SnapshotHolder holder,
            ObjectMapper mapper,
            Clock clock,
            Runnable afterSuccessfulRefresh) {
        this.afterSuccessfulRefresh = afterSuccessfulRefresh;
        GatewayProperties.Snapshot snapshot = properties.snapshot();
        this.readTimeout = snapshot.readTimeout();
        this.schedule = new RefreshSchedule(
                snapshot.interval(),
                snapshot.jitter(),
                snapshot.startupMin(),
                snapshot.startupMax());
        if (!snapshot.enabled()) {
            this.client = null;
            this.refresher = null;
            this.executor = null;
            return;
        }
        if (properties.internalToken() == null) {
            throw new IllegalStateException("INTERNAL_TOKEN is required");
        }
        this.client = new SnapshotClient(
                properties.configBaseUrl(),
                snapshot.connectTimeout(),
                snapshot.readTimeout(),
                properties.internalToken());
        this.refresher = new SnapshotRefresher(client, holder, mapper, clock, snapshot.staleAfter());
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "snapshot-refresh");
            thread.setDaemon(false);
            return thread;
        });
        arm(Duration.ZERO);
    }

    @Override
    public void destroy() {
        ScheduledExecutorService pool;
        synchronized (lock) {
            if (!stopped.compareAndSet(false, true)) {
                return;
            }
            if (pending != null) {
                pending.cancel(true);
            }
            pool = executor;
        }
        if (client != null) {
            client.close();
        }
        if (pool != null) {
            pool.shutdownNow();
            try {
                pool.awaitTermination(Math.max(readTimeout.toMillis(), 0), TimeUnit.MILLISECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void arm(Duration delay) {
        if (executor == null) {
            return;
        }
        synchronized (lock) {
            if (stopped.get()) {
                return;
            }
            try {
                pending = executor.schedule(this::tick, Math.max(delay.toNanos(), 0), TimeUnit.NANOSECONDS);
            } catch (RejectedExecutionException exception) {
                log.warn("Snapshot refresh was not rescheduled");
            }
        }
    }

    private void tick() {
        if (stopped.get()) {
            return;
        }
        boolean ok = false;
        try {
            ok = refresher.refreshOnce();
        } catch (RuntimeException exception) {
            log.warn("Snapshot refresh failed error={}", exception.getClass().getSimpleName());
        }
        if (stopped.get()) {
            return;
        }
        if (ok) {
            accepted = true;
            startupFailures = 0;
            notifyRefreshSuccess();
        } else if (!accepted) {
            startupFailures++;
        }
        arm(schedule.nextDelay(accepted, startupFailures, ThreadLocalRandom.current()));
    }

    private void notifyRefreshSuccess() {
        if (afterSuccessfulRefresh == null) {
            return;
        }
        try {
            afterSuccessfulRefresh.run();
        } catch (RuntimeException exception) {
            log.warn("Snapshot age publish failed: {}", exception.toString());
        }
    }
}
