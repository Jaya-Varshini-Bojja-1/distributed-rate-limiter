package com.ratelimiter.gateway.snapshot;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.junit.jupiter.api.Test;

class SnapshotValidatorTest {

    @Test
    void aSeededSnapshotIsAccepted() {
        assertDoesNotThrow(() -> SnapshotValidator.validate(snapshot(
                List.of(plan(1, "FREE", policy(1, "/**", "ANY", 20, 100, 60))),
                List.of(key(1, "ACTIVE")))));
    }

    @Test
    void emptyListsAreAccepted() {
        assertDoesNotThrow(() -> SnapshotValidator.validate(new ConfigurationSnapshot(List.of(), List.of())));
    }

    @Test
    void duplicatePolicyIdsPlanCodesAndUnknownStatusAreAccepted() {
        ConfigurationSnapshot snapshot = snapshot(
                List.of(
                        plan(1, "FREE", policy(7, "/**", "ANY", 20, 100, 60), policy(7, "/api/**", "GET", 5, 5, 60)),
                        plan(2, "FREE", policy(8, "/**", "ANY", 20, 100, 60))),
                List.of(key(1, "PENDING")));

        assertDoesNotThrow(() -> SnapshotValidator.validate(snapshot));
    }

    @Test
    void aMissingDefaultPolicyIsRejected() {
        ConfigurationSnapshot snapshot = snapshot(
                List.of(plan(1, "FREE", policy(7, "/api/**", "ANY", 20, 100, 60))),
                List.of());

        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(snapshot));
    }

    @Test
    void numbersOutsideTheConfigBoundsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(withPolicy(0, 100, 60)));
        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(withPolicy(1_000_001, 100, 60)));
        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(withPolicy(20, 0, 60)));
        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(withPolicy(20, 100, 86_401)));
    }

    @Test
    void anUnknownPlanIdIsRejected() {
        ConfigurationSnapshot snapshot = snapshot(
                List.of(plan(1, "FREE", policy(1, "/**", "ANY", 20, 100, 60))),
                List.of(key(99, "ACTIVE")));

        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(snapshot));
    }

    @Test
    void anUnparseablePathIsRejected() {
        ConfigurationSnapshot snapshot = snapshot(
                List.of(plan(1, "FREE", policy(1, "{", "ANY", 20, 100, 60))),
                List.of());

        assertThrows(IllegalArgumentException.class, () -> SnapshotValidator.validate(snapshot));
    }

    private static ConfigurationSnapshot withPolicy(int capacity, int refillTokens, int period) {
        return snapshot(
                List.of(plan(1, "FREE", policy(1, "/**", "ANY", capacity, refillTokens, period))),
                List.of());
    }

    private static ConfigurationSnapshot snapshot(List<PlanSnapshot> plans, List<ApiKeySnapshot> keys) {
        return new ConfigurationSnapshot(plans, keys);
    }

    private static PlanSnapshot plan(long id, String code, PolicySnapshot... policies) {
        return new PlanSnapshot(id, code, List.of(policies));
    }

    private static PolicySnapshot policy(
            long id,
            String pattern,
            String method,
            int capacity,
            int refillTokens,
            int period) {
        return new PolicySnapshot(id, pattern, method, capacity, refillTokens, period);
    }

    private static ApiKeySnapshot key(long planId, String status) {
        return new ApiKeySnapshot("abc", 42, planId, status);
    }
}
