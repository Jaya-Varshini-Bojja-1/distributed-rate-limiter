package com.ratelimiter.config.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InternalTokensTest {

    @Test
    void equalTokensMatch() {
        assertTrue(InternalTokens.matches("test-internal-token", "test-internal-token"));
    }

    @Test
    void oneCharacterDifferenceDoesNotMatch() {
        assertFalse(InternalTokens.matches("test-internal-token", "test-internal-tokem"));
    }

    @Test
    void emptyAndDifferentLengthsDoNotMatchAndDoNotThrow() {
        assertDoesNotThrow(() -> {
            assertFalse(InternalTokens.matches("", ""));
            assertFalse(InternalTokens.matches("token", ""));
            assertFalse(InternalTokens.matches("", "token"));
            assertFalse(InternalTokens.matches("token", "token-longer"));
            assertFalse(InternalTokens.matches(null, null));
            assertFalse(InternalTokens.matches("token", null));
            assertFalse(InternalTokens.matches(null, "token"));
        });
    }
}
