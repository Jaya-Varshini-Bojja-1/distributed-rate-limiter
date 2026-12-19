package com.ratelimiter.gateway.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.gateway.web.GatewayHeaders;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class RateLimitHeadersTest {

    @Test
    void resetRoundsUpAndZeroStaysZero() {
        assertEquals(0, RateLimitHeaders.resetSeconds(0));
        assertEquals(1, RateLimitHeaders.resetSeconds(1));
        assertEquals(1, RateLimitHeaders.resetSeconds(1000));
        assertEquals(2, RateLimitHeaders.resetSeconds(1001));
    }

    @Test
    void retryAfterRoundsUpWithAMinimumOfOneSecond() {
        assertEquals(1, RateLimitHeaders.retryAfterSeconds(0));
        assertEquals(1, RateLimitHeaders.retryAfterSeconds(1));
        assertEquals(1, RateLimitHeaders.retryAfterSeconds(1000));
        assertEquals(2, RateLimitHeaders.retryAfterSeconds(1001));
    }

    @Test
    void unavailableProducesNoRateLimitHeaders() {
        HttpHeaders headers = new HttpHeaders();
        RateLimitHeaders.apply(headers, ConsumeResult.unavailable());

        assertTrue(RateLimitHeaders.from(ConsumeResult.unavailable()).isEmpty());
        assertNull(headers.getFirst(GatewayHeaders.LIMIT));
        assertNull(headers.getFirst(GatewayHeaders.REMAINING));
        assertNull(headers.getFirst(GatewayHeaders.RESET));
        assertNull(headers.getFirst(GatewayHeaders.RETRY_AFTER));
    }

    @Test
    void deniedIncludesRetryAfterAndAllowedDoesNot() {
        ConsumeResult denied = new ConsumeResult(Outcome.DENIED, 20, 0, 1500, 12000);
        RateLimitHeaders.Values deniedValues = RateLimitHeaders.from(denied).orElseThrow();
        assertEquals(20, deniedValues.limit());
        assertEquals(0, deniedValues.remaining());
        assertEquals(12, deniedValues.resetSeconds());
        assertEquals(2, deniedValues.retryAfterSeconds());

        ConsumeResult allowed = new ConsumeResult(Outcome.ALLOWED, 20, 19, 0, 1000);
        RateLimitHeaders.Values allowedValues = RateLimitHeaders.from(allowed).orElseThrow();
        assertEquals(19, allowedValues.remaining());
        assertEquals(1, allowedValues.resetSeconds());
        assertNull(allowedValues.retryAfterSeconds());
    }
}
