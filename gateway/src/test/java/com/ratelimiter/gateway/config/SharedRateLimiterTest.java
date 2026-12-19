package com.ratelimiter.gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.net.ServerSocket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.core.redis.LettuceRateLimiterClient;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.core.redis.RedisTokenBucketRateLimiter;

import org.junit.jupiter.api.Test;

class SharedRateLimiterTest {

    @Test
    void redisTimeoutsStayAtTheMilestone3Values() {
        assertEquals(100, RedisClientSettings.COMMAND_TIMEOUT.toMillis());
        assertEquals(500, RedisClientSettings.CONNECT_TIMEOUT.toMillis());
    }

    @Test
    void aThrownConnectBecomesUnavailable() {
        SharedRateLimiter limiter = new SharedRateLimiter(
                RedisClientSettings.of("127.0.0.1", 1),
                settings -> {
                    throw new IllegalStateException("down");
                });

        ConsumeResult result = limiter.tryConsume(1, 1, 1, 1, 60);

        assertEquals(Outcome.UNAVAILABLE, result.outcome());
        assertEquals(0, result.limit());
        assertEquals(0, result.remaining());
        assertEquals(1, limiter.connectAttempts());
        assertEquals(1, limiter.consumeAttempts());
        limiter.close();
        limiter.close();
        assertEquals(0, limiter.delegateCloses());
    }

    @Test
    void aFailedConnectIsRetriedOnTheNextConsume() throws Exception {
        int port = closedPort();
        RedisClientSettings settings = RedisClientSettings.of("127.0.0.1", port);
        AtomicInteger connects = new AtomicInteger();
        SharedRateLimiter limiter = new SharedRateLimiter(settings, ignored -> {
            if (connects.incrementAndGet() == 1) {
                throw new IllegalStateException("down");
            }
            return LettuceRateLimiterClient.connect(settings);
        });

        try {
            assertEquals(Outcome.UNAVAILABLE, limiter.tryConsume(1, 1, 1, 1, 60).outcome());
            assertEquals(1, limiter.connectAttempts());

            ConsumeResult retried = limiter.tryConsume(1, 1, 1, 1, 60);

            assertEquals(Outcome.UNAVAILABLE, retried.outcome());
            assertEquals(2, connects.get());
            assertEquals(2, limiter.connectAttempts());
            assertEquals(2, limiter.consumeAttempts());
            limiter.close();
            assertEquals(1, limiter.delegateCloses());
        } finally {
            limiter.close();
        }
    }

    @Test
    void overlappingConsumesShareOneConnect() throws Exception {
        int port = closedPort();
        RedisClientSettings settings = RedisClientSettings.of("127.0.0.1", port);
        CountDownLatch insideConnect = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<RedisTokenBucketRateLimiter> connected = new AtomicReference<>();
        SharedRateLimiter limiter = new SharedRateLimiter(settings, ignored -> {
            insideConnect.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to finish connect");
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("connect interrupted", exception);
            }
            RedisTokenBucketRateLimiter client = LettuceRateLimiterClient.connect(settings);
            connected.set(client);
            return client;
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<ConsumeResult> first = pool.submit(() -> limiter.tryConsume(7, 8, 1, 1, 60));
            assertTrue(insideConnect.await(5, TimeUnit.SECONDS));
            Future<ConsumeResult> second = pool.submit(() -> limiter.tryConsume(7, 8, 1, 1, 60));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (limiter.consumeAttempts() < 2) {
                if (System.nanoTime() > deadline) {
                    fail("second consume did not start");
                }
                Thread.sleep(10);
            }
            Thread.sleep(50);
            assertEquals(1, limiter.connectAttempts());
            release.countDown();

            assertEquals(Outcome.UNAVAILABLE, first.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(Outcome.UNAVAILABLE, second.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(1, limiter.connectAttempts());
            assertEquals(2, limiter.consumeAttempts());
            limiter.close();
            assertEquals(1, limiter.delegateCloses());
        } finally {
            release.countDown();
            limiter.close();
            RedisTokenBucketRateLimiter client = connected.get();
            if (client != null) {
                client.close();
            }
            pool.shutdownNow();
        }
    }

    @Test
    void closeReleasesTheSharedClientOnce() throws Exception {
        int port = closedPort();
        RedisClientSettings settings = RedisClientSettings.of("127.0.0.1", port);
        RedisTokenBucketRateLimiter real = LettuceRateLimiterClient.connect(settings);
        SharedRateLimiter limiter = new SharedRateLimiter(settings, ignored -> real);

        try {
            assertEquals(Outcome.UNAVAILABLE, limiter.tryConsume(1, 1, 1, 1, 60).outcome());
            limiter.close();
            limiter.close();
            assertEquals(1, limiter.delegateCloses());
        } finally {
            real.close();
        }
    }

    private static int closedPort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
