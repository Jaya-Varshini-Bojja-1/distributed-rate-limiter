package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;

import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.gateway.config.GatewayProperties;
import com.ratelimiter.gateway.config.SharedRateLimiter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.http.client.HttpClientProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

@SpringBootTest
class GatewayApplicationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private SharedRateLimiter limiter;

    @Autowired
    private GatewayProperties properties;

    @Autowired
    private HttpClientProperties httpClientProperties;

    @Test
    void contextLoadsWithoutConnectingToRedis() {
        assertEquals(0, limiter.connectAttempts());
        assertEquals(0, limiter.consumeAttempts());
        assertFalse(context.containsBean("redisConnectionFactory"));
        assertEquals(Duration.ofSeconds(2), properties.http().connectTimeout());
        assertEquals(Duration.ofSeconds(10), properties.http().responseTimeout());
        assertEquals(Duration.ofSeconds(2), httpClientProperties.getConnectTimeout());
        assertEquals(Duration.ofSeconds(10), httpClientProperties.getReadTimeout());
        assertEquals(100, RedisClientSettings.COMMAND_TIMEOUT.toMillis());
        assertEquals(500, RedisClientSettings.CONNECT_TIMEOUT.toMillis());
    }
}
