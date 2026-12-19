package com.ratelimiter.demo.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

class OrderStoreTest {

    private static final Instant FIXED = Instant.parse("2026-11-05T12:00:00Z");

    private final OrderStore store = new OrderStore(Clock.fixed(FIXED, ZoneOffset.UTC));

    @Test
    void assignsIncreasingIdsAndListsInIdOrder() {
        Order first = store.create("WIDGET", 2, 42L);
        Order second = store.create("GADGET", 1, null);

        assertEquals(1L, first.id());
        assertEquals(2L, second.id());
        assertEquals(FIXED, first.createdAt());
        assertEquals(42L, first.clientId());
        assertNull(second.clientId());
        assertEquals(List.of(first, second), store.list());
    }

    @Test
    void missingIdIsEmpty() {
        assertTrue(store.find(1L).isEmpty());
    }

    @Test
    void clearDropsOrdersAndRestartsIds() {
        store.create("WIDGET", 1, null);
        store.clear();

        assertTrue(store.list().isEmpty());
        assertTrue(store.find(1L).isEmpty());
        assertEquals(1L, store.create("GADGET", 1, null).id());
    }
}
