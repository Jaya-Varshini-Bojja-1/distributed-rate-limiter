package com.ratelimiter.gateway.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.gateway.config.GatewayProperties;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class SnapshotRefreshTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ETAG = "\"abc\"";
    private static final String TOKEN = "test-internal-token";
    private static final Duration STALE_AFTER = Duration.ofMinutes(5);

    private MockWebServer server;
    private SnapshotHolder holder;
    private MutableClock clock;
    private SnapshotClient client;
    private SnapshotRefresher refresher;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        holder = new SnapshotHolder();
        clock = new MutableClock(Instant.parse("2026-12-19T00:00:00Z"));
        client = new SnapshotClient(server.url("/").toString(), Duration.ofSeconds(1), Duration.ofMillis(200), TOKEN);
        refresher = new SnapshotRefresher(client, holder, JSON, clock, STALE_AFTER);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(SnapshotRefresher.class)).addAppender(logs);
    }

    @AfterEach
    void stop() throws IOException {
        ((Logger) LoggerFactory.getLogger(SnapshotRefresher.class)).detachAppender(logs);
        client.close();
        server.shutdown();
    }

    @Test
    void aValidResponsePublishesAndTheNextPollIsConditional() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        server.enqueue(new MockResponse().setResponseCode(304).setHeader("ETag", "\"other\""));

        assertTrue(refresher.refreshOnce());
        SnapshotView published = holder.read();
        assertEquals(20, published.match(1, "GET", "/api/orders").orElseThrow().capacity());
        assertEquals(ETAG, holder.etag());
        assertEquals(clock.instant(), holder.lastSuccessfulRefreshAt());
        RecordedRequest first = takeSnapshotRequest();
        assertNull(first.getHeader("If-None-Match"));

        clock.advance(Duration.ofSeconds(10));
        assertTrue(refresher.refreshOnce());

        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(clock.instant(), holder.lastSuccessfulRefreshAt());
        RecordedRequest conditional = takeSnapshotRequest();
        assertEquals(ETAG, conditional.getHeader("If-None-Match"));
        assertEquals(0, staleWarnings());
    }

    @Test
    void aSuccessWithoutAnEtagClearsThePreviousEtag() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        server.enqueue(json(200, null, snapshot(21)));
        server.enqueue(json(200, ETAG, snapshot(22)));

        assertTrue(refresher.refreshOnce());
        assertNull(takeSnapshotRequest().getHeader("If-None-Match"));
        clock.advance(Duration.ofSeconds(1));
        assertTrue(refresher.refreshOnce());

        assertNull(holder.etag());
        assertEquals(21, holder.read().match(1, "GET", "/api/orders").orElseThrow().capacity());
        assertEquals(clock.instant(), holder.lastSuccessfulRefreshAt());
        assertEquals(ETAG, takeSnapshotRequest().getHeader("If-None-Match"));

        assertTrue(refresher.refreshOnce());
        assertNull(takeSnapshotRequest().getHeader("If-None-Match"));
    }

    @Test
    void aRejectedBodyKeepsThePreviousEtagAndTimestamp() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        server.enqueue(json(200, "\"new\"", snapshotWithoutDefault()));
        refresher.refreshOnce();
        SnapshotView published = holder.read();
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();

        clock.advance(Duration.ofSeconds(1));
        assertTrue(!refresher.refreshOnce());

        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());
    }

    @Test
    void transportFailuresLeaveThePreviousSnapshotUntouched() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        refresher.refreshOnce();
        SnapshotView published = holder.read();
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();

        server.enqueue(new MockResponse().setResponseCode(503).setHeader("ETag", "\"new\""));
        clock.advance(Duration.ofSeconds(1));
        assertTrue(!refresher.refreshOnce());
        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());

        server.enqueue(new MockResponse().setHeadersDelay(2, TimeUnit.SECONDS).setResponseCode(200).setBody("{}"));
        assertTrue(!refresher.refreshOnce());
        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());

        server.enqueue(new MockResponse().setResponseCode(200).setHeader("ETag", "\"new\"").setBody("{"));
        assertTrue(!refresher.refreshOnce());
        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());
    }

    @Test
    void replaceAndClearDoNotChangeTheEtagOrTimestamp() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        refresher.refreshOnce();
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();

        holder.replace(snapshot(30));
        holder.clear();

        assertNull(holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());
    }

    @Test
    void theStaleWarningIsEmittedOnceAndResetsAfterASuccessfulRefresh() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        refresher.refreshOnce();

        clock.advance(STALE_AFTER);
        server.enqueue(new MockResponse().setResponseCode(503));
        refresher.refreshOnce();
        server.enqueue(new MockResponse().setResponseCode(503));
        refresher.refreshOnce();
        assertEquals(1, staleWarnings());

        server.enqueue(new MockResponse().setResponseCode(304));
        clock.advance(Duration.ofSeconds(1));
        assertTrue(refresher.refreshOnce());
        assertEquals(1, staleWarnings());

        clock.advance(STALE_AFTER);
        server.enqueue(new MockResponse().setResponseCode(503));
        refresher.refreshOnce();
        assertEquals(2, staleWarnings());

        server.enqueue(json(200, ETAG, snapshot(21)));
        clock.advance(Duration.ofSeconds(1));
        assertTrue(refresher.refreshOnce());
        assertEquals(2, staleWarnings());

        clock.advance(STALE_AFTER);
        server.enqueue(new MockResponse().setResponseCode(503));
        refresher.refreshOnce();
        assertEquals(3, staleWarnings());
    }

    @Test
    void anUnauthorizedSnapshotLeavesTheHolderUntouchedAndIsNotLogged() throws Exception {
        server.enqueue(json(200, ETAG, snapshot(20)));
        assertTrue(refresher.refreshOnce());
        takeSnapshotRequest();
        SnapshotView published = holder.read();
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();

        server.enqueue(new MockResponse().setResponseCode(401));
        clock.advance(Duration.ofSeconds(1));
        assertFalse(refresher.refreshOnce());
        takeSnapshotRequest();

        assertSame(published, holder.read());
        assertEquals(ETAG, holder.etag());
        assertEquals(refreshedAt, holder.lastSuccessfulRefreshAt());
        assertTrue(logs.list.stream().noneMatch(event -> event.getFormattedMessage().contains(TOKEN)));
    }

    @Test
    void pollingWithoutAnInternalTokenFailsStartup() {
        GatewayProperties enabled = new GatewayProperties(null, null, null, "http://localhost:8081", null, null, null);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> new SnapshotRefreshScheduler(
                enabled, new SnapshotHolder(), JSON, Clock.systemUTC()));
        assertEquals("INTERNAL_TOKEN is required", failure.getMessage());

        GatewayProperties disabled = new GatewayProperties(
                null,
                null,
                null,
                "http://localhost:8081",
                new GatewayProperties.Snapshot(false, null, null, null, null, null, null, null),
                null,
                null);
        SnapshotRefreshScheduler scheduler = new SnapshotRefreshScheduler(
                disabled, new SnapshotHolder(), JSON, Clock.systemUTC());
        scheduler.destroy();
    }

    private RecordedRequest takeSnapshotRequest() throws InterruptedException {
        RecordedRequest request = server.takeRequest();
        assertEquals(TOKEN, request.getHeader(SnapshotClient.INTERNAL_TOKEN_HEADER));
        assertFalse(logs.list.stream().anyMatch(event -> event.getFormattedMessage().contains(TOKEN)));
        return request;
    }

    private long staleWarnings() {
        return logs.list.stream().filter(event -> event.getFormattedMessage().startsWith("Snapshot is stale")).count();
    }

    private static MockResponse json(int status, String etag, ConfigurationSnapshot snapshot) throws IOException {
        MockResponse response = new MockResponse()
                .setResponseCode(status)
                .setHeader("Content-Type", "application/json")
                .setBody(JSON.writeValueAsString(snapshot));
        if (etag != null) {
            response.setHeader("ETag", etag);
        }
        return response;
    }

    private static ConfigurationSnapshot snapshot(int capacity) {
        return new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(1, "/**", "ANY", capacity, 100, 60)))),
                List.of(new ApiKeySnapshot("abc", 42, 1, "ACTIVE")));
    }

    private static ConfigurationSnapshot snapshotWithoutDefault() {
        return new ConfigurationSnapshot(
                List.of(new PlanSnapshot(1, "FREE", List.of(
                        new PolicySnapshot(1, "/api/**", "ANY", 20, 100, 60)))),
                List.of());
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
