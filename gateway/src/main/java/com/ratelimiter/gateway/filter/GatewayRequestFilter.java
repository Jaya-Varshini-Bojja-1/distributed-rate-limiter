package com.ratelimiter.gateway.filter;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.Outcome;
import com.ratelimiter.core.RateLimiter;
import com.ratelimiter.gateway.auth.ApiKeys;
import com.ratelimiter.gateway.error.BackendFailures;
import com.ratelimiter.gateway.error.GatewayProblems;
import com.ratelimiter.gateway.http.RateLimitHeaders;
import com.ratelimiter.gateway.metrics.GatewayMetrics;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.snapshot.SnapshotView;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.gateway.web.RequestIds;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

@Component
public class GatewayRequestFilter implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    private static final Logger log = LoggerFactory.getLogger(GatewayRequestFilter.class);
    private static final String ACTIVE = "ACTIVE";

    private final SnapshotHolder snapshots;
    private final RateLimiter rateLimiter;
    private final GatewayProblems problems;
    private final GatewayMetrics metrics;

    public GatewayRequestFilter(
            SnapshotHolder snapshots,
            RateLimiter rateLimiter,
            GatewayProblems problems,
            GatewayMetrics metrics) {
        this.snapshots = snapshots;
        this.rateLimiter = rateLimiter;
        this.problems = problems;
        this.metrics = metrics;
    }

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        SnapshotView view = snapshots.read();
        if (view == null) {
            return problems.unavailable(request);
        }
        String rawKey = request.headers().firstHeader(GatewayHeaders.API_KEY);
        if (rawKey == null || rawKey.isBlank()) {
            return problems.unauthorized(request);
        }
        ApiKeySnapshot client = view.key(ApiKeys.sha256Hex(rawKey)).orElse(null);
        if (client == null) {
            return problems.unauthorized(request);
        }
        if (!ACTIVE.equals(client.clientStatus())) {
            return problems.forbidden(request);
        }
        PolicySnapshot policy = view.match(client.planId(), request.method().name(), request.path()).orElse(null);
        if (policy == null) {
            log.error(
                    "No rate-limit policy matched requestId={} clientId={} planId={}",
                    RequestIds.current(),
                    client.clientId(),
                    client.planId());
            return problems.internal(request);
        }
        ConsumeResult result;
        try {
            result = rateLimiter.tryConsume(
                    client.clientId(),
                    policy.policyId(),
                    policy.capacity(),
                    policy.refillTokens(),
                    policy.refillPeriodSeconds());
        } catch (IllegalArgumentException | IllegalStateException exception) {
            log.error(
                    "Rate limit call failed requestId={} clientId={} policyId={}",
                    RequestIds.current(),
                    client.clientId(),
                    policy.policyId(),
                    exception);
            return problems.internal(request);
        }
        if (result.outcome() == Outcome.DENIED) {
            record(result.outcome(), policy.policyId());
            return problems.tooManyRequests(request, result);
        }
        if (result.outcome() == Outcome.UNAVAILABLE) {
            record(result.outcome(), policy.policyId());
            log.warn(
                    "Rate limit unavailable requestId={} clientId={} policyId={}",
                    RequestIds.current(),
                    client.clientId(),
                    policy.policyId());
        } else if (result.outcome() == Outcome.ALLOWED) {
            record(result.outcome(), policy.policyId());
        }
        String requestId = RequestIds.current();
        long clientId = client.clientId();
        ServerRequest outbound = ServerRequest.from(request)
                .headers(headers -> {
                    headers.remove(GatewayHeaders.API_KEY);
                    headers.remove(GatewayHeaders.CLIENT_ID);
                    headers.set(GatewayHeaders.CLIENT_ID, Long.toString(clientId));
                    headers.set(GatewayHeaders.REQUEST_ID, requestId);
                })
                .build();
        try {
            ServerResponse response = next.handle(outbound);
            if (result.outcome() == Outcome.ALLOWED) {
                RateLimitHeaders.apply(response.headers(), result);
            }
            return response;
        } catch (Exception exception) {
            if (BackendFailures.responseTimeout(exception)) {
                return problems.gatewayTimeout(request, result);
            }
            if (BackendFailures.unreachable(exception)) {
                return problems.badGateway(request, result);
            }
            if (exception instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(exception);
        }
    }

    private void record(Outcome outcome, long policyId) {
        try {
            metrics.record(outcome, policyId);
        } catch (RuntimeException exception) {
            log.warn("Metrics recording failed: {}", exception.toString());
        }
    }
}
