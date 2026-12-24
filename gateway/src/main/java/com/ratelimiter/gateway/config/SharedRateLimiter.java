package com.ratelimiter.gateway.config;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.RateLimiter;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.core.redis.RedisTokenBucketRateLimiter;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One shared limiter for the process. {@code connect()} is not called while the
 * application starts, so a down Redis does not stop startup. The first authenticated
 * request that needs a decision opens it. Setup failures become {@code UNAVAILABLE}.
 */
public final class SharedRateLimiter implements RateLimiter, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SharedRateLimiter.class);

    private final RedisClientSettings settings;
    private final LimiterConnector connector;
    private final AtomicReference<CompletableFuture<RedisTokenBucketRateLimiter>> startup = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicInteger connectAttempts = new AtomicInteger();
    private final AtomicInteger consumeAttempts = new AtomicInteger();
    private final AtomicInteger delegateCloses = new AtomicInteger();
    private volatile RedisTokenBucketRateLimiter delegate;

    public SharedRateLimiter(RedisClientSettings settings, LimiterConnector connector) {
        if (settings == null) {
            throw new IllegalArgumentException("settings are required");
        }
        if (connector == null) {
            throw new IllegalArgumentException("connector is required");
        }
        this.settings = settings;
        this.connector = connector;
    }

    @Override
    public ConsumeResult tryConsume(
            long clientId,
            long policyId,
            int capacity,
            int refillTokens,
            int refillPeriodSeconds) {
        consumeAttempts.incrementAndGet();
        RedisTokenBucketRateLimiter limiter = current();
        if (limiter == null) {
            return ConsumeResult.unavailable();
        }
        return limiter.tryConsume(clientId, policyId, capacity, refillTokens, refillPeriodSeconds);
    }

    public int connectAttempts() {
        return connectAttempts.get();
    }

    public int consumeAttempts() {
        return consumeAttempts.get();
    }

    public int delegateCloses() {
        return delegateCloses.get();
    }

    @Override
    @PreDestroy
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        RedisTokenBucketRateLimiter limiter = delegate;
        if (limiter != null) {
            delegateCloses.incrementAndGet();
            limiter.close();
        }
    }

    private RedisTokenBucketRateLimiter current() {
        for (int round = 0; round < 2; round++) {
            RedisTokenBucketRateLimiter existing = delegate;
            if (existing != null) {
                return existing;
            }
            CompletableFuture<RedisTokenBucketRateLimiter> created = new CompletableFuture<>();
            CompletableFuture<RedisTokenBucketRateLimiter> previous = startup.compareAndExchange(null, created);
            if (previous == null) {
                return connectFirst(created);
            }
            try {
                return previous.join();
            } catch (CompletionException exception) {
                // The shared attempt failed. A waiter may make one more initialization round.
            }
        }
        return delegate;
    }

    private RedisTokenBucketRateLimiter connectFirst(CompletableFuture<RedisTokenBucketRateLimiter> created) {
        connectAttempts.incrementAndGet();
        try {
            RedisTokenBucketRateLimiter connected = connector.connect(settings);
            delegate = connected;
            created.complete(connected);
            if (closed.get()) {
                closeDelegate(connected);
                return null;
            }
            return connected;
        } catch (RuntimeException exception) {
            log.warn("Redis connection setup failed: {}", exception.toString());
            startup.compareAndSet(created, null);
            created.completeExceptionally(exception);
            return null;
        }
    }

    private void closeDelegate(RedisTokenBucketRateLimiter connected) {
        delegateCloses.incrementAndGet();
        connected.close();
    }

    @FunctionalInterface
    public interface LimiterConnector {
        RedisTokenBucketRateLimiter connect(RedisClientSettings settings);
    }
}
