package com.ratelimiter.demo.order;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

@Component
public class OrderStore {

    private final ConcurrentHashMap<Long, Order> orders = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final Clock clock;

    public OrderStore(Clock clock) {
        this.clock = clock;
    }

    public Order create(String sku, int quantity, Long clientId) {
        long id = ids.incrementAndGet();
        Order order = new Order(id, sku, quantity, clientId, clock.instant());
        orders.put(id, order);
        return order;
    }

    public Optional<Order> find(long id) {
        return Optional.ofNullable(orders.get(id));
    }

    public List<Order> list() {
        return orders.values().stream()
                .sorted(Comparator.comparingLong(Order::id))
                .toList();
    }

    public void clear() {
        orders.clear();
        ids.set(0);
    }
}
