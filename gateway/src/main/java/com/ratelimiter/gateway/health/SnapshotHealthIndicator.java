package com.ratelimiter.gateway.health;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.snapshot.SnapshotView;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

/**
 * Ready when a snapshot view is loaded. Redis is intentionally not part of this check.
 */
public final class SnapshotHealthIndicator implements HealthIndicator {

    private final SnapshotHolder holder;
    private final Clock clock;
    private final String instanceId;

    public SnapshotHealthIndicator(SnapshotHolder holder, Clock clock, String instanceId) {
        this.holder = holder;
        this.clock = clock;
        this.instanceId = instanceId;
    }

    @Override
    public Health health() {
        SnapshotView view = holder.read();
        if (view == null) {
            return Health.down().build();
        }
        Health.Builder builder = Health.up().withDetail("instanceId", instanceId);
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();
        if (refreshedAt != null) {
            builder.withDetail("lastSuccessfulRefreshAt", refreshedAt.toString());
            builder.withDetail("snapshotAgeSeconds", Duration.between(refreshedAt, clock.instant()).toSeconds());
        }
        return builder.build();
    }
}
