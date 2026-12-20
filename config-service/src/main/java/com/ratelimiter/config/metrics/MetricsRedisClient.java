package com.ratelimiter.config.metrics;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;

/**
 * Read-only client for metric hashes. Timeouts match the gateway limiter: 100 ms command, 500 ms connect.
 * Construction does not open a connection, and a later failure does not affect other admin routes.
 */
@Component
public final class MetricsRedisClient implements DisposableBean {

    private static final Duration COMMAND_TIMEOUT = Duration.ofMillis(100);
    private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(500);

    private final LettuceConnectionFactory connectionFactory;
    private final StringRedisTemplate redis;

    public MetricsRedisClient(
            @Value("${config.redis.host:localhost}") String host,
            @Value("${config.redis.port:6379}") int port,
            @Value("${config.redis.password:}") String password) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(host, port);
        if (password != null && !password.isBlank()) {
            standalone.setPassword(password);
        }
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(COMMAND_TIMEOUT)
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder()
                                .connectTimeout(CONNECT_TIMEOUT)
                                .build())
                        .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                        .build())
                .build();
        this.connectionFactory = new LettuceConnectionFactory(standalone, client);
        this.connectionFactory.setShareNativeConnection(true);
        this.connectionFactory.setEagerInitialization(false);
        this.connectionFactory.afterPropertiesSet();
        this.redis = new StringRedisTemplate(connectionFactory);
        this.redis.afterPropertiesSet();
    }

    public Map<String, String> entries(String key) {
        Map<Object, Object> raw = redis.opsForHash().entries(key);
        Map<String, String> copy = new LinkedHashMap<>();
        for (Map.Entry<Object, Object> entry : raw.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                copy.put(entry.getKey().toString(), entry.getValue().toString());
            }
        }
        return copy;
    }

    public Map<String, String> valuesByKey(String pattern) {
        Map<String, String> found = new LinkedHashMap<>();
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(100).build();
        Cursor<String> cursor = redis.scan(options);
        try {
            while (cursor.hasNext()) {
                String key = cursor.next();
                String value = redis.opsForValue().get(key);
                if (key != null && value != null) {
                    found.put(key, value);
                }
            }
        } finally {
            cursor.close();
        }
        return found;
    }

    @Override
    public void destroy() {
        connectionFactory.destroy();
    }
}
