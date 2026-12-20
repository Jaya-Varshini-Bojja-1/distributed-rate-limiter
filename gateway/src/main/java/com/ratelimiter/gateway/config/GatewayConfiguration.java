package com.ratelimiter.gateway.config;

import java.time.Clock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.core.metrics.MetricsDeltaBuffer;
import com.ratelimiter.core.redis.LettuceRateLimiterClient;
import com.ratelimiter.core.redis.RedisClientSettings;
import com.ratelimiter.gateway.health.SnapshotHealthIndicator;
import com.ratelimiter.gateway.metrics.GatewayMetrics;
import com.ratelimiter.gateway.metrics.InstanceIds;
import com.ratelimiter.gateway.metrics.LettuceMetricsSink;
import com.ratelimiter.gateway.metrics.MetricsFlushScheduler;
import com.ratelimiter.gateway.metrics.SnapshotAgePublisher;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.snapshot.SnapshotRefreshScheduler;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.annotation.Value;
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
    SnapshotAgePublisher snapshotAgePublisher(
            @Value("${gateway.instance-id:gw-1}") String instanceId,
            SnapshotHolder holder,
            LettuceMetricsSink sink) {
        return new SnapshotAgePublisher(InstanceIds.parse(instanceId), holder, Clock.systemUTC(), sink);
    }

    @Bean
    SnapshotRefreshScheduler snapshotRefreshScheduler(
            GatewayProperties properties,
            SnapshotHolder holder,
            ObjectMapper mapper,
            SnapshotAgePublisher snapshotAge) {
        return new SnapshotRefreshScheduler(
                properties,
                holder,
                mapper,
                Clock.systemUTC(),
                snapshotAge::publish);
    }

    @Bean
    SnapshotHealthIndicator snapshotHealthIndicator(
            SnapshotHolder holder,
            @Value("${gateway.instance-id:gw-1}") String instanceId) {
        return new SnapshotHealthIndicator(holder, Clock.systemUTC(), InstanceIds.parse(instanceId));
    }

    @Bean
    GatewayMetrics gatewayMetrics(MeterRegistry registry) {
        return new GatewayMetrics(new MetricsDeltaBuffer(), registry);
    }

    @Bean
    LettuceMetricsSink lettuceMetricsSink(GatewayProperties properties) {
        GatewayProperties.Redis redis = properties.redis();
        return new LettuceMetricsSink(RedisClientSettings.of(redis.host(), redis.port(), redis.password()));
    }

    @Bean
    MetricsFlushScheduler metricsFlushScheduler(
            GatewayProperties properties,
            GatewayMetrics metrics,
            LettuceMetricsSink sink,
            SnapshotAgePublisher snapshotAge) {
        return new MetricsFlushScheduler(
                metrics.buffer(),
                sink,
                properties.metrics().flushInterval(),
                snapshotAge);
    }
}

