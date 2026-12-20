package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.core.metrics.MetricNames;
import com.ratelimiter.core.metrics.MetricsDeltaBuffer;
import com.ratelimiter.core.metrics.MetricsFlusher;
import com.ratelimiter.core.redis.LettuceRateLimiterClient;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.core.redis.RedisTokenBucketRateLimiter;
import com.ratelimiter.gateway.metrics.LettuceMetricsSink;
import com.ratelimiter.gateway.metrics.SnapshotAgePublisher;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class SharedRedisBucketIT {

    private static final int CAPACITY = 20;

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7"))
            .withExposedPorts(6379);

    @Test
    void twoConnectionsAllowOnlyTheSharedCapacity() throws Exception {
        RedisClientSettings settings = settings();
        int callers = CAPACITY * 2;
        try (RedisTokenBucketRateLimiter first = LettuceRateLimiterClient.connect(settings);
                RedisTokenBucketRateLimiter second = LettuceRateLimiterClient.connect(settings)) {
            RedisTokenBucketRateLimiter[] clients = {first, second};
            CountDownLatch gate = new CountDownLatch(callers);
            List<Future<ConsumeResult>> futures = new ArrayList<>();
            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < callers; i++) {
                    RedisTokenBucketRateLimiter client = clients[i % 2];
                    futures.add(pool.submit(() -> {
                        gate.countDown();
                        if (!gate.await(30, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("timed out waiting to start");
                        }
                        return client.tryConsume(42, 7, CAPACITY, 1, 86_400);
                    }));
                }
            }
            int allowed = 0;
            int denied = 0;
            for (Future<ConsumeResult> future : futures) {
                ConsumeResult result = future.get(5, TimeUnit.SECONDS);
                if (result.outcome() == Outcome.ALLOWED) {
                    allowed++;
                } else if (result.outcome() == Outcome.DENIED) {
                    denied++;
                } else {
                    fail("Redis became unavailable during the shared-bucket test");
                }
            }
            assertEquals(CAPACITY, allowed);
            assertEquals(CAPACITY, denied);
        }
    }

    @Test
    void snapshotAgeStaysPerInstanceAndOffTheBucket() {
        RedisClientSettings settings = settings();
        LettuceMetricsSink sink = new LettuceMetricsSink(settings);
        LettuceConnectionFactory factory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(settings.host(), settings.port()));
        factory.afterPropertiesSet();
        StringRedisTemplate redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        try {
            Set<String> before = keys(redis);
            publish(sink, "gw-1", 8);
            publish(sink, "gw-2", 11);
            Set<String> added = keys(redis);
            added.removeAll(before);

            assertEquals(Set.of("rl:metrics:snapshot_age:gw-1", "rl:metrics:snapshot_age:gw-2"), added);
            assertEquals("8", redis.opsForValue().get("rl:metrics:snapshot_age:gw-1"));
            assertEquals("11", redis.opsForValue().get("rl:metrics:snapshot_age:gw-2"));
            assertTtl(redis, "rl:metrics:snapshot_age:gw-1");
            assertTtl(redis, "rl:metrics:snapshot_age:gw-2");
            assertTrue(added.stream().noneMatch(key -> key.startsWith("rl:bucket:")));
            assertTrue(added.stream().noneMatch(key -> key.contains("client")));

            MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
            buffer.recordFailOpen();
            new MetricsFlusher().flush(buffer, sink);
            assertEquals("1", redis.opsForHash().get(MetricNames.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD));
            assertEquals("8", redis.opsForValue().get("rl:metrics:snapshot_age:gw-1"));
            assertEquals("11", redis.opsForValue().get("rl:metrics:snapshot_age:gw-2"));
        } finally {
            sink.destroy();
            factory.destroy();
        }
    }

    private static void publish(LettuceMetricsSink sink, String instanceId, int ageSeconds) {
        SnapshotHolder holder = new SnapshotHolder();
        Instant refreshedAt = Instant.parse("2026-12-20T00:00:00Z");
        holder.recordUnchanged(refreshedAt);
        Clock clock = Clock.fixed(refreshedAt.plusSeconds(ageSeconds), ZoneOffset.UTC);
        new SnapshotAgePublisher(instanceId, holder, clock, sink).publish();
    }

    private static void assertTtl(StringRedisTemplate redis, String key) {
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 23 * 60 * 60 && ttl <= 24 * 60 * 60, key + " ttl " + ttl);
    }

    private static Set<String> keys(StringRedisTemplate redis) {
        Set<String> found = redis.keys("*");
        return found == null ? new HashSet<>() : new HashSet<>(found);
    }

    private static RedisClientSettings settings() {
        return RedisClientSettings.of(REDIS.getHost(), REDIS.getMappedPort(6379));
    }
}
