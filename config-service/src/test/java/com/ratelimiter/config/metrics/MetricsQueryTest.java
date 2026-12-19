package com.ratelimiter.config.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
