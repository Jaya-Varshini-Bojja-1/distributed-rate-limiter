package com.ratelimiter.gateway.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
        "gateway.snapshot.enabled=true",
        "gateway.snapshot.jitter=0s",
        "gateway.snapshot.interval=500ms",
        "gateway.snapshot.connect-timeout=200ms",
        "gateway.snapshot.read-timeout=200ms",
        "gateway.internal-token=test-internal-token"
})
class SnapshotRefreshSchedulerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final MockWebServer CONFIG = start();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("gateway.config-base-url", () -> CONFIG.url("/").toString());
    }

    @Autowired
    private SnapshotHolder holder;

    @Autowired
    private SnapshotRefreshScheduler scheduler;

    @AfterAll
    static void stop() throws IOException {
        CONFIG.shutdown();
    }

    @Test
    void theSchedulerLoadsASnapshotWithoutBlockingStartupAndStopsOnClose() throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (holder.read() == null && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertNotNull(holder.read());
        assertEquals("\"abc\"", holder.etag());
        assertNotNull(holder.lastSuccessfulRefreshAt());
        assertTrue(CONFIG.getRequestCount() >= 1);
        RecordedRequest request = CONFIG.takeRequest();
        assertEquals("test-internal-token", request.getHeader(SnapshotClient.INTERNAL_TOKEN_HEADER));

        scheduler.destroy();
        int afterClose = CONFIG.getRequestCount();
        Thread.sleep(800);
        assertEquals(afterClose, CONFIG.getRequestCount());
    }

    private static MockWebServer start() {
        MockWebServer server = new MockWebServer();
        try {
            server.start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
        try {
            server.enqueue(new MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setHeader("ETag", "\"abc\"")
                    .setBody(JSON.writeValueAsString(new ConfigurationSnapshot(
                            List.of(new PlanSnapshot(1, "FREE", List.of(
                                    new PolicySnapshot(1, "/**", "ANY", 20, 100, 60)))),
                            List.of(new ApiKeySnapshot("abc", 42, 1, "ACTIVE"))))));
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
        return server;
    }
}
