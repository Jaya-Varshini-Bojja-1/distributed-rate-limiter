package com.ratelimiter.config.metrics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import com.ratelimiter.config.error.ApiException;
import com.ratelimiter.config.error.ErrorCodes;
import com.ratelimiter.config.policy.RateLimitPolicy;
import com.ratelimiter.config.policy.RateLimitPolicyRepository;
import com.ratelimiter.config.web.RequestIds;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import io.lettuce.core.RedisException;

@Service
public class MetricsQueryService {

    private static final Logger log = LoggerFactory.getLogger(MetricsQueryService.class);

    private final MetricsRedisClient redis;
    private final RateLimitPolicyRepository policies;

    public MetricsQueryService(MetricsRedisClient redis, RateLimitPolicyRepository policies) {
        this.redis = redis;
        this.policies = policies;
    }

    public MetricsSummaryResponse summary() {
        Hashes hashes = read();
        return summarize(hashes.allowed(), hashes.denied(), hashes.failOpen());
    }

    public List<GatewayMetricResponse> gateways() {
        try {
            return gatewayRows(redis.valuesByKey(MetricsKeys.SNAPSHOT_AGE_PREFIX + "*"));
        } catch (DataAccessException | RedisException exception) {
            log.error("Metrics storage is unavailable requestId={}", RequestIds.current(), exception);
            throw unavailable();
        }
    }

    public List<PolicyMetricResponse> policies() {
        Hashes hashes = read();
        Map<Long, Long> allowed = amounts(hashes.allowed());
        Map<Long, Long> denied = amounts(hashes.denied());
        TreeSet<Long> ids = new TreeSet<>();
        ids.addAll(allowed.keySet());
        ids.addAll(denied.keySet());
        Map<Long, PolicyLabel> labels = labels(ids);
        return rows(allowed, denied, labels);
    }

    static MetricsSummaryResponse summarize(
            Map<String, String> allowed,
            Map<String, String> denied,
            Map<String, String> failOpen) {
        return new MetricsSummaryResponse(sum(allowed), sum(denied), failOpen(failOpen));
    }

    static List<PolicyMetricResponse> rows(
            Map<Long, Long> allowed,
            Map<Long, Long> denied,
            Map<Long, PolicyLabel> labels) {
        TreeSet<Long> ids = new TreeSet<>();
        ids.addAll(allowed.keySet());
        ids.addAll(denied.keySet());
        List<PolicyMetricResponse> rows = new ArrayList<>();
        for (Long id : ids) {
            PolicyLabel label = labels.get(id);
            rows.add(new PolicyMetricResponse(
                    id,
                    label == null ? null : label.planCode(),
                    label == null ? null : label.pathPattern(),
                    label == null ? null : label.httpMethod(),
                    allowed.getOrDefault(id, 0L),
                    denied.getOrDefault(id, 0L)));
        }
        return rows;
    }

    static Map<Long, Long> amounts(Map<String, String> fields) {
        Map<Long, Long> amounts = new HashMap<>();
        if (fields == null) {
            return amounts;
        }
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            Long policyId = policyId(entry.getKey());
            Long amount = amount(entry.getValue());
            if (policyId == null || amount == null) {
                continue;
            }
            amounts.merge(policyId, amount, Long::sum);
        }
        return amounts;
    }

    private Hashes read() {
        try {
            return new Hashes(
                    redis.entries(MetricsKeys.ALLOWED),
                    redis.entries(MetricsKeys.DENIED),
                    redis.entries(MetricsKeys.FAIL_OPEN));
        } catch (DataAccessException | RedisException exception) {
            log.error("Metrics storage is unavailable requestId={}", RequestIds.current(), exception);
            throw unavailable();
        }
    }

    static List<GatewayMetricResponse> gatewayRows(Map<String, String> values) {
        List<GatewayMetricResponse> rows = new ArrayList<>();
        if (values == null) {
            return rows;
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String instanceId = instanceId(entry.getKey());
            Long age = amount(entry.getValue());
            if (instanceId == null || age == null || age < 0) {
                continue;
            }
            rows.add(new GatewayMetricResponse(instanceId, age));
        }
        rows.sort(Comparator.comparing(GatewayMetricResponse::instanceId));
        return rows;
    }

    private static ApiException unavailable() {
        return new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                ErrorCodes.INTERNAL_ERROR,
                "Metrics are temporarily unavailable.");
    }

    private static String instanceId(String key) {
        if (key == null || !key.startsWith(MetricsKeys.SNAPSHOT_AGE_PREFIX)) {
            return null;
        }
        String instanceId = key.substring(MetricsKeys.SNAPSHOT_AGE_PREFIX.length());
        if (instanceId.isBlank()) {
            return null;
        }
        return instanceId;
    }

    private Map<Long, PolicyLabel> labels(TreeSet<Long> ids) {
        Map<Long, PolicyLabel> labels = new HashMap<>();
        if (ids.isEmpty()) {
            return labels;
        }
        for (RateLimitPolicy policy : policies.findWithPlanByIdIn(ids)) {
            labels.put(policy.getId(), new PolicyLabel(
                    policy.getPlan().getCode(),
                    policy.getPathPattern(),
                    policy.getHttpMethod().name()));
        }
        return labels;
    }

    private static long sum(Map<String, String> fields) {
        long total = 0;
        for (long amount : amounts(fields).values()) {
            total += amount;
        }
        return total;
    }

    private static long failOpen(Map<String, String> fields) {
        if (fields == null) {
            return 0;
        }
        Long amount = amount(fields.get(MetricsKeys.FAIL_OPEN_FIELD));
        return amount == null ? 0 : amount;
    }

    private static Long policyId(String field) {
        if (field == null) {
            return null;
        }
        try {
            long id = Long.parseLong(field);
            return id > 0 ? id : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Long amount(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private record Hashes(Map<String, String> allowed, Map<String, String> denied, Map<String, String> failOpen) {
    }

    record PolicyLabel(String planCode, String pathPattern, String httpMethod) {
    }
}
