package com.ratelimiter.config.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.config.support.SessionClient;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MetricsApiIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long UNKNOWN_POLICY_ID = 999_999L;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7"))
            .withExposedPorts(6379);

    private static StringRedisTemplate redis;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("config.redis.host", REDIS::getHost);
        registry.add("config.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("config.redis.password", () -> "");
    }

    @Autowired
    private TestRestTemplate rest;

    private SessionClient session() {
        return new SessionClient(rest);
    }

    @BeforeAll
    static void connectRedis() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
    }

    @Test
    @Order(1)
    void emptyHashesAreZeros() throws Exception {
        SessionClient session = session();
        session.loginAsAdmin();
        ResponseEntity<String> summary = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/summary", null, String.class);
        ResponseEntity<String> policies = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/policies", null, String.class);

        assertEquals(HttpStatus.OK, summary.getStatusCode());
        JsonNode body = JSON.readTree(summary.getBody());
        assertEquals(0, body.get("allowed").asLong());
        assertEquals(0, body.get("denied").asLong());
        assertEquals(0, body.get("failOpen").asLong());
        assertEquals(HttpStatus.OK, policies.getStatusCode());
        assertEquals(0, JSON.readTree(policies.getBody()).size());
        ResponseEntity<String> gateways = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/gateways", null, String.class);
        assertEquals(HttpStatus.OK, gateways.getStatusCode());
        assertEquals(0, JSON.readTree(gateways.getBody()).size());
    }

    @Test
    @Order(2)
    void aSessionReadsJoinedPolicyCounts() throws Exception {
        SessionClient session = session();
        session.loginAsAdmin();
        JsonNode plans = JSON.readTree(session.exchange(
                HttpMethod.GET, "/api/v1/admin/plans", null, String.class).getBody());
        long freeId = 0;
        for (JsonNode plan : plans) {
            if ("FREE".equals(plan.get("code").asText())) {
                freeId = plan.get("id").asLong();
            }
        }
        JsonNode policies = JSON.readTree(session.exchange(
                HttpMethod.GET, "/api/v1/admin/plans/" + freeId + "/policies", null, String.class).getBody());
        long policyId = policies.get(0).get("id").asLong();

        redis.opsForHash().put(MetricsKeys.ALLOWED, Long.toString(policyId), "10");
        redis.opsForHash().put(MetricsKeys.ALLOWED, Long.toString(UNKNOWN_POLICY_ID), "1");
        redis.opsForHash().put(MetricsKeys.ALLOWED, "nope", "5");
        redis.opsForHash().put(MetricsKeys.DENIED, Long.toString(policyId), "2");
        redis.opsForHash().put(MetricsKeys.FAIL_OPEN, MetricsKeys.FAIL_OPEN_FIELD, "4");
        redis.opsForValue().set(MetricsKeys.SNAPSHOT_AGE_PREFIX + "gw-2", "11");
        redis.opsForValue().set(MetricsKeys.SNAPSHOT_AGE_PREFIX + "gw-1", "8");
        redis.opsForValue().set(MetricsKeys.SNAPSHOT_AGE_PREFIX + "bad", "nope");

        JsonNode summary = JSON.readTree(session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/summary", null, String.class).getBody());
        assertEquals(11, summary.get("allowed").asLong());
        assertEquals(2, summary.get("denied").asLong());
        assertEquals(4, summary.get("failOpen").asLong());
        assertTrue(summary.get("snapshotAgeSeconds") == null);

        JsonNode gateways = JSON.readTree(session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/gateways", null, String.class).getBody());
        assertEquals(2, gateways.size());
        assertEquals("gw-1", gateways.get(0).get("instanceId").asText());
        assertEquals(8, gateways.get(0).get("snapshotAgeSeconds").asLong());
        assertEquals("gw-2", gateways.get(1).get("instanceId").asText());
        assertEquals(11, gateways.get(1).get("snapshotAgeSeconds").asLong());

        JsonNode rows = JSON.readTree(session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/policies", null, String.class).getBody());
        assertEquals(2, rows.size());
        assertEquals(policyId, rows.get(0).get("policyId").asLong());
        assertEquals("FREE", rows.get(0).get("planCode").asText());
        assertEquals("/**", rows.get(0).get("pathPattern").asText());
        assertEquals("ANY", rows.get(0).get("httpMethod").asText());
        assertEquals(10, rows.get(0).get("allowed").asLong());
        assertEquals(2, rows.get(0).get("denied").asLong());
        assertEquals(UNKNOWN_POLICY_ID, rows.get(1).get("policyId").asLong());
        assertTrue(rows.get(1).get("planCode").isNull());
        assertTrue(rows.get(1).get("pathPattern").isNull());
        assertTrue(rows.get(1).get("httpMethod").isNull());
        assertEquals(1, rows.get(1).get("allowed").asLong());
        assertEquals(0, rows.get(1).get("denied").asLong());
    }

    @Test
    @Order(3)
    void metricsRequireASession() throws Exception {
        ResponseEntity<String> summary = rest.getForEntity("/api/v1/admin/metrics/summary", String.class);
        ResponseEntity<String> policies = rest.getForEntity("/api/v1/admin/metrics/policies", String.class);
        ResponseEntity<String> gateways = rest.getForEntity("/api/v1/admin/metrics/gateways", String.class);
        assertProblem(summary);
        assertProblem(policies);
        assertProblem(gateways);
    }

    @Test
    @Order(4)
    void redisDownReturns503AndPlansStillSucceed() throws Exception {
        SessionClient session = session();
        session.loginAsAdmin();
        REDIS.stop();

        ResponseEntity<String> summary = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/summary", null, String.class);
        ResponseEntity<String> policies = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/policies", null, String.class);
        ResponseEntity<String> gateways = session.exchange(
                HttpMethod.GET, "/api/v1/admin/metrics/gateways", null, String.class);
        ResponseEntity<String> plans = session.exchange(
                HttpMethod.GET, "/api/v1/admin/plans", null, String.class);

        assertUnavailable(summary);
        assertUnavailable(policies);
        assertUnavailable(gateways);
        assertEquals(HttpStatus.OK, plans.getStatusCode());
        assertTrue(JSON.readTree(plans.getBody()).size() >= 3);
    }

    private static void assertProblem(ResponseEntity<String> response) throws Exception {
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("UNAUTHORIZED", JSON.readTree(response.getBody()).get("code").asText());
    }

    private static void assertUnavailable(ResponseEntity<String> response) throws Exception {
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        JsonNode body = JSON.readTree(response.getBody());
        assertEquals("INTERNAL_ERROR", body.get("code").asText());
        assertEquals("Metrics are temporarily unavailable.", body.get("detail").asText());
    }
}
