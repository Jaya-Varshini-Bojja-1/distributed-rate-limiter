package com.ratelimiter.config.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.config.support.SessionClient;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class AdminSecurityIT {

    private static final String PLAN = """
            {"code":"%s","name":"%s","defaultPolicy":{"capacity":10,"refillTokens":10,"refillPeriodSeconds":60}}
            """;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private FilterChainProxy filterChainProxy;

    @Autowired
    private ApplicationContext context;

    @Test
    void loginSucceedsAndReplacesTheCsrfCookie() {
        SessionClient client = new SessionClient(rest);
        ResponseEntity<String> page = client.openLogin();
        assertEquals(HttpStatus.NO_CONTENT, page.getStatusCode());
        String firstCsrf = client.csrf();
        assertNotNull(firstCsrf);

        ResponseEntity<String> loggedIn = client.submitLogin(SessionClient.USERNAME, SessionClient.PASSWORD);
        assertEquals(HttpStatus.NO_CONTENT, loggedIn.getStatusCode());
        assertTrue(loggedIn.getBody() == null || !loggedIn.getBody().contains(SessionClient.PASSWORD));
        String sessionCookie = setCookie(loggedIn, SessionClient.SESSION_COOKIE);
        assertNotNull(sessionCookie);
        String attributes = sessionCookie.substring(sessionCookie.indexOf(';')).toLowerCase(Locale.ROOT);
        assertTrue(attributes.contains("httponly"));
        assertTrue(attributes.contains("samesite=lax"));
        assertFalse(attributes.contains("secure"));
        assertNotEquals(firstCsrf, client.csrf());
    }

    @Test
    void loginFailureIsAProblemAndDoesNotAuthenticate() throws Exception {
        SessionClient wrongPassword = new SessionClient(rest);
        wrongPassword.openLogin();
        ResponseEntity<String> wrong = wrongPassword.submitLogin(SessionClient.USERNAME, "wrong-password");
        assertProblem(wrong, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertFalse(wrong.getBody().contains("wrong-password"));
        assertFalse(wrong.getBody().contains(SessionClient.PASSWORD));
        assertProblem(
                wrongPassword.exchange(HttpMethod.GET, "/api/v1/admin/plans", null, String.class),
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED");

        SessionClient unknown = new SessionClient(rest);
        unknown.openLogin();
        ResponseEntity<String> missingUser = unknown.submitLogin("someone-else", "wrong-password");
        assertProblem(missingUser, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertEquals(wrong.getBody() == null ? null : mapper.readTree(wrong.getBody()).get("detail").asText(),
                mapper.readTree(missingUser.getBody()).get("detail").asText());
    }

    @Test
    void adminGetWithoutASessionIsUnauthorized() throws Exception {
        SessionClient client = new SessionClient(rest);
        assertProblem(
                client.exchange(HttpMethod.GET, "/api/v1/admin/plans", null, String.class),
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED");
    }

    @Test
    void rawCookieCsrfAllowsAStateChange() {
        SessionClient client = new SessionClient(rest);
        client.loginAsAdmin();
        String raw = client.csrf();
        ResponseEntity<String> created = client.exchangeWithCsrfHeader(
                HttpMethod.POST,
                "/api/v1/admin/plans",
                PLAN.formatted("CSRF_OK", "CSRF"),
                String.class,
                raw);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(raw, client.csrf());
    }

    @Test
    void missingCsrfTokenIsForbidden() throws Exception {
        SessionClient client = new SessionClient(rest);
        client.loginAsAdmin();
        String raw = client.csrf();
        ResponseEntity<String> rejected = client.exchangeWithCsrfHeader(
                HttpMethod.POST,
                "/api/v1/admin/plans",
                PLAN.formatted("CSRF_MISSING", "Missing"),
                String.class,
                null);
        assertProblem(rejected, HttpStatus.FORBIDDEN, "FORBIDDEN");
        assertFalse(rejected.getBody().contains(raw));
    }

    @Test
    void incorrectCsrfTokenIsForbidden() throws Exception {
        SessionClient client = new SessionClient(rest);
        client.loginAsAdmin();
        String raw = client.csrf();
        String wrong = "incorrect-csrf-token";
        assertNotEquals(raw, wrong);
        ResponseEntity<String> rejected = client.exchangeWithCsrfHeader(
                HttpMethod.POST,
                "/api/v1/admin/plans",
                PLAN.formatted("CSRF_WRONG", "Wrong"),
                String.class,
                wrong);
        assertProblem(rejected, HttpStatus.FORBIDDEN, "FORBIDDEN");
        assertFalse(rejected.getBody().contains(raw));
        assertFalse(rejected.getBody().contains(wrong));
    }

    @Test
    void stateChangeWithValidCsrfAndNoSessionIsUnauthorized() throws Exception {
        SessionClient client = new SessionClient(rest);
        client.openLogin();
        String raw = client.csrf();
        ResponseEntity<String> rejected = client.exchangeWithCsrfHeader(
                HttpMethod.POST,
                "/api/v1/admin/plans",
                PLAN.formatted("CSRF_ANON", "Anonymous"),
                String.class,
                raw);
        assertProblem(rejected, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
    }

    @Test
    void loginWithARawCsrfTokenAndAWrongPasswordIsUnauthorized() throws Exception {
        SessionClient client = new SessionClient(rest);
        client.openLogin();
        String raw = client.csrf();
        ResponseEntity<String> rejected = client.submitLogin(SessionClient.USERNAME, "wrong-password");
        assertProblem(rejected, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertFalse(rejected.getBody().contains(raw));
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        SessionClient client = new SessionClient(rest);
        client.loginAsAdmin();
        ResponseEntity<String> loggedOut = client.logout();
        assertEquals(HttpStatus.NO_CONTENT, loggedOut.getStatusCode());
        assertProblem(
                client.exchange(HttpMethod.GET, "/api/v1/admin/plans", null, String.class),
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED");
    }

    @Test
    void internalTokenFilterIsRegisteredOnce() {
        long count = 0;
        for (SecurityFilterChain chain : filterChainProxy.getFilterChains()) {
            count += chain.getFilters().stream().filter(filter -> filter instanceof InternalTokenFilter).count();
        }
        assertEquals(1, count);
        assertTrue(context.getBeansOfType(InternalTokenFilter.class).isEmpty());
    }

    @Test
    void snapshotRequiresTheInternalToken() throws Exception {
        SessionClient anonymous = new SessionClient(rest);
        ResponseEntity<byte[]> missing = anonymous.snapshot(null, null, false);
        ResponseEntity<byte[]> wrong = anonymous.snapshot(null, "wrong-internal-token", false);
        assertProblemBytes(missing, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertProblemBytes(wrong, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertEquals(detail(missing), detail(wrong));
        assertFalse(new String(wrong.getBody()).contains("wrong-internal-token"));

        SessionClient admin = new SessionClient(rest);
        admin.loginAsAdmin();
        ResponseEntity<byte[]> sessionOnly = admin.snapshot(null, null, true);
        assertProblemBytes(sessionOnly, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertEquals(detail(missing), detail(sessionOnly));

        ResponseEntity<byte[]> ok = anonymous.snapshot(null, SessionClient.INTERNAL_TOKEN, false);
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertNotNull(ok.getHeaders().getETag());
        assertTrue(ok.getBody().length > 0);

        ResponseEntity<byte[]> notModified = anonymous.snapshot(
                ok.getHeaders().getETag(), SessionClient.INTERNAL_TOKEN, false);
        assertEquals(HttpStatus.NOT_MODIFIED, notModified.getStatusCode());
        assertTrue(notModified.getBody() == null || notModified.getBody().length == 0);
    }

    private void assertProblem(ResponseEntity<String> response, HttpStatus status, String code) throws Exception {
        assertEquals(status, response.getStatusCode());
        assertTrue(response.getHeaders().getContentType().includes(MediaType.APPLICATION_PROBLEM_JSON));
        JsonNode body = mapper.readTree(response.getBody());
        assertProblemFields(response.getHeaders().getFirst("X-Request-Id"), body, status, code);
    }

    private void assertProblemBytes(ResponseEntity<byte[]> response, HttpStatus status, String code) throws Exception {
        assertEquals(status, response.getStatusCode());
        assertTrue(response.getHeaders().getContentType().includes(MediaType.APPLICATION_PROBLEM_JSON));
        JsonNode body = mapper.readTree(response.getBody());
        assertProblemFields(response.getHeaders().getFirst("X-Request-Id"), body, status, code);
    }

    private static void assertProblemFields(String requestId, JsonNode body, HttpStatus status, String code) {
        assertEquals("about:blank", body.get("type").asText());
        assertEquals(status.getReasonPhrase(), body.get("title").asText());
        assertEquals(status.value(), body.get("status").asInt());
        assertFalse(body.get("detail").asText().isBlank());
        assertFalse(body.get("instance").asText().isBlank());
        assertEquals(code, body.get("code").asText());
        assertNotNull(requestId);
        assertEquals(requestId, body.get("requestId").asText());
    }

    private String detail(ResponseEntity<byte[]> response) throws Exception {
        return mapper.readTree(response.getBody()).get("detail").asText();
    }

    private static String setCookie(ResponseEntity<?> response, String name) {
        List<String> cookies = response.getHeaders().get("Set-Cookie");
        assertNotNull(cookies);
        String found = null;
        for (String cookie : cookies) {
            if (cookie.startsWith(name + "=") && cookie.length() > name.length() + 1 && cookie.charAt(name.length() + 1) != ';') {
                found = cookie;
            }
        }
        return found;
    }
}
