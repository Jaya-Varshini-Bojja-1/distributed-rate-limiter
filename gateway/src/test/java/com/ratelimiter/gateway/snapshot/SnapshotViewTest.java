package com.ratelimiter.gateway.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.junit.jupiter.api.Test;

class SnapshotViewTest {

    @Test
    void oneViewServesTheKeyLookupAndThePolicyMatch() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.replace(snapshot("abc", "/api/orders/**"));

        SnapshotView view = holder.read();
        assertEquals(42, view.key("abc").orElseThrow().clientId());
        assertEquals(7, view.match(1, "GET", "/api/orders/5").orElseThrow().policyId());
    }

    @Test
    void aBadPatternDoesNotReplaceThePreviousView() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.replace(snapshot("abc", "/api/**"));

        assertThrows(IllegalArgumentException.class, () -> holder.replace(snapshot("abc", "{")));

        assertEquals(42, holder.read().key("abc").orElseThrow().clientId());
        assertTrue(holder.read().match(1, "GET", "/api/orders").isPresent());
    }

    @Test
    void aDuplicateKeyHashIsRejected() {
        SnapshotHolder holder = new SnapshotHolder();
        holder.replace(snapshot("abc", "/**"));
        ConfigurationSnapshot duplicate = new ConfigurationSnapshot(
                List.of(plan("/**")),
                List.of(key("abc", 1), key("abc", 2)));

        assertThrows(IllegalArgumentException.class, () -> holder.replace(duplicate));
        assertEquals(42, holder.read().key("abc").orElseThrow().clientId());
    }

    private static ConfigurationSnapshot snapshot(String hash, String pattern) {
        return new ConfigurationSnapshot(List.of(plan(pattern)), List.of(key(hash, 42)));
    }

    private static PlanSnapshot plan(String pattern) {
        return new PlanSnapshot(1, "FREE", List.of(new PolicySnapshot(7, pattern, "ANY", 20, 100, 60)));
    }

    private static ApiKeySnapshot key(String hash, long clientId) {
        return new ApiKeySnapshot(hash, clientId, 1, "ACTIVE");
    }
}
