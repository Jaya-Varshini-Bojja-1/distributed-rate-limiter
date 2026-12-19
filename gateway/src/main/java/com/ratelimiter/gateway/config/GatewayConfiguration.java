package com.ratelimiter.gateway.config;

import com.ratelimiter.core.redis.LettuceRateLimiterClient;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayConfiguration {

    @Bean
    SnapshotHolder snapshotHolder() {
        return new SnapshotHolder();
    }

    @Bean
    SharedRateLimiter sharedRateLimiter(GatewayProperties properties) {
        GatewayProperties.Redis redis = properties.redis();
        RedisClientSettings settings = RedisClientSettings.of(redis.host(), redis.port(), redis.password());
        return new SharedRateLimiter(settings, LettuceRateLimiterClient::connect);
    }
}
