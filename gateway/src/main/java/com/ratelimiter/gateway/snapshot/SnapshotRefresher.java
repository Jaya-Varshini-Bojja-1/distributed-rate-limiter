package com.ratelimiter.gateway.snapshot;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.snapshot.ConfigurationSnapshot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies one snapshot response. The caller owns the schedule and calls this from a single thread.
 */
public final class SnapshotRefresher {

    private static final Logger log = LoggerFactory.getLogger(SnapshotRefresher.class);

    private final SnapshotClient client;
    private final SnapshotHolder holder;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Duration staleAfter;
    private boolean staleWarningEmitted;

    public SnapshotRefresher(
            SnapshotClient client,
            SnapshotHolder holder,
            ObjectMapper mapper,
            Clock clock,
            Duration staleAfter) {
        this.client = client;
        this.holder = holder;
        this.mapper = mapper;
        this.clock = clock;
        this.staleAfter = staleAfter;
    }

    public boolean refreshOnce() {
        SnapshotClient.SnapshotFetch response;
        try {
            response = client.get(holder.etag());
        } catch (RuntimeException exception) {
            log.warn("Snapshot refresh failed error={}", exception.getClass().getSimpleName());
            noteStale();
            return false;
        }
        if (response.status() == 200) {
            return acceptChanged(response);
        }
        if (response.status() == 304) {
            return acceptUnchanged();
        }
        log.warn("Snapshot refresh failed status={}", response.status());
        noteStale();
        return false;
    }

    private boolean acceptChanged(SnapshotClient.SnapshotFetch response) {
        try {
            ConfigurationSnapshot snapshot = mapper.readValue(response.body(), ConfigurationSnapshot.class);
            SnapshotValidator.validate(snapshot);
            holder.replace(snapshot);
        } catch (IllegalArgumentException | IOException exception) {
            if (exception instanceof IOException) {
                log.error("Snapshot refresh rejected malformed JSON");
            } else {
                log.error("Snapshot refresh rejected an invalid snapshot");
            }
            noteStale();
            return false;
        }
        String etag = response.etag();
        holder.recordChanged(clock.instant(), etag == null || etag.isBlank() ? null : etag);
        staleWarningEmitted = false;
        return true;
    }

    private boolean acceptUnchanged() {
        String etag = holder.etag();
        if (etag == null || etag.isBlank()) {
            log.warn("Snapshot refresh failed status=304");
            noteStale();
            return false;
        }
        holder.recordUnchanged(clock.instant());
        staleWarningEmitted = false;
        return true;
    }

    private void noteStale() {
        Instant refreshedAt = holder.lastSuccessfulRefreshAt();
        if (refreshedAt == null || staleWarningEmitted) {
            return;
        }
        Duration age = Duration.between(refreshedAt, clock.instant());
        if (age.compareTo(staleAfter) >= 0) {
            log.warn("Snapshot is stale ageSeconds={}", age.toSeconds());
            staleWarningEmitted = true;
        }
    }
}
