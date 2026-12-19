package com.ratelimiter.gateway.config;

import java.time.Clock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.core.redis.LettuceRateLimiterClient;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.gateway.health.SnapshotHealthIndicator;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.snapshot.SnapshotRefreshScheduler;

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

    @Bean
    SnapshotRefreshScheduler snapshotRefreshScheduler(
            GatewayProperties properties,
            SnapshotHolder holder,
            ObjectMapper mapper) {
        return new SnapshotRefreshScheduler(properties, holder, mapper, Clock.systemUTC());
    }

    @Bean
    SnapshotHealthIndicator snapshotHealthIndicator(SnapshotHolder holder) {
        return new SnapshotHealthIndicator(holder, Clock.systemUTC());
    }
}

