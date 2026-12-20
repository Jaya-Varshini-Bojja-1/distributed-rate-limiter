package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.gateway.config.SharedRateLimiter;
import com.ratelimiter.gateway.snapshot.SnapshotHolder;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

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
class GatewayReadinessTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int CLOSED_PORT = closedPort();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("gateway.redis.host", () -> "127.0.0.1");
        registry.add("gateway.redis.port", () -> CLOSED_PORT);
        registry.add("gateway.redis.password", () -> "");
        registry.add("gateway.demo-base-url", () -> "http://127.0.0.1:9");
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private SnapshotHolder snapshots;

    @Autowired
    private SharedRateLimiter limiter;

    @Test
    void readinessFollowsTheSnapshotAndNotRedis() throws Exception {
        snapshots.clear();

        ResponseEntity<String> down = rest.getForEntity("/actuator/health/readiness", String.class);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, down.getStatusCode());
        assertEquals("DOWN", JSON.readTree(down.getBody()).get("status").asText());

        ResponseEntity<String> live = rest.getForEntity("/actuator/health/liveness", String.class);
        assertEquals(HttpStatus.OK, live.getStatusCode());
        assertEquals("UP", JSON.readTree(live.getBody()).get("status").asText());

        HttpHeaders headers = new HttpHeaders();
        headers.set(GatewayHeaders.API_KEY, "rlk_live");
        ResponseEntity<String> api = rest.exchange(
                "/api/orders",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, api.getStatusCode());
        assertEquals("1", api.getHeaders().getFirst(GatewayHeaders.RETRY_AFTER));
        JsonNode problem = JSON.readTree(api.getBody());
        assertEquals("SERVICE_UNAVAILABLE", problem.get("code").asText());
        assertTrue(problem.get("requestId").asText().matches(
                "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"));
        assertEquals(0, limiter.connectAttempts());

        snapshots.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(1, "/**", "ANY", 20, 100, 60)))),
                List.of(new ApiKeySnapshot("abc", 42, 1, "ACTIVE"))));

        ResponseEntity<String> up = rest.getForEntity("/actuator/health/readiness", String.class);
        assertEquals(HttpStatus.OK, up.getStatusCode());
        JsonNode upBody = JSON.readTree(up.getBody());
        assertEquals("UP", upBody.get("status").asText());
        assertEquals("gw-1", upBody.get("components").get("snapshot").get("details").get("instanceId").asText());
        ResponseEntity<String> stillLive = rest.getForEntity("/actuator/health/liveness", String.class);
        assertEquals(HttpStatus.OK, stillLive.getStatusCode());
        assertEquals("UP", JSON.readTree(stillLive.getBody()).get("status").asText());
        assertEquals(0, limiter.connectAttempts());
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
