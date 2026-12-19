package com.ratelimiter.core.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.Set;

import com.ratelimiter.core.redis.RedisClientSettings;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;

/**
 * Happy-path flush against Redis 7. A closed port checks the known-failure retry.
 * This does not claim exactly-once delivery if Redis applies a write and the reply is lost.
 */
@Testcontainers
class MetricsFlushIT {

    private static final long POLICY_ID = 42;

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7"))
            .withExposedPorts(6379);

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;

    @BeforeAll
    static void connect() {
        factory = factory(RedisClientSettings.of(REDIS.getHost(), REDIS.getMappedPort(6379)));
        redis = template(factory);
    }

    @AfterAll
    static void disconnect() {
        if (factory != null) {
            factory.destroy();
        }
    }

    @BeforeEach
    void clear() {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
    }

    @Test
    void aFlushWritesEachDeltaOnceAndASecondFlushDoesNotChangeIt() {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordAllowed(POLICY_ID);
        buffer.recordAllowed(POLICY_ID);
        buffer.recordDenied(POLICY_ID);
        buffer.recordFailOpen();
        MetricsFlusher flusher = new MetricsFlusher();
        RedisSink sink = new RedisSink(redis);

        flusher.flush(buffer, sink);

        assertEquals("2", redis.opsForHash().get(MetricNames.ALLOWED, Long.toString(POLICY_ID)));
        assertEquals("1", redis.opsForHash().get(MetricNames.DENIED, Long.toString(POLICY_ID)));
        assertEquals("1", redis.opsForHash().get(MetricNames.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD));
        assertTrue(redis.getExpire(MetricNames.ALLOWED) > 0);
        assertTrue(redis.getExpire(MetricNames.DENIED) > 0);
        assertTrue(redis.getExpire(MetricNames.FAIL_OPEN) > 0);
        Set<String> keys = redis.keys("rl:*");
        assertTrue(keys.stream().allMatch(key -> key.startsWith("rl:metrics:")));
        assertTrue(keys.stream().noneMatch(key -> key.startsWith("rl:bucket:")));

        flusher.flush(buffer, sink);

        assertEquals("2", redis.opsForHash().get(MetricNames.ALLOWED, Long.toString(POLICY_ID)));
        assertEquals("1", redis.opsForHash().get(MetricNames.DENIED, Long.toString(POLICY_ID)));
        assertEquals("1", redis.opsForHash().get(MetricNames.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD));
    }

    @Test
    void aClosedPortKeepsTheDeltasAndTheNextLiveFlushAppliesThemOnce() throws Exception {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        buffer.recordAllowed(POLICY_ID);
        buffer.recordFailOpen();
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        LettuceConnectionFactory closed = factory(RedisClientSettings.of("127.0.0.1", closedPort));
        MetricsFlusher flusher = new MetricsFlusher();
        long started = System.nanoTime();
        try {
            flusher.flush(buffer, new RedisSink(template(closed)));
        } finally {
            closed.destroy();
        }
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(2)) < 0);

        flusher.flush(buffer, new RedisSink(redis));

        assertEquals("1", redis.opsForHash().get(MetricNames.ALLOWED, Long.toString(POLICY_ID)));
        assertEquals("1", redis.opsForHash().get(MetricNames.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD));
        assertTrue(redis.keys("rl:bucket:*") == null || redis.keys("rl:bucket:*").isEmpty());
    }

    private static LettuceConnectionFactory factory(RedisClientSettings settings) {
        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(settings.host(), settings.port());
        if (settings.password() != null) {
            standalone.setPassword(settings.password());
        }
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(RedisClientSettings.COMMAND_TIMEOUT)
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder()
                                .connectTimeout(RedisClientSettings.CONNECT_TIMEOUT)
                                .build())
                        .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                        .build())
                .build();
        LettuceConnectionFactory connectionFactory = new LettuceConnectionFactory(standalone, client);
        connectionFactory.setShareNativeConnection(true);
        connectionFactory.afterPropertiesSet();
        return connectionFactory;
    }

    private static StringRedisTemplate template(LettuceConnectionFactory connectionFactory) {
        StringRedisTemplate template = new StringRedisTemplate(connectionFactory);
        template.afterPropertiesSet();
        return template;
    }

    private static final class RedisSink implements MetricsSink {

        private final StringRedisTemplate redis;

        private RedisSink(StringRedisTemplate redis) {
            this.redis = redis;
        }

        @Override
        public void increment(String key, String field, long delta) {
            redis.opsForHash().increment(key, field, delta);
        }

        @Override
        public void expire(String key, Duration ttl) {
            redis.expire(key, ttl);
        }
    }
}
