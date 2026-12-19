package com.ratelimiter.gateway.error;

public final class ErrorCodes {

    public static final String UNAUTHORIZED = "UNAUTHORIZED";
    public static final String CLIENT_SUSPENDED = "CLIENT_SUSPENDED";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED";
    public static final String SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE";
    public static final String BAD_GATEWAY = "BAD_GATEWAY";
    public static final String GATEWAY_TIMEOUT = "GATEWAY_TIMEOUT";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private ErrorCodes() {
    }
}
