package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.core.RateLimiter;
import com.ratelimiter.gateway.auth.ApiKeys;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(GatewayLimiterFailureTest.LimiterConfiguration.class)
class GatewayLimiterFailureTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LIVE_KEY = "rlk_live";
    private static final MockWebServer BACKEND = startBackend();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("gateway.demo-base-url", () -> BACKEND.url("/").toString());
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private SnapshotHolder snapshots;

    @Autowired
    private ScriptedLimiter limiter;

    @AfterAll
    static void stopBackend() throws IOException {
        BACKEND.shutdown();
    }

    @Test
    void limiterContractViolationsReturnInternalErrorWithoutForwarding() throws Exception {
        snapshots.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(7, "/api/**", "ANY", 5, 1, 60)))),
                List.of(new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"))));
        BACKEND.enqueue(new MockResponse().setResponseCode(200).setBody("should-not-forward"));
        BACKEND.enqueue(new MockResponse().setResponseCode(200).setBody("should-not-forward"));

        limiter.failWith(new IllegalArgumentException("bad arguments"));
        ResponseEntity<String> invalid = exchange();
        limiter.failWith(new IllegalStateException("bad state"));
        ResponseEntity<String> illegal = exchange();

        assertProblem(invalid);
        assertProblem(illegal);
        assertEquals(2, limiter.calls());
        assertEquals(0, BACKEND.getRequestCount());
    }

    private ResponseEntity<String> exchange() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(GatewayHeaders.API_KEY, LIVE_KEY);
        return rest.exchange("/api/orders", HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static void assertProblem(ResponseEntity<String> response) throws Exception {
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertTrue(response.getHeaders().getContentType().toString().contains("application/problem+json"));
        JsonNode body = JSON.readTree(response.getBody());
        assertEquals("INTERNAL_ERROR", body.get("code").asText());
        assertEquals("Internal Server Error", body.get("title").asText());
    }

    private static MockWebServer startBackend() {
        MockWebServer server = new MockWebServer();
        try {
            server.start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
        return server;
    }

    @TestConfiguration
    static class LimiterConfiguration {

        @Bean
        @Primary
        ScriptedLimiter scriptedLimiter() {
            return new ScriptedLimiter();
        }
    }

    static final class ScriptedLimiter implements RateLimiter {

        private final AtomicInteger calls = new AtomicInteger();
        private volatile RuntimeException failure;

        void failWith(RuntimeException exception) {
            this.failure = exception;
        }

        int calls() {
            return calls.get();
        }

        @Override
        public ConsumeResult tryConsume(
                long clientId,
                long policyId,
                int capacity,
                int refillTokens,
                int refillPeriodSeconds) {
            calls.incrementAndGet();
            RuntimeException exception = failure;
            failure = null;
            if (exception != null) {
                throw exception;
            }
            return ConsumeResult.unavailable();
        }
    }
}
