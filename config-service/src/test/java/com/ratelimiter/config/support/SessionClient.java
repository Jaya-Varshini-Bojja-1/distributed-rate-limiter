package com.ratelimiter.config.support;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.ratelimiter.config.security.InternalTokenFilter;

import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class SessionClient {

    public static final String USERNAME = "admin";
    public static final String PASSWORD = "test-password";
    public static final String INTERNAL_TOKEN = "test-internal-token";
    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";
    public static final String SESSION_COOKIE = "JSESSIONID";

    private final TestRestTemplate rest;
    private String sessionId;
    private String csrf;

    public SessionClient(TestRestTemplate rest) {
        this.rest = rest;
    }

    public String csrf() {
        return csrf;
    }

    public ResponseEntity<String> openLogin() {
        return exchange(HttpMethod.GET, "/login", null, String.class, false, null);
    }

    public ResponseEntity<String> submitLogin(String username, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        headers.set(CSRF_HEADER, csrf);
        applyCookies(headers);
        String body = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
        ResponseEntity<String> response = rest.exchange(
                "/login", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        capture(response.getHeaders());
        return response;
    }

    public void loginAsAdmin() {
        openLogin();
        ResponseEntity<String> response = submitLogin(USERNAME, PASSWORD);
        if (response.getStatusCode() != HttpStatus.NO_CONTENT) {
            throw new AssertionError("Login failed: " + response.getStatusCode() + " " + response.getBody());
        }
    }

    public ResponseEntity<String> logout() {
        return exchange(HttpMethod.POST, "/logout", null, String.class, true, csrf);
    }

    public <T> ResponseEntity<T> exchange(HttpMethod method, String path, String json, Class<T> type) {
        boolean unsafe = method == HttpMethod.POST
                || method == HttpMethod.PUT
                || method == HttpMethod.PATCH
                || method == HttpMethod.DELETE;
        return exchange(method, path, json, type, unsafe, csrf);
    }

    public <T> ResponseEntity<T> exchangeWithCsrfHeader(
            HttpMethod method, String path, String json, Class<T> type, String csrfHeader) {
        return exchange(method, path, json, type, csrfHeader != null, csrfHeader);
    }

    public ResponseEntity<byte[]> snapshot(String ifNoneMatch, String token, boolean includeSession) {
        HttpHeaders headers = new HttpHeaders();
        if (includeSession) {
            applyCookies(headers);
        }
        if (token != null) {
            headers.set(InternalTokenFilter.HEADER, token);
        }
        if (ifNoneMatch != null) {
            headers.set(HttpHeaders.IF_NONE_MATCH, ifNoneMatch);
        }
        return rest.exchange("/internal/v1/snapshot", HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
    }

    private <T> ResponseEntity<T> exchange(
            HttpMethod method,
            String path,
            String json,
            Class<T> type,
            boolean includeCsrf,
            String csrfHeader) {
        HttpHeaders headers = new HttpHeaders();
        applyCookies(headers);
        if (includeCsrf) {
            headers.set(CSRF_HEADER, csrfHeader);
        }
        HttpEntity<?> entity;
        if (json == null) {
            entity = new HttpEntity<>(headers);
        } else {
            headers.setContentType(MediaType.APPLICATION_JSON);
            entity = new HttpEntity<>(json, headers);
        }
        ResponseEntity<T> response = rest.exchange(path, method, entity, type);
        capture(response.getHeaders());
        return response;
    }

    private void applyCookies(HttpHeaders headers) {
        StringBuilder cookie = new StringBuilder();
        if (sessionId != null && !sessionId.isEmpty()) {
            cookie.append(SESSION_COOKIE).append('=').append(sessionId);
        }
        if (csrf != null && !csrf.isEmpty()) {
            if (!cookie.isEmpty()) {
                cookie.append("; ");
            }
            cookie.append(CSRF_COOKIE).append('=').append(csrf);
        }
        if (!cookie.isEmpty()) {
            headers.set(HttpHeaders.COOKIE, cookie.toString());
        }
    }

    private void capture(HttpHeaders headers) {
        List<String> setCookies = headers.get(HttpHeaders.SET_COOKIE);
        if (setCookies == null) {
            return;
        }
        String session = null;
        boolean sawSession = false;
        String token = null;
        boolean sawToken = false;
        for (String setCookie : setCookies) {
            String pair = setCookie.split(";", 2)[0];
            int separator = pair.indexOf('=');
            if (separator < 0) {
                continue;
            }
            String name = pair.substring(0, separator).trim();
            String value = pair.substring(separator + 1).trim();
            if (SESSION_COOKIE.equals(name)) {
                sawSession = true;
                if (!value.isEmpty()) {
                    session = value;
                }
            } else if (CSRF_COOKIE.equals(name)) {
                sawToken = true;
                if (!value.isEmpty()) {
                    token = value;
                }
            }
        }
        if (sawSession) {
            sessionId = session;
        }
        if (sawToken) {
            csrf = token;
        }
    }
}
