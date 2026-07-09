package com.key.orderservice.client;

import com.key.orderservice.config.FeignInternalApiConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@FeignClient(
        name = "payment-service",
        url = "${payment.service.url:http://payment-service:8084}",
        configuration = FeignInternalApiConfig.class
)
public interface PaymentClient {

    @PostMapping("/internal/payments/order/{orderId}/refund")
    void refundByOrderId(@PathVariable("orderId") Long orderId);
}
