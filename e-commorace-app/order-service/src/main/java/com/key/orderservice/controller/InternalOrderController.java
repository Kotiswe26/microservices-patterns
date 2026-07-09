package com.key.orderservice.controller;

import com.key.orderservice.dto.OrderDto;
import com.key.orderservice.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;

/**
 * Cluster-internal REST controller for order lookups used during saga compensation
 * (e.g. inventory stock release). Mounted at {@code /internal/orders} and intended
 * for service-to-service calls only — not exposed through the API Gateway; reachable
 * via Kubernetes network policy within the cluster.
 *
 * <pre>
 * Internal call path
 * .... Peer service (e.g. inventory)
 * ....   |
 * ....   v
 * .... GET /internal/orders/{id}
 * ....   |
 * ....   v
 * .... OrderService.getOrderById (with items)
 * ....   |
 * ....   v
 * .... ResponseEntity 200 + OrderDto
 * </pre>
 */
@RestController
@RequestMapping("/internal/orders")
@RequiredArgsConstructor
public class InternalOrderController {

    private final OrderService orderService;

    /**
     * Returns an order with its line items for internal saga/compensation workflows.
     * Delegates to {@link OrderService#getOrderById(Long)}, which loads items eagerly.
     *
     * @param id the order primary key
     * @return a future completing with HTTP 200 and the full {@link OrderDto}
     *
     * <pre>
     * GET /internal/orders/{id} flow
     * .... Receive path variable id
     * ....   |
     * ....   v
     * .... orderService.getOrderById(id)
     * ....   |
     * ....   v
     * .... thenApply(ResponseEntity::ok)
     * ....   |
     * ....   v
     * .... Return CompletableFuture to caller
     * </pre>
     */
    @GetMapping("/{id}")
    public CompletableFuture<ResponseEntity<OrderDto>> getOrderWithItems(@PathVariable Long id) {
        return orderService.getOrderById(id).thenApply(ResponseEntity::ok);
    }
}
