package com.ratelimiter.config.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class InternalTokens {

    private InternalTokens() {
    }

    public static boolean matches(String expected, String presented) {
        if (expected == null || expected.isEmpty() || presented == null || presented.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                presented.getBytes(StandardCharsets.UTF_8));
    }
}
