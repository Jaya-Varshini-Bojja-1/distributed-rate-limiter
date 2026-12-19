package com.ratelimiter.gateway.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ApiKeysTest {

    @Test
    void sha256HexMatchesTheConfigurationServiceVector() {
        assertEquals(
                "f179b3fed5dee043299e786da9c79d399824be4bac6a85a886448a01c0dd4000",
                ApiKeys.sha256Hex("rlk_test"));
    }
}
