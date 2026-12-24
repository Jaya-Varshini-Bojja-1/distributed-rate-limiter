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
import java.util.concurrent.locks.LockSupport;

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
    void overlappingCallersRetryAfterTheSharedConnectFails() throws Exception {
        int port = closedPort();
        RedisClientSettings settings = RedisClientSettings.of("127.0.0.1", port);
        CountDownLatch insideConnect = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger connects = new AtomicInteger();
        AtomicReference<RedisTokenBucketRateLimiter> connected = new AtomicReference<>();
        SharedRateLimiter limiter = new SharedRateLimiter(settings, ignored -> {
            if (connects.incrementAndGet() == 1) {
                insideConnect.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to finish connect");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("connect interrupted", exception);
                }
                throw new IllegalStateException("down");
            }
            RedisTokenBucketRateLimiter client = LettuceRateLimiterClient.connect(settings);
            connected.set(client);
            return client;
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicReference<Thread> waiter = new AtomicReference<>();
        try {
            Future<ConsumeResult> first = pool.submit(() -> limiter.tryConsume(7, 8, 1, 1, 60));
            assertTrue(insideConnect.await(5, TimeUnit.SECONDS));
            Future<ConsumeResult> second = pool.submit(() -> {
                waiter.set(Thread.currentThread());
                return limiter.tryConsume(7, 8, 1, 1, 60);
            });
            awaitSharedJoin(waiter);
            assertEquals(1, limiter.connectAttempts());
            release.countDown();

            assertEquals(Outcome.UNAVAILABLE, first.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(Outcome.UNAVAILABLE, second.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(2, connects.get());
            assertEquals(2, limiter.connectAttempts());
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
    void overlappingCallersStayUnavailableWhenTheRetryConnectAlsoFails() throws Exception {
        CountDownLatch insideConnect = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger connects = new AtomicInteger();
        SharedRateLimiter limiter = new SharedRateLimiter(
                RedisClientSettings.of("127.0.0.1", 1),
                settings -> {
                    if (connects.incrementAndGet() == 1) {
                        insideConnect.countDown();
                        try {
                            if (!release.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("timed out waiting to finish connect");
                            }
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("connect interrupted", exception);
                        }
                    }
                    throw new IllegalStateException("down");
                });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicReference<Thread> waiter = new AtomicReference<>();
        try {
            Future<ConsumeResult> first = pool.submit(() -> limiter.tryConsume(1, 1, 1, 1, 60));
            assertTrue(insideConnect.await(5, TimeUnit.SECONDS));
            Future<ConsumeResult> second = pool.submit(() -> {
                waiter.set(Thread.currentThread());
                return limiter.tryConsume(1, 1, 1, 1, 60);
            });
            awaitSharedJoin(waiter);
            assertEquals(1, limiter.connectAttempts());
            release.countDown();

            assertEquals(Outcome.UNAVAILABLE, first.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(Outcome.UNAVAILABLE, second.get(5, TimeUnit.SECONDS).outcome());
            assertEquals(2, connects.get());
            assertEquals(2, limiter.connectAttempts());
            assertEquals(2, limiter.consumeAttempts());
            limiter.close();
            assertEquals(0, limiter.delegateCloses());
        } finally {
            release.countDown();
            limiter.close();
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

    private static void awaitSharedJoin(AtomicReference<Thread> waiter) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Thread thread = waiter.get();
            if (thread != null && blockedInSharedJoin(thread)) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        fail("second caller did not join the in-flight connect");
    }

    private static boolean blockedInSharedJoin(Thread thread) {
        boolean inJoin = false;
        boolean inCurrent = false;
        for (StackTraceElement frame : thread.getStackTrace()) {
            if ("java.util.concurrent.CompletableFuture".equals(frame.getClassName())
                    && ("join".equals(frame.getMethodName()) || "waitingGet".equals(frame.getMethodName()))) {
                inJoin = true;
            }
            if ("com.ratelimiter.gateway.config.SharedRateLimiter".equals(frame.getClassName())
                    && "current".equals(frame.getMethodName())) {
                inCurrent = true;
            }
        }
        return inJoin && inCurrent;
    }

    private static int closedPort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
