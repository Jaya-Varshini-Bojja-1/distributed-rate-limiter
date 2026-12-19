package com.ratelimiter.gateway.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RequestIdsTest {

    @Test
    void aUuidIsKeptAndAnythingElseIsReplaced() {
        String uuid = "7f3c2a9e-1b2c-4d5e-8f90-123456789abc";
        assertEquals(uuid, RequestIds.accept(uuid));

        String replaced = RequestIds.accept("bad\r\ninjected");
        assertNotEquals("bad\r\ninjected", replaced);
        assertTrue(replaced.matches(
                "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"));
        assertFalse(replaced.contains("bad"));
        assertFalse(replaced.contains("\n"));
        assertFalse(replaced.contains("\r"));
    }
}
