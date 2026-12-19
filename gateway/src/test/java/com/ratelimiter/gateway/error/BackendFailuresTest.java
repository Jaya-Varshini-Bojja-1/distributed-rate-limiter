package com.ratelimiter.gateway.error;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class BackendFailuresTest {

    @Test
    void connectionFailuresAreUnreachableAndReadTimeoutsAreNot() throws Exception {
        ResourceAccessException refused = new ResourceAccessException("down", new ConnectException("refused"));
        assertTrue(BackendFailures.unreachable(refused));
        assertFalse(BackendFailures.responseTimeout(refused));

        ResourceAccessException connectTimeout = new ResourceAccessException(
                "connect",
                new HttpConnectTimeoutException("connect timed out"));
        assertTrue(BackendFailures.unreachable(connectTimeout));
        assertFalse(BackendFailures.responseTimeout(connectTimeout));

        ResourceAccessException readTimeout = new ResourceAccessException(
                "read",
                new SocketTimeoutException("Read timed out"));
        assertTrue(BackendFailures.responseTimeout(readTimeout));
        assertFalse(BackendFailures.unreachable(readTimeout));

        ResourceAccessException httpRead = new ResourceAccessException("read", new HttpTimeoutException("read"));
        assertTrue(BackendFailures.responseTimeout(httpRead));
        assertFalse(BackendFailures.unreachable(httpRead));
    }
}
