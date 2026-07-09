package com.key.orderservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "inventory-service", url = "${inventory.service.url:http://inventory-service:8086}")
public interface InventoryClient {
    @GetMapping("/api/inventory/products/{id}")
    ProductResponse getProductById(@PathVariable Long id);
    @PostMapping("/api/inventory/stock/{productId}/reserve")
    ProductResponse reserveStock(@PathVariable Long productId, @RequestParam Integer quantity);
}
