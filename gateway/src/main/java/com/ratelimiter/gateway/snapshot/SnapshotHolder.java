package com.ratelimiter.gateway.snapshot;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import com.ratelimiter.snapshot.ConfigurationSnapshot;

/**
 * The request path reads the view once. A refresh publishes a new view only after it has been validated.
 * {@code replace} and {@code clear} do not change the ETag or {@code lastSuccessfulRefreshAt}.
 */
public final class SnapshotHolder {

    private final AtomicReference<SnapshotView> current = new AtomicReference<>();
    private final AtomicReference<String> etag = new AtomicReference<>();
    private final AtomicReference<Instant> lastSuccessfulRefreshAt = new AtomicReference<>();

    public SnapshotView read() {
        return current.get();
    }

    public String etag() {
        return etag.get();
    }

    public Instant lastSuccessfulRefreshAt() {
        return lastSuccessfulRefreshAt.get();
    }

    public void replace(ConfigurationSnapshot snapshot) {
        SnapshotView view = SnapshotView.compile(snapshot);
        current.set(view);
    }

    public void clear() {
        current.set(null);
    }

    public void recordChanged(Instant refreshedAt, String nextEtag) {
        etag.set(nextEtag);
        lastSuccessfulRefreshAt.set(refreshedAt);
    }

    public void recordUnchanged(Instant refreshedAt) {
        lastSuccessfulRefreshAt.set(refreshedAt);
    }
}
