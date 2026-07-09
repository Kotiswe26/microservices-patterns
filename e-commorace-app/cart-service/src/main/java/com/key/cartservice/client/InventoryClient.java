package com.key.cartservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;


@FeignClient(name = "inventory-service", url = "${inventory.service.url:http://inventory-service:8086}")
public interface InventoryClient {

    @GetMapping("/api/inventory/products/{id}")
    ProductResponse getProductById(@PathVariable Long id);
}
