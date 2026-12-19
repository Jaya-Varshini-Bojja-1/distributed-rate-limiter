package com.ratelimiter.gateway.snapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.ratelimiter.gateway.policy.PolicyMatcher;
import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Immutable lookup built entirely before it is published. A failed compile leaves the previous view in place.
 */
public final class SnapshotView {

    private final Map<String, ApiKeySnapshot> keysByHash;
    private final Map<Long, List<PolicySnapshot>> policiesByPlan;

    private SnapshotView(Map<String, ApiKeySnapshot> keysByHash, Map<Long, List<PolicySnapshot>> policiesByPlan) {
        this.keysByHash = keysByHash;
        this.policiesByPlan = policiesByPlan;
    }

    public static SnapshotView compile(ConfigurationSnapshot snapshot) {
        if (snapshot == null || snapshot.plans() == null || snapshot.apiKeys() == null) {
            throw new IllegalArgumentException("snapshot, plans, and apiKeys are required");
        }
        Map<String, ApiKeySnapshot> keys = new HashMap<>();
        for (ApiKeySnapshot key : snapshot.apiKeys()) {
            if (key == null || key.keyHash() == null || key.keyHash().isBlank()) {
                throw new IllegalArgumentException("api key hash is required");
            }
            if (keys.putIfAbsent(key.keyHash(), key) != null) {
                throw new IllegalArgumentException("duplicate key hash");
            }
        }
        PathPatternParser parser = new PathPatternParser();
        Map<Long, List<PolicySnapshot>> policies = new HashMap<>();
        for (PlanSnapshot plan : snapshot.plans()) {
            if (plan == null || plan.policies() == null) {
                throw new IllegalArgumentException("plan policies are required");
            }
            List<PolicySnapshot> compiled = new ArrayList<>();
            for (PolicySnapshot policy : plan.policies()) {
                compiled.add(validate(parser, policy));
            }
            policies.put(plan.planId(), List.copyOf(compiled));
        }
        return new SnapshotView(Map.copyOf(keys), Map.copyOf(policies));
    }

    public Optional<ApiKeySnapshot> key(String keyHash) {
        if (keyHash == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(keysByHash.get(keyHash));
    }

    public Optional<PolicySnapshot> match(long planId, String method, String path) {
        List<PolicySnapshot> policies = policiesByPlan.get(planId);
        if (policies == null || policies.isEmpty()) {
            return Optional.empty();
        }
        return PolicyMatcher.mostSpecific(policies, method, path);
    }

    private static PolicySnapshot validate(PathPatternParser parser, PolicySnapshot policy) {
        if (policy == null || policy.pathPattern() == null || policy.httpMethod() == null || policy.httpMethod().isBlank()) {
            throw new IllegalArgumentException("policy path and method are required");
        }
        try {
            parser.parse(policy.pathPattern());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("invalid path pattern");
        }
        return policy;
    }
}
