package com.ratelimiter.demo.order;

import java.time.Instant;

public record Order(long id, String sku, int quantity, Long clientId, Instant createdAt) {
}
