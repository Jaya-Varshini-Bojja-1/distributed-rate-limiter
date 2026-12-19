package com.ratelimiter.gateway.error;

import java.net.ConnectException;
import java.net.SocketTimeoutException;

import org.springframework.web.client.ResourceAccessException;

/**
 * Classifies failures of the backend HTTP client. Redis failures are not handled here.
 */
public final class BackendFailures {

    private BackendFailures() {
    }

    public static boolean responseTimeout(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (connectFailure(current)) {
                return false;
            }
            if (readTimeout(current)) {
                return true;
            }
        }
        return false;
    }

    public static boolean unreachable(Throwable error) {
        if (responseTimeout(error)) {
            return false;
        }
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof ResourceAccessException || connectFailure(current)) {
                return true;
            }
        }
        return false;
    }

    private static boolean connectFailure(Throwable current) {
        String name = current.getClass().getSimpleName();
        if (name.contains("ConnectTimeout") || current instanceof ConnectException) {
            return true;
        }
        if (current instanceof SocketTimeoutException) {
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase();
            return message.contains("connect");
        }
        return false;
    }

    private static boolean readTimeout(Throwable current) {
        if (connectFailure(current)) {
            return false;
        }
        String name = current.getClass().getSimpleName();
        return current instanceof SocketTimeoutException
                || "HttpTimeoutException".equals(name)
                || "ReadTimeoutException".equals(name);
    }
}
