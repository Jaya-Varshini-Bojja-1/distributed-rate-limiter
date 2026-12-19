package com.ratelimiter.demo.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ratelimiter.demo.error.ApiException;
import com.ratelimiter.demo.error.ErrorCodes;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ClientIdsTest {

    @Test
    void blankAndMissingAreEmpty() {
        assertTrue(ClientIds.parse(null).isEmpty());
        assertTrue(ClientIds.parse("").isEmpty());
        assertTrue(ClientIds.parse("   ").isEmpty());
    }

    @Test
    void parsesPositiveInteger() {
        assertEquals(42L, ClientIds.parse("42").orElseThrow());
        assertEquals(Long.MAX_VALUE, ClientIds.parse(Long.toString(Long.MAX_VALUE)).orElseThrow());
    }

    @Test
    void rejectsZeroNegativeAndNonNumeric() {
        assertInvalid("0");
        assertInvalid("-1");
        assertInvalid("abc");
        assertInvalid("42abc");
        assertInvalid(" 42");
        assertInvalid("042");
        assertInvalid("9223372036854775808");
    }

    private static void assertInvalid(String header) {
        ApiException exception = assertThrows(ApiException.class, () -> ClientIds.parse(header));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals(ErrorCodes.VALIDATION_FAILED, exception.getCode());
        assertEquals("X-Client-Id", exception.getErrors().getFirst().field());
    }
}
