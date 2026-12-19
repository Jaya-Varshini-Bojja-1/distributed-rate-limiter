package com.ratelimiter.gateway.metrics;

import com.ratelimiter.core.Outcome;
import com.ratelimiter.core.metrics.MetricsDeltaBuffer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * In-memory counters for one limiter outcome. Redis is not called here.
 * A failure is logged and swallowed so the request decision stays unchanged.
 */
public class GatewayMetrics {

    static final String REQUESTS = "rate.limiter.requests";
    static final String POLICY_REQUESTS = "rate.limiter.policy.requests";
    static final String RESULT = "result";
    static final String POLICY_ID = "policyId";
    static final String ALLOWED = "allowed";
    static final String DENIED = "denied";
    static final String FAIL_OPEN = "fail_open";

    private static final Logger log = LoggerFactory.getLogger(GatewayMetrics.class);

    private final MetricsDeltaBuffer buffer;
    private final MeterRegistry registry;

    public GatewayMetrics(MetricsDeltaBuffer buffer, MeterRegistry registry) {
        if (buffer == null) {
            throw new IllegalArgumentException("buffer is required");
        }
        if (registry == null) {
            throw new IllegalArgumentException("registry is required");
        }
        this.buffer = buffer;
        this.registry = registry;
    }

    public MetricsDeltaBuffer buffer() {
        return buffer;
    }

    public void record(Outcome outcome, long policyId) {
        try {
            if (outcome == Outcome.ALLOWED) {
                buffer.recordAllowed(policyId);
                registry.counter(REQUESTS, RESULT, ALLOWED).increment();
                registry.counter(POLICY_REQUESTS, RESULT, ALLOWED, POLICY_ID, Long.toString(policyId)).increment();
                return;
            }
            if (outcome == Outcome.DENIED) {
                buffer.recordDenied(policyId);
                registry.counter(REQUESTS, RESULT, DENIED).increment();
                registry.counter(POLICY_REQUESTS, RESULT, DENIED, POLICY_ID, Long.toString(policyId)).increment();
                return;
            }
            if (outcome == Outcome.UNAVAILABLE) {
                buffer.recordFailOpen();
                registry.counter(REQUESTS, RESULT, FAIL_OPEN).increment();
            }
        } catch (RuntimeException exception) {
            log.warn("Metrics recording failed: {}", exception.toString());
        }
    }
}
