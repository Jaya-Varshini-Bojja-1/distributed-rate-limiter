package com.ratelimiter.gateway.metrics;

import java.time.Duration;

import com.ratelimiter.core.metrics.MetricsSink;
import com.ratelimiter.core.redis.RedisClientSettings;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;

/**
 * One long-lived Lettuce connection for metric hashes. It is not the bucket connection
 * and it is not opened per request. The first command connects; startup does not.
 */
public final class LettuceMetricsSink implements MetricsSink, SnapshotAgeStore, DisposableBean {

    private final LettuceConnectionFactory connectionFactory;
    private final StringRedisTemplate redis;

    public LettuceMetricsSink(RedisClientSettings settings) {
        if (settings == null) {
            throw new IllegalArgumentException("settings are required");
        }
        this.connectionFactory = factory(settings);
        this.redis = new StringRedisTemplate(connectionFactory);
        this.redis.afterPropertiesSet();
    }

    @Override
    public void increment(String key, String field, long delta) {
        redis.opsForHash().increment(key, field, delta);
    }

    @Override
    public void expire(String key, Duration ttl) {
        redis.expire(key, ttl);
    }

    /**
     * One {@code SET key value PX} command. The TTL is not a follow-up {@code EXPIRE}.
     */
    @Override
    public void setWithTtl(String key, String value, Duration ttl) {
        redis.opsForValue().set(key, value, ttl);
    }

    @Override
    public void destroy() {
        connectionFactory.destroy();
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
        LettuceConnectionFactory factory = new LettuceConnectionFactory(standalone, client);
        factory.setShareNativeConnection(true);
        factory.setEagerInitialization(false);
        factory.afterPropertiesSet();
        return factory;
    }
}
