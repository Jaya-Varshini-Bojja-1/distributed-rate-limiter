package com.ratelimiter.gateway.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class InstanceIdsTest {

    @Test
    void gatewayIdsBecomeSnapshotAgeKeys() {
        assertEquals("gw-1", InstanceIds.parse("gw-1"));
        assertEquals("gw-2", InstanceIds.parse("gw-2"));
        assertEquals("rl:metrics:snapshot_age:gw-1", InstanceIds.redisKey("gw-1"));
        assertEquals("rl:metrics:snapshot_age:gw-2", InstanceIds.redisKey("gw-2"));
    }

    @Test
    void blankOrUnsafeIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.parse(null));
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.parse(""));
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.parse("gw 1"));
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.parse("gw:1"));
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.parse("../gw"));
        assertThrows(IllegalArgumentException.class, () -> InstanceIds.redisKey("client-1:key"));
    }
}
