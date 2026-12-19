package com.ratelimiter.gateway.snapshot;

import java.util.concurrent.atomic.AtomicReference;

import com.ratelimiter.snapshot.ConfigurationSnapshot;

/**
 * The request path reads this reference once. Milestone 6 replaces it after a refresh.
 * This milestone only stores a view that tests, and later the poller, install.
 */
public final class SnapshotHolder {

    private final AtomicReference<SnapshotView> current = new AtomicReference<>();

    public SnapshotView read() {
        return current.get();
    }

    public void replace(ConfigurationSnapshot snapshot) {
        SnapshotView view = SnapshotView.compile(snapshot);
        current.set(view);
    }

    public void clear() {
        current.set(null);
    }
}
