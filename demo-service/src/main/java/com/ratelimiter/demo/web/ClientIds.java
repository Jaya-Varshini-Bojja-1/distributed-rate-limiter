package com.ratelimiter.demo.web;

import java.util.Optional;
import java.util.regex.Pattern;

import com.ratelimiter.demo.error.ApiException;

/**
 * Reads {@code X-Client-Id} as supplied by the gateway. This service does not authenticate the header.
 * Trusting it is safe only when the process is not reachable except through the gateway.
 */
public final class ClientIds {

    private static final Pattern POSITIVE_LONG = Pattern.compile("[1-9][0-9]{0,18}");

    private ClientIds() {
    }

    public static Optional<Long> parse(String header) {
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        if (!POSITIVE_LONG.matcher(header).matches()) {
            throw invalid();
        }
        try {
            return Optional.of(Long.parseLong(header));
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return ApiException.validation("X-Client-Id", "must be a positive integer");
    }
}
