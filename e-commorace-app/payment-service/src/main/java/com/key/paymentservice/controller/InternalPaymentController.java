package com.key.paymentservice.controller;

import com.key.paymentservice.dto.PaymentDto;
import com.key.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;

/**
 * Cluster-internal REST controller for payment operations invoked during saga compensation.
 * Mounted at {@code /internal/payments} and intended for service-to-service calls only —
 * not exposed through the API Gateway; reachable via Kubernetes network policy within the cluster.
 *
 * <pre>
 * Internal refund path
 * .... Order service (SagaCompensationService)
 * ....   |
 * ....   v
 * .... POST /internal/payments/order/{orderId}/refund
 * ....   |
 * ....   v
 * .... PaymentService.refundPaymentByOrderId
 * ....   |
 * ....   v
 * .... 200 + PaymentDto or 204 No Content
 * </pre>
 */
@RestController
@RequestMapping("/internal/payments")
@RequiredArgsConstructor
public class InternalPaymentController {

    private final PaymentService paymentService;

    /**
     * Refunds the completed payment for an order as part of saga compensation. Delegates to
     * {@link PaymentService#refundPaymentByOrderId(Long)}, which is idempotent. Returns HTTP
     * 200 with the refunded {@link PaymentDto} when a refund was performed or already existed;
     * returns HTTP 204 No Content when there is no completed payment to refund.
     *
     * @param orderId the order whose payment should be refunded
     * @return a future completing with HTTP 200 and the payment DTO, or HTTP 204 if nothing to refund
     *
     * <pre>
     * POST /internal/payments/order/{orderId}/refund flow
     * .... Receive path variable orderId
     * ....   |
     * ....   v
     * .... paymentService.refundPaymentByOrderId(orderId)
     * ....   |
     * ....   v
     * .... dto != null?
     * ....   |
     * ....   +--> yes: ResponseEntity.ok(dto)
     * ....   |
     * ....   v (no)
     * .... ResponseEntity.noContent().build()
     * </pre>
     */
    @PostMapping("/order/{orderId}/refund")
    public CompletableFuture<ResponseEntity<PaymentDto>> refundByOrderId(@PathVariable Long orderId) {
        return paymentService.refundPaymentByOrderId(orderId)
                .thenApply(dto -> dto != null ? ResponseEntity.ok(dto) : ResponseEntity.noContent().build());
    }
}
