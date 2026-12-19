package com.ratelimiter.gateway.web;

public final class GatewayHeaders {

    public static final String API_KEY = "X-API-Key";
    public static final String CLIENT_ID = "X-Client-Id";
    public static final String REQUEST_ID = "X-Request-Id";
    public static final String LIMIT = "X-RateLimit-Limit";
    public static final String REMAINING = "X-RateLimit-Remaining";
    public static final String RESET = "X-RateLimit-Reset";
    public static final String RETRY_AFTER = "Retry-After";
    public static final String AUTHENTICATE = "WWW-Authenticate";
    public static final String API_KEY_SCHEME = "ApiKey";

    private GatewayHeaders() {
    }
}
