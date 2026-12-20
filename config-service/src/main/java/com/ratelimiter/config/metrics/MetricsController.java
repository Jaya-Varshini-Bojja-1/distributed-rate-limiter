package com.ratelimiter.config.metrics;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/metrics")
public class MetricsController {

    private final MetricsQueryService metrics;

    public MetricsController(MetricsQueryService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/summary")
    public MetricsSummaryResponse summary() {
        return metrics.summary();
    }

    @GetMapping("/policies")
    public List<PolicyMetricResponse> policies() {
        return metrics.policies();
    }

    @GetMapping("/gateways")
    public List<GatewayMetricResponse> gateways() {
        return metrics.gateways();
    }
}
