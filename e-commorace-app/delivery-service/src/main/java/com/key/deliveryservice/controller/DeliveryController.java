package com.key.deliveryservice.controller;

import com.key.deliveryservice.dto.CreateDeliveryDto;
import com.key.deliveryservice.dto.DeliveryDto;
import com.key.deliveryservice.entity.DeliveryStatus;
import com.key.deliveryservice.service.DeliveryService;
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
 * REST controller for delivery operations.
 * Provides endpoints for delivery management with rate limiting.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/delivery")
@RequiredArgsConstructor
public class DeliveryController {

    private final DeliveryService deliveryService;

    /**
     * Handles {@code POST /api/delivery} to create a new delivery record.
     * Validates the request body, restricts access to ADMIN, applies rate limiting,
     * delegates to {@link DeliveryService#createDelivery}, and returns HTTP 201 Created.
     *
     * <pre>
     * POST /api/delivery
     *       |
     *       v
     * @Valid CreateDeliveryDto
     *       |
     *       v
     * @PreAuthorize (ADMIN only)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.createDelivery()
     *       |
     *       v
     * thenApply .... ResponseEntity.status(CREATED).body(delivery)
     * </pre>
     *
     * @param createDeliveryDto the validated delivery creation payload
     * @return a future that resolves to HTTP 201 with the created {@link DeliveryDto}
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<DeliveryDto>> createDelivery(@Valid @RequestBody CreateDeliveryDto createDeliveryDto) {
        log.info("REST request to create delivery for order ID: {}", createDeliveryDto.getOrderId());
        return deliveryService.createDelivery(createDeliveryDto)
            .thenApply(delivery -> ResponseEntity.status(HttpStatus.CREATED).body(delivery));
    }

    /**
     * Handles {@code GET /api/delivery/{id}} to retrieve a single delivery by primary key.
     * Enforces authorization, applies rate limiting, delegates to the service layer,
     * and returns HTTP 200 OK with the delivery body.
     *
     * <pre>
     * GET /api/delivery/{id}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.getDeliveryById(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(delivery)
     * </pre>
     *
     * @param id the delivery primary key from the path
     * @return a future that resolves to HTTP 200 with the {@link DeliveryDto}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @deliveryAuthorization.canAccessDelivery(#id, authentication.name)")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<DeliveryDto>> getDeliveryById(@PathVariable Long id) {
        log.info("REST request to get delivery by ID: {}", id);
        return deliveryService.getDeliveryById(id)
            .thenApply(delivery -> ResponseEntity.ok(delivery));
    }

    /**
     * Handles {@code GET /api/delivery/tracking/{trackingNumber}} to retrieve a delivery
     * by its tracking number. Enforces authorization, applies rate limiting,
     * delegates to the service layer, and returns HTTP 200 OK.
     *
     * <pre>
     * GET /api/delivery/tracking/{trackingNumber}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.getDeliveryByTrackingNumber(trackingNumber)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(delivery)
     * </pre>
     *
     * @param trackingNumber the tracking number from the path
     * @return a future that resolves to HTTP 200 with the {@link DeliveryDto}
     */
    @GetMapping("/tracking/{trackingNumber}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @deliveryAuthorization.canAccessDeliveryByTrackingNumber(#trackingNumber, authentication.name)")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<DeliveryDto>> getDeliveryByTrackingNumber(@PathVariable String trackingNumber) {
        log.info("REST request to get delivery by tracking number: {}", trackingNumber);
        return deliveryService.getDeliveryByTrackingNumber(trackingNumber)
            .thenApply(delivery -> ResponseEntity.ok(delivery));
    }

    /**
     * Handles {@code GET /api/delivery/order/{orderId}} to list all deliveries for an order.
     * Enforces authorization, applies rate limiting, delegates to the service layer,
     * and returns HTTP 200 OK with the delivery list.
     *
     * <pre>
     * GET /api/delivery/order/{orderId}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or order owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.getDeliveriesByOrderId(orderId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(deliveries)
     * </pre>
     *
     * @param orderId the order ID from the path
     * @return a future that resolves to HTTP 200 with a list of {@link DeliveryDto}
     */
    @GetMapping("/order/{orderId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @deliveryAuthorization.canAccessDeliveriesByOrderId(#orderId, authentication.name)")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<List<DeliveryDto>>> getDeliveriesByOrderId(@PathVariable Long orderId) {
        log.info("REST request to get deliveries for order ID: {}", orderId);
        return deliveryService.getDeliveriesByOrderId(orderId)
            .thenApply(deliveries -> ResponseEntity.ok(deliveries));
    }

    /**
     * Handles {@code GET /api/delivery/user/{userId}} to list all deliveries for a user.
     * Enforces authorization (ADMIN, SUPPORT, or the user themselves), applies rate limiting,
     * delegates to the service layer, and returns HTTP 200 OK.
     *
     * <pre>
     * GET /api/delivery/user/{userId}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or self)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.getDeliveriesByUserId(userId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(deliveries)
     * </pre>
     *
     * @param userId the user ID from the path
     * @return a future that resolves to HTTP 200 with a list of {@link DeliveryDto}
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<List<DeliveryDto>>> getDeliveriesByUserId(@PathVariable Long userId) {
        log.info("REST request to get deliveries for user ID: {}", userId);
        return deliveryService.getDeliveriesByUserId(userId)
            .thenApply(deliveries -> ResponseEntity.ok(deliveries));
    }

    /**
     * Handles {@code PUT /api/delivery/{id}/status} to update a delivery's status.
     * Restricted to ADMIN role, rate-limited, reads the new status from a query parameter,
     * delegates to {@link DeliveryService#updateDeliveryStatus}, and returns HTTP 200 OK.
     *
     * <pre>
     * PUT /api/delivery/{id}/status?status=...
     *       |
     *       v
     * @PreAuthorize (ADMIN only)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * deliveryService.updateDeliveryStatus(id, status)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(delivery)
     * </pre>
     *
     * @param id the delivery ID from the path
     * @param status the new {@link DeliveryStatus} from the query parameter
     * @return a future that resolves to HTTP 200 with the updated {@link DeliveryDto}
     */
    @PutMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "delivery-service")
    public CompletableFuture<ResponseEntity<DeliveryDto>> updateDeliveryStatus(
            @PathVariable Long id,
            @RequestParam DeliveryStatus status) {
        log.info("REST request to update delivery status for ID: {} to {}", id, status);
        return deliveryService.updateDeliveryStatus(id, status)
            .thenApply(delivery -> ResponseEntity.ok(delivery));
    }

}
