package com.key.orderservice.security;

import com.key.orderservice.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service("orderAuthorization")
@RequiredArgsConstructor
public class OrderAuthorizationService {

    private final OrderRepository orderRepository;

    public boolean canAccessOrder(Long orderId, String userId) {
        return orderRepository.findById(orderId)
                .map(order -> order.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessOrderByNumber(String orderNumber, String userId) {
        return orderRepository.findByOrderNumber(orderNumber)
                .map(order -> order.getUserId().toString().equals(userId))
                .orElse(false);
    }
}
