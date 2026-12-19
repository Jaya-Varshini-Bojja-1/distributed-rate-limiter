package com.ratelimiter.gateway.web;

import java.util.UUID;
import java.util.regex.Pattern;

public final class RequestIds {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private RequestIds() {
    }

    public static String accept(String supplied) {
        if (supplied != null && UUID_PATTERN.matcher(supplied).matches()) {
            return supplied;
        }
        return UUID.randomUUID().toString();
    }

    public static void set(String requestId) {
        CURRENT.set(requestId);
    }

    public static String current() {
        String requestId = CURRENT.get();
        return requestId == null ? "unknown" : requestId;
    }

    public static void clear() {
        CURRENT.remove();
    }
}
