package com.ratelimiter.gateway.http;

import java.util.Optional;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.gateway.web.GatewayHeaders;

import org.springframework.http.HttpHeaders;

public final class RateLimitHeaders {

    private RateLimitHeaders() {
    }

    public record Values(int limit, int remaining, long resetSeconds, Long retryAfterSeconds) {
    }

    public static Optional<Values> from(ConsumeResult result) {
        if (result == null || result.outcome() == Outcome.UNAVAILABLE) {
            return Optional.empty();
        }
        Long retryAfter = result.outcome() == Outcome.DENIED ? retryAfterSeconds(result.retryAfterMs()) : null;
        return Optional.of(new Values(result.limit(), result.remaining(), resetSeconds(result.resetMs()), retryAfter));
    }

    public static void apply(HttpHeaders headers, ConsumeResult result) {
        from(result).ifPresent(values -> {
            headers.set(GatewayHeaders.LIMIT, Integer.toString(values.limit()));
            headers.set(GatewayHeaders.REMAINING, Integer.toString(values.remaining()));
            headers.set(GatewayHeaders.RESET, Long.toString(values.resetSeconds()));
            if (values.retryAfterSeconds() != null) {
                headers.set(GatewayHeaders.RETRY_AFTER, Long.toString(values.retryAfterSeconds()));
            }
        });
    }

    public static long resetSeconds(long resetMs) {
        return ceilSeconds(resetMs);
    }

    public static long retryAfterSeconds(long retryAfterMs) {
        return Math.max(1, ceilSeconds(retryAfterMs));
    }

    private static long ceilSeconds(long milliseconds) {
        if (milliseconds <= 0) {
            return 0;
        }
        return (milliseconds + 999) / 1000;
    }
}
