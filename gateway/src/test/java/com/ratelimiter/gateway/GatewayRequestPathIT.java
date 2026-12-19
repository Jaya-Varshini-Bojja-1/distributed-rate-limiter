package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GatewayRequestPathIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LIVE_KEY = "rlk_live";
    private static final String SUSPENDED_KEY = "rlk_suspended";
    private static final String REQUEST_UUID = "7f3c2a9e-1b2c-4d5e-8f90-123456789abc";

    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7"))
            .withExposedPorts(6379);

    static final MockWebServer BACKEND = new MockWebServer();

    static {
        REDIS.start();
        try {
            BACKEND.start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("gateway.redis.host", REDIS::getHost);
        registry.add("gateway.redis.port", () -> REDIS.getMappedPort(6379));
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
    static void stop() {
        REDIS.stop();
        try {
            BACKEND.shutdown();
        } catch (IOException exception) {
            // The connect-failure test already stopped the server.
        }
    }

    @Test
    @Order(1)
    void authenticationAndUnmatchedRoutesDoNotCallRedis() throws Exception {
        snapshots.clear();
        ResponseEntity<String> unavailable = exchange("/api/orders", HttpMethod.GET, null, LIVE_KEY, null, null);
        assertProblem(unavailable, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
        assertEquals("1", unavailable.getHeaders().getFirst(GatewayHeaders.RETRY_AFTER));
        assertEquals(0, limiter.connectAttempts());
        assertEquals(0, limiter.consumeAttempts());

        snapshots.replace(snapshot());

        ResponseEntity<String> missingRoute = exchange("/not-api", HttpMethod.GET, null, LIVE_KEY, null, REQUEST_UUID);
        assertProblem(missingRoute, HttpStatus.NOT_FOUND, "NOT_FOUND");
        assertEquals("/not-api", json(missingRoute).get("instance").asText());
        assertEquals(REQUEST_UUID, missingRoute.getHeaders().getFirst(GatewayHeaders.REQUEST_ID));
        assertEquals(REQUEST_UUID, json(missingRoute).get("requestId").asText());
        assertEquals(0, limiter.connectAttempts());
        assertEquals(0, BACKEND.getRequestCount());

        ResponseEntity<String> missingKey = exchange("/api/orders", HttpMethod.GET, null, null, null, null);
        ResponseEntity<String> unknownKey = exchange("/api/orders", HttpMethod.GET, null, "rlk_unknown", null, null);
        assertProblem(missingKey, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertProblem(unknownKey, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertEquals(GatewayHeaders.API_KEY_SCHEME, missingKey.getHeaders().getFirst(GatewayHeaders.AUTHENTICATE));
        assertEquals(GatewayHeaders.API_KEY_SCHEME, unknownKey.getHeaders().getFirst(GatewayHeaders.AUTHENTICATE));
        assertEquals(json(missingKey).get("detail").asText(), json(unknownKey).get("detail").asText());
        assertEquals(json(missingKey).get("title").asText(), json(unknownKey).get("title").asText());
        assertFalse(json(missingKey).get("detail").asText().toLowerCase().contains("revoked"));
        assertNull(missingKey.getHeaders().getFirst(GatewayHeaders.LIMIT));

        ResponseEntity<String> suspended = exchange("/api/orders", HttpMethod.GET, null, SUSPENDED_KEY, null, null);
        assertProblem(suspended, HttpStatus.FORBIDDEN, "CLIENT_SUSPENDED");
        assertNull(suspended.getHeaders().getFirst(GatewayHeaders.AUTHENTICATE));
        assertEquals(0, limiter.connectAttempts());
        assertEquals(0, limiter.consumeAttempts());
        assertEquals(0, BACKEND.getRequestCount());
    }

    @Test
    @Order(2)
    void allowedRequestIsForwardedAndTheNextRequestIsDenied() throws Exception {
        snapshots.replace(snapshot());
        BACKEND.enqueue(new MockResponse()
                .setResponseCode(201)
                .setHeader("Location", "/api/orders/1")
                .setHeader("Content-Type", "application/json")
                .setBody("{\"id\":1}"));
        int connectsBefore = limiter.connectAttempts();
        int consumesBefore = limiter.consumeAttempts();

        ResponseEntity<String> allowed = exchange(
                "/api/orders?x=1",
                HttpMethod.POST,
                "{\"sku\":\"WIDGET\",\"quantity\":2}",
                LIVE_KEY,
                "999",
                REQUEST_UUID);

        assertEquals(HttpStatus.CREATED, allowed.getStatusCode());
        assertEquals("/api/orders/1", allowed.getHeaders().getFirst("Location"));
        assertEquals("{\"id\":1}", allowed.getBody());
        assertEquals("1", allowed.getHeaders().getFirst(GatewayHeaders.LIMIT));
        assertEquals("0", allowed.getHeaders().getFirst(GatewayHeaders.REMAINING));
        assertTrue(Long.parseLong(allowed.getHeaders().getFirst(GatewayHeaders.RESET)) > 0);
        assertNull(allowed.getHeaders().getFirst(GatewayHeaders.RETRY_AFTER));
        assertEquals(REQUEST_UUID, allowed.getHeaders().getFirst(GatewayHeaders.REQUEST_ID));
        assertEquals(connectsBefore + 1, limiter.connectAttempts());
        assertEquals(consumesBefore + 1, limiter.consumeAttempts());

        RecordedRequest forwarded = BACKEND.takeRequest();
        assertEquals("/api/orders?x=1", forwarded.getPath());
        assertEquals("POST", forwarded.getMethod());
        assertEquals("{\"sku\":\"WIDGET\",\"quantity\":2}", forwarded.getBody().readUtf8());
        assertNull(forwarded.getHeader(GatewayHeaders.API_KEY));
        assertEquals("42", forwarded.getHeader(GatewayHeaders.CLIENT_ID));
        assertEquals(REQUEST_UUID, forwarded.getHeader(GatewayHeaders.REQUEST_ID));

        int backendCalls = BACKEND.getRequestCount();
        ResponseEntity<String> denied = exchange("/api/orders", HttpMethod.POST, "{}", LIVE_KEY, "999", null);
        assertProblem(denied, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED");
        assertTrue(json(denied).get("detail").asText().startsWith("Rate limit exceeded. Retry after "));
        assertTrue(Long.parseLong(denied.getHeaders().getFirst(GatewayHeaders.RETRY_AFTER)) >= 1);
        assertEquals("1", denied.getHeaders().getFirst(GatewayHeaders.LIMIT));
        assertEquals("0", denied.getHeaders().getFirst(GatewayHeaders.REMAINING));
        assertEquals(backendCalls, BACKEND.getRequestCount());
        assertEquals(consumesBefore + 2, limiter.consumeAttempts());
    }

    @Test
    @Order(3)
    void malformedRequestIdIsReplacedBeforeForwarding() throws Exception {
        snapshots.replace(snapshot());
        BACKEND.enqueue(new MockResponse().setResponseCode(200).setBody("ok"));

        ResponseEntity<String> response = exchange(
                "/api/items",
                HttpMethod.GET,
                null,
                LIVE_KEY,
                null,
                "not-a-uuid");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        RecordedRequest forwarded = BACKEND.takeRequest();
        String forwardedId = forwarded.getHeader(GatewayHeaders.REQUEST_ID);
        assertNotNull(forwardedId);
        assertTrue(forwardedId.matches(
                "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"));
        assertFalse(forwardedId.contains("not-a-uuid"));
        assertEquals(forwardedId, response.getHeaders().getFirst(GatewayHeaders.REQUEST_ID));
        assertNull(forwarded.getHeader(GatewayHeaders.API_KEY));
    }

    @Test
    @Order(4)
    void noMatchingPolicyReturnsInternalErrorWithoutRedis() throws Exception {
        snapshots.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(3, "/internal/**", "ANY", 5, 1, 60)))),
                List.of(new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"))));
        int connectsBefore = limiter.connectAttempts();
        int consumesBefore = limiter.consumeAttempts();
        int backendCalls = BACKEND.getRequestCount();

        ResponseEntity<String> response = exchange("/api/orders", HttpMethod.GET, null, LIVE_KEY, null, null);

        assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        assertEquals(connectsBefore, limiter.connectAttempts());
        assertEquals(consumesBefore, limiter.consumeAttempts());
        assertEquals(backendCalls, BACKEND.getRequestCount());
    }

    @Test
    @Order(5)
    void backendConnectFailureDoesNotConsumeAnotherToken() throws Exception {
        snapshots.replace(snapshot());
        int consumesBefore = limiter.consumeAttempts();
        BACKEND.shutdown();

        ResponseEntity<String> response = exchange("/api/health", HttpMethod.GET, null, LIVE_KEY, null, null);

        assertProblem(response, HttpStatus.BAD_GATEWAY, "BAD_GATEWAY");
        assertEquals(consumesBefore + 1, limiter.consumeAttempts());
        assertEquals("1", response.getHeaders().getFirst(GatewayHeaders.LIMIT));
    }

    private ResponseEntity<String> exchange(
            String path,
            HttpMethod method,
            String body,
            String apiKey,
            String clientId,
            String requestId) {
        HttpHeaders headers = new HttpHeaders();
        if (apiKey != null) {
            headers.set(GatewayHeaders.API_KEY, apiKey);
        }
        if (clientId != null) {
            headers.set(GatewayHeaders.CLIENT_ID, clientId);
        }
        if (requestId != null) {
            headers.set(GatewayHeaders.REQUEST_ID, requestId);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private static void assertProblem(ResponseEntity<String> response, HttpStatus status, String code) throws Exception {
        assertEquals(status, response.getStatusCode());
        assertTrue(response.getHeaders().getContentType().toString().contains("application/problem+json"));
        JsonNode body = json(response);
        assertEquals("about:blank", body.get("type").asText());
        assertEquals(status.getReasonPhrase(), body.get("title").asText());
        assertEquals(status.value(), body.get("status").asInt());
        assertEquals(code, body.get("code").asText());
        assertTrue(body.get("requestId").asText().matches(
                "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"));
    }

    private static JsonNode json(ResponseEntity<String> response) throws Exception {
        return JSON.readTree(response.getBody());
    }

    private static ConfigurationSnapshot snapshot() {
        return new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(7, "/api/orders/**", "ANY", 1, 1, 86_400),
                        new PolicySnapshot(8, "/api/items/**", "ANY", 1, 1, 86_400),
                        new PolicySnapshot(9, "/api/health/**", "ANY", 1, 1, 86_400),
                        new PolicySnapshot(1, "/**", "ANY", 20, 1, 86_400)))),
                List.of(
                        new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"),
                        new ApiKeySnapshot(ApiKeys.sha256Hex(SUSPENDED_KEY), 43, 1, "SUSPENDED")));
    }
}
