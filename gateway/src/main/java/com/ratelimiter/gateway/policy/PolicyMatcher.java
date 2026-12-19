package com.ratelimiter.gateway.policy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.ratelimiter.snapshot.PolicySnapshot;

import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * One match per request: path specificity, then a specific method over {@code ANY}, then the lowest policy id.
 */
public final class PolicyMatcher {

    private PolicyMatcher() {
    }

    public static Optional<PolicySnapshot> mostSpecific(List<PolicySnapshot> policies, String method, String path) {
        if (policies == null || policies.isEmpty() || method == null || path == null) {
            return Optional.empty();
        }
        PathContainer container = PathContainer.parsePath(path);
        PathPatternParser parser = new PathPatternParser();
        List<Candidate> matches = new ArrayList<>();
        for (PolicySnapshot policy : policies) {
            if (!methodMatches(policy.httpMethod(), method)) {
                continue;
            }
            PathPattern pattern = parser.parse(policy.pathPattern());
            if (pattern.matches(container)) {
                matches.add(new Candidate(policy, pattern));
            }
        }
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        matches.sort(PolicyMatcher::compare);
        return Optional.of(matches.get(0).policy());
    }

    private static int compare(Candidate left, Candidate right) {
        int pathOrder = PathPattern.SPECIFICITY_COMPARATOR.compare(left.pattern(), right.pattern());
        if (pathOrder != 0) {
            return pathOrder;
        }
        int methodOrder = Boolean.compare(isAny(left.policy()), isAny(right.policy()));
        if (methodOrder != 0) {
            return methodOrder;
        }
        return Long.compare(left.policy().policyId(), right.policy().policyId());
    }

    private static boolean methodMatches(String policyMethod, String requestMethod) {
        return "ANY".equals(policyMethod) || policyMethod.equals(requestMethod);
    }

    private static boolean isAny(PolicySnapshot policy) {
        return "ANY".equals(policy.httpMethod());
    }

    private record Candidate(PolicySnapshot policy, PathPattern pattern) {
    }
}
