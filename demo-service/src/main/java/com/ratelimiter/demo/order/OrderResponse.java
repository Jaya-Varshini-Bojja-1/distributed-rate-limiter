package com.ratelimiter.demo.order;

import java.time.Instant;

public record OrderResponse(long id, String sku, int quantity, Long clientId, Instant createdAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.sku(), order.quantity(), order.clientId(), order.createdAt());
    }
}
