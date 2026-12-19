package com.ratelimiter.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayBackendTimeoutIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LIVE_KEY = "rlk_live";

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
        registry.add("gateway.http.response-timeout", () -> "1s");
        registry.add("spring.http.client.read-timeout", () -> "1s");
    }

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @LocalServerPort
    private int port;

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
            // The timeout may leave the server mid-response.
        }
    }

    @Test
    void backendResponseTimeoutReturnsGatewayTimeoutWithoutAnotherConsume() throws Exception {
        snapshots.replace(new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(11, "/api/slow/**", "ANY", 1, 1, 86_400)))),
                List.of(new ApiKeySnapshot(ApiKeys.sha256Hex(LIVE_KEY), 42, 1, "ACTIVE"))));
        BACKEND.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(5, TimeUnit.SECONDS)
                .setBody("late"));
        BACKEND.enqueue(new MockResponse().setResponseCode(200).setBody("second"));
        int consumesBefore = limiter.consumeAttempts();

        long started = System.nanoTime();
        HttpResponse<String> timedOut = exchange("/api/slow");
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertEquals(HttpStatus.GATEWAY_TIMEOUT.value(), timedOut.statusCode());
        assertTrue(timedOut.headers().firstValue("Content-Type").orElse("").contains("application/problem+json"));
        JsonNode problem = JSON.readTree(timedOut.body());
        assertEquals("GATEWAY_TIMEOUT", problem.get("code").asText());
        assertEquals("Gateway Timeout", problem.get("title").asText());
        assertEquals("1", firstHeader(timedOut, GatewayHeaders.LIMIT));
        assertTrue(elapsedMs < 4_000, "elapsedMs=" + elapsedMs);
        assertEquals(consumesBefore + 1, limiter.consumeAttempts());
        assertEquals(1, BACKEND.getRequestCount());

        HttpResponse<String> denied = exchange("/api/slow");

        assertEquals(HttpStatus.TOO_MANY_REQUESTS.value(), denied.statusCode());
        assertEquals("RATE_LIMIT_EXCEEDED", JSON.readTree(denied.body()).get("code").asText());
        assertEquals(consumesBefore + 2, limiter.consumeAttempts());
        assertEquals(1, BACKEND.getRequestCount());
    }

    private HttpResponse<String> exchange(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header(GatewayHeaders.API_KEY, LIVE_KEY)
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String firstHeader(HttpResponse<String> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }
}
