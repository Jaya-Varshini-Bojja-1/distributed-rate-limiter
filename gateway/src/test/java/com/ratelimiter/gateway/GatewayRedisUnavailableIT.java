package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.gateway.auth.ApiKeys;
import com.ratelimiter.gateway.config.SharedRateLimiter;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRedisUnavailableIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LIVE_KEY = "rlk_live";
    private static final int CLOSED_PORT = closedPort();
    private static final MockWebServer BACKEND = startBackend();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("gateway.redis.host", () -> "127.0.0.1");
        registry.add("gateway.redis.port", () -> CLOSED_PORT);
        registry.add("gateway.redis.password", () -> "");
        registry.add("gateway.demo-base-url", () -> BACKEND.url("/").toString());
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private SnapshotHolder snapshots;

    @Autowired
    private SharedRateLimiter limiter;

    @AfterAll
    static void stopBackend() throws IOException {
        BACKEND.shutdown();
    }

    @Test
    void invalidKeyIsRejectedAndAValidKeyFailsOpen() throws Exception {
        snapshots.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(7, "/api/**", "ANY", 5, 1, 60)))),
                List.of(new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"))));

        ResponseEntity<String> rejected = exchange("/api/orders", "rlk_unknown");
        assertEquals(HttpStatus.UNAUTHORIZED, rejected.getStatusCode());
        assertEquals("UNAUTHORIZED", JSON.readTree(rejected.getBody()).get("code").asText());
        assertEquals(GatewayHeaders.API_KEY_SCHEME, rejected.getHeaders().getFirst(GatewayHeaders.AUTHENTICATE));
        assertEquals(0, limiter.connectAttempts());
        assertEquals(0, limiter.consumeAttempts());
        assertEquals(0, BACKEND.getRequestCount());

        BACKEND.enqueue(new MockResponse().setResponseCode(200).setBody("open"));
        long started = System.nanoTime();
        ResponseEntity<String> allowed = exchange("/api/orders", LIVE_KEY);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertEquals(HttpStatus.OK, allowed.getStatusCode());
        assertEquals("open", allowed.getBody());
        assertNull(allowed.getHeaders().getFirst(GatewayHeaders.LIMIT));
        assertNull(allowed.getHeaders().getFirst(GatewayHeaders.REMAINING));
        assertNull(allowed.getHeaders().getFirst(GatewayHeaders.RESET));
        assertTrue(elapsedMs < 3_000, "elapsedMs=" + elapsedMs);
        assertEquals(1, limiter.connectAttempts());
        assertEquals(1, limiter.consumeAttempts());
        RecordedRequest forwarded = BACKEND.takeRequest();
        assertEquals("42", forwarded.getHeader(GatewayHeaders.CLIENT_ID));
        assertNull(forwarded.getHeader(GatewayHeaders.API_KEY));
    }

    private ResponseEntity<String> exchange(String path, String apiKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(GatewayHeaders.API_KEY, apiKey);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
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
}
