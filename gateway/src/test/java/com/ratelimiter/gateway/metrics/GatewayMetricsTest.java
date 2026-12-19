package com.ratelimiter.gateway.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.core.RateLimiter;
import com.ratelimiter.core.metrics.MetricNames;
import com.ratelimiter.core.metrics.MetricsDeltaBuffer;
import com.ratelimiter.gateway.auth.ApiKeys;
import com.ratelimiter.gateway.error.GatewayProblems;
import com.ratelimiter.gateway.filter.GatewayRequestFilter;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class GatewayMetricsTest {

    private static final String LIVE_KEY = "rlk_live";

    @Test
    void allowedDeniedAndFailOpenUpdateTheBufferAndMicrometer() {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GatewayMetrics metrics = new GatewayMetrics(buffer, registry);

        metrics.record(Outcome.ALLOWED, 7);
        metrics.record(Outcome.DENIED, 7);
        metrics.record(Outcome.DENIED, 8);
        metrics.record(Outcome.UNAVAILABLE, 7);

        var pending = buffer.capture();
        assertEquals(1L, pending.get(new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.ALLOWED, "7")));
        assertEquals(1L, pending.get(new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.DENIED, "7")));
        assertEquals(1L, pending.get(new MetricsDeltaBuffer.DeltaKey(MetricsDeltaBuffer.Kind.DENIED, "8")));
        assertEquals(1L, pending.get(new MetricsDeltaBuffer.DeltaKey(
                MetricsDeltaBuffer.Kind.FAIL_OPEN, MetricNames.FAIL_OPEN_FIELD)));
        assertEquals(1.0, count(registry, GatewayMetrics.REQUESTS, GatewayMetrics.ALLOWED));
        assertEquals(2.0, count(registry, GatewayMetrics.REQUESTS, GatewayMetrics.DENIED));
        assertEquals(1.0, count(registry, GatewayMetrics.REQUESTS, GatewayMetrics.FAIL_OPEN));
        assertEquals(1.0, policyCount(registry, GatewayMetrics.ALLOWED, "7"));
        assertEquals(1.0, policyCount(registry, GatewayMetrics.DENIED, "8"));
        assertTrue(registry.find(GatewayMetrics.POLICY_REQUESTS)
                .tag(GatewayMetrics.RESULT, GatewayMetrics.FAIL_OPEN)
                .counters()
                .isEmpty());
        assertNull(registry.find(GatewayMetrics.REQUESTS).tag("clientId", "42").counter());
    }

    @Test
    void aThrowingBufferDoesNotEscape() {
        GatewayMetrics metrics = new GatewayMetrics(new MetricsDeltaBuffer() {
            @Override
            public void recordAllowed(long policyId) {
                throw new IllegalStateException("buffer down");
            }
        }, new SimpleMeterRegistry());

        metrics.record(Outcome.ALLOWED, 7);
    }

    @Test
    void authenticationMissesAndContractViolationsAreNotCounted() throws Exception {
        MetricsDeltaBuffer buffer = new MetricsDeltaBuffer();
        GatewayMetrics metrics = new GatewayMetrics(buffer, new SimpleMeterRegistry());
        FixedLimiter limiter = new FixedLimiter();
        GatewayRequestFilter filter = filter(metrics, limiter);
        limiter.result = new ConsumeResult(Outcome.ALLOWED, 5, 4, 0, 1000);

        GatewayRequestFilter unloaded = new GatewayRequestFilter(
                new SnapshotHolder(), limiter, new GatewayProblems(), metrics);
        ServerResponse unloadedSnapshot = unloaded.filter(request("/api/orders", LIVE_KEY), request -> ServerResponse.ok().build());
        ServerResponse missingKey = filter.filter(request(null), request -> ServerResponse.ok().build());
        ServerResponse noPolicy = filter.filter(request("/nope", LIVE_KEY), request -> ServerResponse.ok().build());
        limiter.fail = new IllegalStateException("bad state");
        ServerResponse contract = filter.filter(request("/api/orders", LIVE_KEY), request -> ServerResponse.ok().build());

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unloadedSnapshot.statusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, missingKey.statusCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, noPolicy.statusCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, contract.statusCode());
        assertEquals(1, limiter.calls);
        assertTrue(buffer.capture().isEmpty());
    }

    @Test
    void aThrowingRecorderDoesNotChangeAllowDenyOrForwarding() throws Exception {
        FixedLimiter limiter = new FixedLimiter();
        GatewayRequestFilter filter = filter(new ThrowingMetrics(), limiter);
        AtomicInteger forwarded = new AtomicInteger();

        limiter.result = new ConsumeResult(Outcome.DENIED, 5, 0, 1000, 1000);
        ServerResponse denied = filter.filter(request("/api/orders", LIVE_KEY), request -> {
            forwarded.incrementAndGet();
            return ServerResponse.ok().build();
        });
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, denied.statusCode());
        assertEquals("5", denied.headers().getFirst(GatewayHeaders.LIMIT));
        assertEquals(0, forwarded.get());

        limiter.result = new ConsumeResult(Outcome.ALLOWED, 5, 4, 0, 1000);
        ServerResponse allowed = filter.filter(request("/api/orders", LIVE_KEY), request -> {
            forwarded.incrementAndGet();
            return new WritableOk();
        });
        assertEquals(HttpStatus.OK, allowed.statusCode());
        assertEquals("5", allowed.headers().getFirst(GatewayHeaders.LIMIT));
        assertEquals("4", allowed.headers().getFirst(GatewayHeaders.REMAINING));
        assertEquals(1, forwarded.get());

        limiter.result = ConsumeResult.unavailable();
        ServerResponse failOpen = filter.filter(request("/api/orders", LIVE_KEY), request -> {
            forwarded.incrementAndGet();
            return new WritableOk();
        });
        assertEquals(HttpStatus.OK, failOpen.statusCode());
        assertNull(failOpen.headers().getFirst(GatewayHeaders.LIMIT));
        assertEquals(2, forwarded.get());
        assertEquals(3, limiter.calls);
    }

    private static GatewayRequestFilter filter(GatewayMetrics metrics, FixedLimiter limiter) {
        SnapshotHolder holder = new SnapshotHolder();
        holder.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(7, "/api/**", "ANY", 5, 1, 60)))),
                List.of(new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"))));
        return new GatewayRequestFilter(holder, limiter, new GatewayProblems(), metrics);
    }

    private static ServerRequest request(String path, String apiKey) {
        MockHttpServletRequest servlet = new MockHttpServletRequest("GET", path);
        if (apiKey != null) {
            servlet.addHeader(GatewayHeaders.API_KEY, apiKey);
        }
        return ServerRequest.create(servlet, List.of(new MappingJackson2HttpMessageConverter()));
    }

    private static ServerRequest request(String apiKey) {
        return request("/api/orders", apiKey);
    }

    private static double count(MeterRegistry registry, String name, String result) {
        return registry.get(name).tag(GatewayMetrics.RESULT, result).counter().count();
    }

    private static double policyCount(MeterRegistry registry, String result, String policyId) {
        return registry.get(GatewayMetrics.POLICY_REQUESTS)
                .tag(GatewayMetrics.RESULT, result)
                .tag(GatewayMetrics.POLICY_ID, policyId)
                .counter()
                .count();
    }

    private static final class FixedLimiter implements RateLimiter {

        private ConsumeResult result = ConsumeResult.unavailable();
        private RuntimeException fail;
        private int calls;

        @Override
        public ConsumeResult tryConsume(
                long clientId,
                long policyId,
                int capacity,
                int refillTokens,
                int refillPeriodSeconds) {
            calls++;
            if (fail != null) {
                throw fail;
            }
            return result;
        }
    }

    private static final class WritableOk implements ServerResponse {

        private final HttpHeaders headers = new HttpHeaders();

        @Override
        public HttpStatusCode statusCode() {
            return HttpStatus.OK;
        }

        @Override
        public int rawStatusCode() {
            return 200;
        }

        @Override
        public HttpHeaders headers() {
            return headers;
        }

        @Override
        public MultiValueMap<String, jakarta.servlet.http.Cookie> cookies() {
            return new LinkedMultiValueMap<>();
        }

        @Override
        public ModelAndView writeTo(HttpServletRequest request, HttpServletResponse response, Context context) {
            return null;
        }
    }

    private static final class ThrowingMetrics extends GatewayMetrics {

        private ThrowingMetrics() {
            super(new MetricsDeltaBuffer(), new SimpleMeterRegistry());
        }

        @Override
        public void record(Outcome outcome, long policyId) {
            throw new IllegalStateException("metrics down");
        }
    }
}
