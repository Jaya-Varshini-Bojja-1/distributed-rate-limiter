package com.ratelimiter.gateway.snapshot;

import java.util.HashSet;
import java.util.Set;

import com.ratelimiter.snapshot.ApiKeySnapshot;
import com.ratelimiter.snapshot.ConfigurationSnapshot;
import com.ratelimiter.snapshot.PlanSnapshot;
import com.ratelimiter.snapshot.PolicySnapshot;

import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Section 6.6 checks. Structural failures still belong to {@link SnapshotView#compile}.
 * Duplicate policy ids, duplicate plan codes, and unknown nonblank client statuses are accepted.
 */
public final class SnapshotValidator {

    static final int MAX_TOKENS = 1_000_000;
    static final int MAX_PERIOD_SECONDS = 86_400;

    private SnapshotValidator() {
    }

    public static void validate(ConfigurationSnapshot snapshot) {
        if (snapshot == null || snapshot.plans() == null || snapshot.apiKeys() == null) {
            throw new IllegalArgumentException("snapshot, plans, and apiKeys are required");
        }
        PathPatternParser parser = new PathPatternParser();
        Set<Long> planIds = new HashSet<>();
        for (PlanSnapshot plan : snapshot.plans()) {
            if (plan == null || plan.policies() == null) {
                throw new IllegalArgumentException("plan policies are required");
            }
            planIds.add(plan.planId());
            boolean defaultPolicy = false;
            for (PolicySnapshot policy : plan.policies()) {
                if (policy == null || policy.pathPattern() == null || policy.httpMethod() == null) {
                    throw new IllegalArgumentException("policy path and method are required");
                }
                checkRange("capacity", policy.capacity(), MAX_TOKENS);
                checkRange("refillTokens", policy.refillTokens(), MAX_TOKENS);
                checkRange("refillPeriodSeconds", policy.refillPeriodSeconds(), MAX_PERIOD_SECONDS);
                try {
                    parser.parse(policy.pathPattern());
                } catch (RuntimeException exception) {
                    throw new IllegalArgumentException("invalid path pattern");
                }
                if ("/**".equals(policy.pathPattern()) && "ANY".equals(policy.httpMethod())) {
                    defaultPolicy = true;
                }
            }
            if (!defaultPolicy) {
                throw new IllegalArgumentException("plan is missing the default policy");
            }
        }
        for (ApiKeySnapshot key : snapshot.apiKeys()) {
            if (key == null) {
                throw new IllegalArgumentException("api key hash is required");
            }
            if (!planIds.contains(key.planId())) {
                throw new IllegalArgumentException("api key planId is not in the snapshot");
            }
        }
    }

    private static void checkRange(String name, int value, int max) {
        if (value < 1 || value > max) {
            throw new IllegalArgumentException(name + " must be between 1 and " + max);
        }
    }
}
