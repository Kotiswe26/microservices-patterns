package com.key.paymentservice.controller;

import com.key.paymentservice.dto.CreatePaymentDto;
import com.key.paymentservice.dto.PaymentDto;
import com.key.paymentservice.service.PaymentService;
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
 * Public REST controller exposing payment management endpoints at {@code /api/payments}.
 * Delegates all business logic to {@link PaymentService}, enforces role-based access via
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
 * .... PaymentService async call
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
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    /**
     * Accepts a validated payment creation request, delegates to
     * {@link PaymentService#createPayment}, and wraps the result in HTTP 201 Created.
     *
     * @param createPaymentDto validated request body with order and user details
     * @return a future completing with {@code ResponseEntity<PaymentDto>} status 201
     *
     * <pre>
     * POST /api/payments flow
     * .... Receive @Valid CreatePaymentDto
     * ....   |
     * ....   v
     * .... @PreAuthorize (CUSTOMER/ADMIN, own userId unless ADMIN)
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.createPayment(dto)
     * ....   |
     * ....   v
     * .... thenApply -> ResponseEntity.status(CREATED).body(payment)
     * </pre>
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN') and (hasRole('ADMIN') or #createPaymentDto.userId.toString() == authentication.name)")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<PaymentDto>> createPayment(@Valid @RequestBody CreatePaymentDto createPaymentDto) {
        log.info("REST request to create payment for order ID: {}", createPaymentDto.getOrderId());
        return paymentService.createPayment(createPaymentDto)
            .thenApply(payment -> ResponseEntity.status(HttpStatus.CREATED).body(payment));
    }

    /**
     * Returns a single payment by primary key. Accessible to ADMIN, SUPPORT, or the payment owner.
     *
     * @param id the payment primary key from the path
     * @return a future completing with HTTP 200 and the {@link PaymentDto}
     *
     * <pre>
     * GET /api/payments/{id} flow
     * .... Receive path variable id
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or paymentAuthorization.canAccessPayment)
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.getPaymentById(id)
     * ....   |
     * ....   v
     * .... thenApply(payment -> ResponseEntity.ok(payment))
     * </pre>
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @paymentAuthorization.canAccessPayment(#id, authentication.name)")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<PaymentDto>> getPaymentById(@PathVariable Long id) {
        log.info("REST request to get payment by ID: {}", id);
        return paymentService.getPaymentById(id)
            .thenApply(payment -> ResponseEntity.ok(payment));
    }

    /**
     * Returns a single payment by its transaction ID. Accessible to ADMIN, SUPPORT,
     * or the payment owner.
     *
     * @param transactionId the transaction identifier from the path
     * @return a future completing with HTTP 200 and the {@link PaymentDto}
     *
     * <pre>
     * GET /api/payments/transaction/{transactionId} flow
     * .... Receive path variable transactionId
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or canAccessPaymentByTransactionId)
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.getPaymentByTransactionId(transactionId)
     * ....   |
     * ....   v
     * .... thenApply(payment -> ResponseEntity.ok(payment))
     * </pre>
     */
    @GetMapping("/transaction/{transactionId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @paymentAuthorization.canAccessPaymentByTransactionId(#transactionId, authentication.name)")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<PaymentDto>> getPaymentByTransactionId(@PathVariable String transactionId) {
        log.info("REST request to get payment by transaction ID: {}", transactionId);
        return paymentService.getPaymentByTransactionId(transactionId)
            .thenApply(payment -> ResponseEntity.ok(payment));
    }

    /**
     * Returns all payments for a given order. Accessible to ADMIN, SUPPORT, or authorized
     * users who own the underlying order.
     *
     * @param orderId the order primary key from the path
     * @return a future completing with HTTP 200 and a list of {@link PaymentDto}
     *
     * <pre>
     * GET /api/payments/order/{orderId} flow
     * .... Receive path variable orderId
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or canAccessPaymentsByOrderId)
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.getPaymentsByOrderId(orderId)
     * ....   |
     * ....   v
     * .... thenApply(payments -> ResponseEntity.ok(payments))
     * </pre>
     */
    @GetMapping("/order/{orderId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @paymentAuthorization.canAccessPaymentsByOrderId(#orderId, authentication.name)")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<List<PaymentDto>>> getPaymentsByOrderId(@PathVariable Long orderId) {
        log.info("REST request to get payments for order ID: {}", orderId);
        return paymentService.getPaymentsByOrderId(orderId)
            .thenApply(payments -> ResponseEntity.ok(payments));
    }

    /**
     * Returns all payments for a given user. Accessible to ADMIN, SUPPORT, or the user themselves.
     *
     * @param userId the user primary key from the path
     * @return a future completing with HTTP 200 and a list of {@link PaymentDto}
     *
     * <pre>
     * GET /api/payments/user/{userId} flow
     * .... Receive path variable userId
     * ....   |
     * ....   v
     * .... @PreAuthorize (ADMIN/SUPPORT or own userId)
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.getPaymentsByUserId(userId)
     * ....   |
     * ....   v
     * .... thenApply(payments -> ResponseEntity.ok(payments))
     * </pre>
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<List<PaymentDto>>> getPaymentsByUserId(@PathVariable Long userId) {
        log.info("REST request to get payments for user ID: {}", userId);
        return paymentService.getPaymentsByUserId(userId)
            .thenApply(payments -> ResponseEntity.ok(payments));
    }

    /**
     * Refunds a completed payment by ID. Restricted to ADMIN role.
     *
     * @param id the payment primary key from the path
     * @return a future completing with HTTP 200 and the refunded {@link PaymentDto}
     *
     * <pre>
     * POST /api/payments/{id}/refund flow
     * .... Receive path variable id
     * ....   |
     * ....   v
     * .... @PreAuthorize hasRole('ADMIN')
     * ....   |
     * ....   v
     * .... @RateLimiter("payment-service")
     * ....   |
     * ....   v
     * .... paymentService.refundPayment(id)
     * ....   |
     * ....   v
     * .... thenApply(payment -> ResponseEntity.ok(payment))
     * </pre>
     */
    @PostMapping("/{id}/refund")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "payment-service")
    public CompletableFuture<ResponseEntity<PaymentDto>> refundPayment(@PathVariable Long id) {
        log.info("REST request to refund payment with ID: {}", id);
        return paymentService.refundPayment(id)
            .thenApply(payment -> ResponseEntity.ok(payment));
    }

}
