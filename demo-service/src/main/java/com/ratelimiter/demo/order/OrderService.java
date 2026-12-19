package com.ratelimiter.demo.order;

import java.util.List;

import com.ratelimiter.demo.error.ApiException;
import com.ratelimiter.demo.web.ClientIds;

import org.springframework.stereotype.Service;

@Service
public class OrderService {

    private final OrderStore orderStore;

    public OrderService(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    public OrderResponse create(OrderCreateRequest request, String clientIdHeader) {
        Long clientId = ClientIds.parse(clientIdHeader).orElse(null);
        Order order = orderStore.create(request.sku(), request.quantity(), clientId);
        return OrderResponse.from(order);
    }

    public OrderResponse get(long id) {
        return orderStore.find(id)
                .map(OrderResponse::from)
                .orElseThrow(() -> ApiException.notFound("Order " + id + " was not found."));
    }

    public List<OrderResponse> list() {
        return orderStore.list().stream().map(OrderResponse::from).toList();
    }
}
