package com.key.inventoryservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "order-service", url = "${order.service.url:http://order-service:8083}")
public interface OrderClient {

    @GetMapping("/internal/orders/{id}")
    OrderResponse getOrderById(@PathVariable Long id);
}
