package com.ratelimiter.gateway.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import com.ratelimiter.snapshot.PolicySnapshot;

import org.junit.jupiter.api.Test;

class PolicyMatcherTest {

    @Test
    void pathSpecificityBeatsMethodSpecificity() {
        List<PolicySnapshot> policies = List.of(
                policy(3, "/**", "ANY"),
                policy(8, "/api/**", "GET"),
                policy(7, "/api/orders/**", "ANY"));

        assertEquals(7, match(policies, "GET", "/api/orders/5"));
    }

    @Test
    void headDoesNotMatchAGetRule() {
        List<PolicySnapshot> policies = List.of(
                policy(1, "/**", "ANY"),
                policy(2, "/api/**", "GET"));

        assertEquals(1, match(policies, "HEAD", "/api/orders"));
        assertEquals(2, match(policies, "GET", "/api/orders"));
    }

    @Test
    void lowestPolicyIdBreaksARemainingTie() {
        List<PolicySnapshot> policies = List.of(
                policy(10, "/api/orders/**", "ANY"),
                policy(4, "/api/orders/**", "ANY"));

        assertEquals(4, match(policies, "GET", "/api/orders/5"));
    }

    @Test
    void exactPathBeatsSingleAndDoubleWildcard() {
        List<PolicySnapshot> policies = List.of(
                policy(4, "/api/orders/**", "GET"),
                policy(3, "/api/orders/*", "GET"),
                policy(2, "/api/orders/5", "GET"));

        assertEquals(2, match(policies, "GET", "/api/orders/5"));
    }

    @Test
    void specificMethodBeatsAnyWhenThePathIsTheSame() {
        List<PolicySnapshot> policies = List.of(
                policy(6, "/api/orders/**", "ANY"),
                policy(5, "/api/orders/**", "POST"));

        assertEquals(5, match(policies, "POST", "/api/orders"));
        assertEquals(6, match(policies, "GET", "/api/orders"));
    }

    @Test
    void noMatchReturnsEmpty() {
        Optional<PolicySnapshot> match = PolicyMatcher.mostSpecific(
                List.of(policy(1, "/admin/**", "ANY")),
                "GET",
                "/api/orders");

        assertTrue(match.isEmpty());
    }

    private static long match(List<PolicySnapshot> policies, String method, String path) {
        return PolicyMatcher.mostSpecific(policies, method, path).orElseThrow().policyId();
    }

    private static PolicySnapshot policy(long id, String pattern, String method) {
        return new PolicySnapshot(id, pattern, method, 1, 1, 60);
    }
}
