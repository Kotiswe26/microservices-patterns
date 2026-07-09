package com.key.orderservice.controller;

import com.key.orderservice.dto.CreateOrderDto;
import com.key.orderservice.dto.OrderDto;
import com.key.orderservice.entity.OrderStatus;
import com.key.orderservice.service.OrderService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Public REST controller exposing order management endpoints at {@code /api/orders}.
 * Delegates all business logic to {@link OrderService}, enforces role-based access via
 * Spring Security {@link PreAuthorize}, and applies Resilience4j rate limiting on every
 * endpoint.
 *
 * <pre>
 * Request handling (typical)
 * .... HTTP request
 * ....   |
 * ....   v
 * .... Security @PreAuthorize check
 * ....   |
 * ....   v
 * .... @RateLimiter admission
 * ....   |
 * ....   v
 * .... OrderService async call
 * ....   |
 * ....   v
 * .... Map result -> ResponseEntity
 * </pre>
 *
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    /**
     * Accepts a validated order creation request, delegates to {@link OrderService#createOrder},
     * and wraps the result in HTTP 201 Created.
     *
     * @param createOrderDto validated request body with user ID and line items
     * @return a future completing with {@code ResponseEntity<OrderDto>} status 201
     *
     * <pre>
     * POST /api/orders flow
     * .... Receive @Valid CreateOrderDto
     * ....   |
     * ....   v
     * .... @PreAuthorize (CUSTOMER/ADMIN, own userId unless ADMIN)
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.createOrder(dto)
     * ....   |
     * ....   v
     * .... thenApply -> ResponseEntity.status(CREATED).body(order)
     * </pre>
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN') and (hasRole('ADMIN') or #createOrderDto.userId.toString() == authentication.name)")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<OrderDto>> createOrder(@Valid @RequestBody CreateOrderDto createOrderDto) {
        log.info("REST request to create order for user ID: {}", createOrderDto.getUserId());
        return orderService.createOrder(createOrderDto)
            .thenApply(order -> ResponseEntity.status(HttpStatus.CREATED).body(order));
    }

    /**
     * Returns all orders in the system. Restricted to ADMIN role.
     *
     * @return a future completing with HTTP 200 and a list of {@link OrderDto}
     *
     * <pre>
     * GET /api/orders flow
     * .... Incoming GET (no body)
     * ....   |
     * ....   v
     * .... @PreAuthorize hasRole('ADMIN')
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.getAllOrders()
     * ....   |
     * ....   v
     * .... thenApply(ResponseEntity::ok)
     * </pre>
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<List<OrderDto>>> getAllOrders() {
        log.info("REST request to get all orders");
        return orderService.getAllOrders()
            .thenApply(ResponseEntity::ok);
    }

    /**
     * Returns a single order by primary key. Accessible to ADMIN, SUPPORT, or the order owner.
     *
     * @param id the order primary key from the path
     * @return a future completing with HTTP 200 and the {@link OrderDto}
     *
     * <pre>
     * GET /api/orders/{id} flow
     * .... Receive path variable id
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or orderAuthorization.canAccessOrder)
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.getOrderById(id)
     * ....   |
     * ....   v
     * .... thenApply(order -> ResponseEntity.ok(order))
     * </pre>
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @orderAuthorization.canAccessOrder(#id, authentication.name)")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<OrderDto>> getOrderById(@PathVariable Long id) {
        log.info("REST request to get order by ID: {}", id);
        return orderService.getOrderById(id)
            .thenApply(order -> ResponseEntity.ok(order));
    }

    /**
     * Returns a single order by its human-readable order number.
     * Accessible to ADMIN, SUPPORT, or the order owner.
     *
     * @param orderNumber the order number from the path
     * @return a future completing with HTTP 200 and the {@link OrderDto}
     *
     * <pre>
     * GET /api/orders/number/{orderNumber} flow
     * .... Receive path variable orderNumber
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or canAccessOrderByNumber)
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.getOrderByOrderNumber(orderNumber)
     * ....   |
     * ....   v
     * .... thenApply(order -> ResponseEntity.ok(order))
     * </pre>
     */
    @GetMapping("/number/{orderNumber}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @orderAuthorization.canAccessOrderByNumber(#orderNumber, authentication.name)")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<OrderDto>> getOrderByOrderNumber(@PathVariable String orderNumber) {
        log.info("REST request to get order by number: {}", orderNumber);
        return orderService.getOrderByOrderNumber(orderNumber)
            .thenApply(order -> ResponseEntity.ok(order));
    }

    /**
     * Returns all orders for a given user. Accessible to ADMIN, SUPPORT, or the user themselves.
     *
     * @param userId the user primary key from the path
     * @return a future completing with HTTP 200 and a list of {@link OrderDto}
     *
     * <pre>
     * GET /api/orders/user/{userId} flow
     * .... Receive path variable userId
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or own userId)
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.getOrdersByUserId(userId)
     * ....   |
     * ....   v
     * .... thenApply(orders -> ResponseEntity.ok(orders))
     * </pre>
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<List<OrderDto>>> getOrdersByUserId(@PathVariable Long userId) {
        log.info("REST request to get orders for user ID: {}", userId);
        return orderService.getOrdersByUserId(userId)
            .thenApply(orders -> ResponseEntity.ok(orders));
    }

    /**
     * Updates an order's status. Restricted to ADMIN role.
     *
     * @param id the order primary key from the path
     * @param status the new status supplied as a query parameter
     * @return a future completing with HTTP 200 and the updated {@link OrderDto}
     *
     * <pre>
     * PUT /api/orders/{id}/status?status=... flow
     * .... Receive id (path) + status (query param)
     * ....   |
     * ....   v
     * .... @PreAuthorize hasRole('ADMIN')
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.updateOrderStatus(id, status)
     * ....   |
     * ....   v
     * .... thenApply(order -> ResponseEntity.ok(order))
     * </pre>
     */
    @PutMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<OrderDto>> updateOrderStatus(
            @PathVariable Long id,
            @RequestParam OrderStatus status) {
        log.info("REST request to update order status for ID: {} to {}", id, status);
        return orderService.updateOrderStatus(id, status)
            .thenApply(order -> ResponseEntity.ok(order));
    }

    /**
     * Cancels an order by ID. Accessible to ADMIN or the order owner (CUSTOMER).
     *
     * @param id the order primary key from the path
     * @return a future completing with HTTP 200 and the cancelled {@link OrderDto}
     *
     * <pre>
     * POST /api/orders/{id}/cancel flow
     * .... Receive path variable id
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/CUSTOMER with canAccessOrder)
     * ....   |
     * ....   v
     * .... @RateLimiter("order-service")
     * ....   |
     * ....   v
     * .... orderService.cancelOrder(id)
     * ....   |
     * ....   v
     * .... thenApply(order -> ResponseEntity.ok(order))
     * </pre>
     */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER') and (hasRole('ADMIN') or @orderAuthorization.canAccessOrder(#id, authentication.name))")
    @RateLimiter(name = "order-service")
    public CompletableFuture<ResponseEntity<OrderDto>> cancelOrder(@PathVariable Long id) {
        log.info("REST request to cancel order with ID: {}", id);
        return orderService.cancelOrder(id)
            .thenApply(order -> ResponseEntity.ok(order));
    }

}
