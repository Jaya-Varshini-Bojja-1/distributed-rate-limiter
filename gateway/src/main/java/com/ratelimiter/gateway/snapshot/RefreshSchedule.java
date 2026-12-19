package com.ratelimiter.gateway.snapshot;

import java.time.Duration;
import java.util.Random;

/**
 * Startup uses exponential backoff. After the first accepted snapshot, the delay stays on the steady interval.
 */
public final class RefreshSchedule {

    private static final long FLOOR_MILLIS = 100;

    private final Duration interval;
    private final Duration jitter;
    private final Duration startupMin;
    private final Duration startupMax;

    public RefreshSchedule(Duration interval, Duration jitter, Duration startupMin, Duration startupMax) {
        this.interval = interval;
        this.jitter = jitter;
        this.startupMin = startupMin;
        this.startupMax = startupMax;
    }

    public Duration nextDelay(boolean acceptedSnapshot, int consecutiveStartupFailures, Random random) {
        if (acceptedSnapshot) {
            return steady(random);
        }
        return startup(consecutiveStartupFailures, random);
    }

    private Duration steady(Random random) {
        long jitterNanos = Math.max(0, jitter.toNanos());
        if (jitterNanos == 0) {
            return interval.isNegative() ? Duration.ZERO : interval;
        }
        long delta = random.nextLong(-jitterNanos, jitterNanos + 1);
        long nanos = interval.toNanos() + delta;
        if (nanos < 0) {
            nanos = 0;
        }
        return Duration.ofNanos(nanos);
    }

    private Duration startup(int consecutiveStartupFailures, Random random) {
        long base = startupBaseMillis(consecutiveStartupFailures);
        long spread = Math.round(base * 0.2d);
        long delta = spread == 0 ? 0 : random.nextLong(-spread, spread + 1);
        long millis = base + delta;
        if (millis < FLOOR_MILLIS) {
            millis = FLOOR_MILLIS;
        }
        return Duration.ofMillis(millis);
    }

    private long startupBaseMillis(int consecutiveStartupFailures) {
        int exponent = Math.max(0, consecutiveStartupFailures - 1);
        long min = Math.max(0, startupMin.toMillis());
        long max = Math.max(min, startupMax.toMillis());
        long base = min;
        for (int i = 0; i < exponent; i++) {
            if (base >= max || base > max / 2) {
                return max;
            }
            base = base * 2;
        }
        return Math.min(base, max);
    }
}
