package com.ratelimiter.config.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

class MetricsQueryTest {

    @Test
    void summarySumsPolicyFieldsAndReadsFailOpenTotal() {
        MetricsSummaryResponse summary = MetricsQueryService.summarize(
                Map.of("4", "10", "9", "2", "total", "100", "later", "nope"),
                Map.of("4", "3", "0", "8", "-1", "1"),
                Map.of("total", "6", "gw-1", "4", "other", "bad"));

        assertEquals(12, summary.allowed());
        assertEquals(3, summary.denied());
        assertEquals(6, summary.failOpen());
    }

    @Test
    void policyRowsKeepUnknownIdsAndIgnoreNonNumericFields() {
        var rows = MetricsQueryService.rows(
                MetricsQueryService.amounts(Map.of("4", "10", "15", "1", "nope", "9")),
                MetricsQueryService.amounts(Map.of("15", "bad", "4", "2")),
                Map.of(4L, new MetricsQueryService.PolicyLabel("FREE", "/**", "ANY")));

        assertEquals(2, rows.size());
        PolicyMetricResponse known = rows.get(0);
        assertEquals(4, known.policyId());
        assertEquals("FREE", known.planCode());
        assertEquals("/**", known.pathPattern());
        assertEquals("ANY", known.httpMethod());
        assertEquals(10, known.allowed());
        assertEquals(2, known.denied());
        PolicyMetricResponse unknown = rows.get(1);
        assertEquals(15, unknown.policyId());
        assertNull(unknown.planCode());
        assertNull(unknown.pathPattern());
        assertNull(unknown.httpMethod());
        assertEquals(1, unknown.allowed());
        assertEquals(0, unknown.denied());
    }

    @Test
    void gatewayRowsKeepEachInstanceAndIgnoreBadValues() {
        var rows = MetricsQueryService.gatewayRows(Map.of(
                "rl:metrics:snapshot_age:gw-2", "11",
                "rl:metrics:snapshot_age:gw-1", "8",
                "rl:metrics:snapshot_age:bad", "nope",
                "rl:metrics:snapshot_age:", "4",
                "rl:metrics:allowed", "9",
                "rl:bucket:42:7", "1"));

        assertEquals(2, rows.size());
        assertEquals("gw-1", rows.get(0).instanceId());
        assertEquals(8, rows.get(0).snapshotAgeSeconds());
        assertEquals("gw-2", rows.get(1).instanceId());
        assertEquals(11, rows.get(1).snapshotAgeSeconds());
        MetricsSummaryResponse summary = MetricsQueryService.summarize(Map.of(), Map.of(), Map.of());
        assertEquals(0, summary.allowed());
        assertEquals(0, summary.denied());
        assertEquals(0, summary.failOpen());
        assertTrue(rows.stream().noneMatch(row -> row.instanceId().contains("42")));
    }
}
