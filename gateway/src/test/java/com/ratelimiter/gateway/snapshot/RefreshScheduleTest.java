package com.ratelimiter.gateway.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Random;

import org.junit.jupiter.api.Test;

class RefreshScheduleTest {

    private final RefreshSchedule schedule = new RefreshSchedule(
            Duration.ofSeconds(10),
            Duration.ofSeconds(2),
            Duration.ofSeconds(1),
            Duration.ofSeconds(30));

    @Test
    void startupBackoffDoublesUntilTheCap() {
        Random midpoint = new MidpointRandom();
        assertEquals(Duration.ofSeconds(1), schedule.nextDelay(false, 1, midpoint));
        assertEquals(Duration.ofSeconds(2), schedule.nextDelay(false, 2, midpoint));
        assertEquals(Duration.ofSeconds(4), schedule.nextDelay(false, 3, midpoint));
        assertEquals(Duration.ofSeconds(8), schedule.nextDelay(false, 4, midpoint));
        assertEquals(Duration.ofSeconds(16), schedule.nextDelay(false, 5, midpoint));
        assertEquals(Duration.ofSeconds(30), schedule.nextDelay(false, 6, midpoint));
        assertEquals(Duration.ofSeconds(30), schedule.nextDelay(false, 7, midpoint));
    }

    @Test
    void startupJitterHasAFloor() {
        RefreshSchedule tiny = new RefreshSchedule(
                Duration.ofSeconds(10),
                Duration.ZERO,
                Duration.ofMillis(10),
                Duration.ofSeconds(30));

        assertEquals(Duration.ofMillis(100), tiny.nextDelay(false, 1, new ExtremeRandom(false)));
    }

    @Test
    void steadyDelayStaysInsideTheJitterWindow() {
        Duration low = schedule.nextDelay(true, 9, new ExtremeRandom(false));
        Duration high = schedule.nextDelay(true, 9, new ExtremeRandom(true));

        assertEquals(Duration.ofSeconds(8), low);
        assertEquals(Duration.ofSeconds(12), high);
        assertTrue(!low.isNegative() && !high.isNegative());
    }

    @Test
    void zeroJitterUsesTheInterval() {
        RefreshSchedule exact = new RefreshSchedule(
                Duration.ofMillis(500),
                Duration.ZERO,
                Duration.ofSeconds(1),
                Duration.ofSeconds(30));

        assertEquals(Duration.ofMillis(500), exact.nextDelay(true, 3, new ExtremeRandom(true)));
    }

    private static final class MidpointRandom extends Random {
        @Override
        public long nextLong(long origin, long bound) {
            return 0;
        }
    }

    private static final class ExtremeRandom extends Random {
        private final boolean high;

        private ExtremeRandom(boolean high) {
            this.high = high;
        }

        @Override
        public long nextLong(long origin, long bound) {
            return high ? bound - 1 : origin;
        }
    }
}
