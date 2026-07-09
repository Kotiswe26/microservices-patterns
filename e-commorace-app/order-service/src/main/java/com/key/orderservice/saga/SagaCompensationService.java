package com.key.orderservice.saga;

import com.key.orderservice.client.PaymentClient;
import com.key.orderservice.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Executes compensating transactions when a distributed order saga fails at payment,
 * invoice, or delivery steps. Optionally refunds payment via {@link PaymentClient} and
 * always cancels the order through {@link OrderService#cancelOrderForCompensation(Long)}.
 * Idempotent: skips work if the saga is already in COMPENSATED status.
 *
 * <pre>
 * compensate overview
 * .... Saga failure event
 * ....   |
 * ....   v
 * .... Already COMPENSATED? -----> return (no-op)
 * ....   |
 * ....   v
 * .... refundPayment? -----> paymentClient.refundByOrderId
 * ....   |
 * ....   v
 * .... orderService.cancelOrderForCompensation
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaCompensationService {

    private final PaymentClient paymentClient;
    private final OrderService orderService;
    private final SagaInstanceRepository sagaInstanceRepository;

    /**
     * Runs saga compensation for the given order: optionally refunds payment, then cancels
     * the order. Skips entirely if a saga record exists and is already COMPENSATED.
     * Payment refund failures are logged but do not block order cancellation.
     *
     * @param orderId the order to compensate
     * @param reason human-readable reason for logging (e.g. INVOICE_FAILED)
     * @param refundPayment when {@code true}, calls payment service to refund by order ID
     *
     * <pre>
     * compensate flow
     * .... Receive orderId, reason, refundPayment
     * ....   |
     * ....   v
     * .... Load saga by orderId
     * ....   |
     * ....   v
     * .... saga != null && status == COMPENSATED? -----> return
     * ....   |
     * ....   v
     * .... refundPayment == true?
     * ....   |
     * ....   +--> yes: try paymentClient.refundByOrderId
     * ....   |         (catch/log on failure)
     * ....   v
     * .... orderService.cancelOrderForCompensation(orderId).join()
     * ....   |
     * ....   v
     * .... Log compensation complete
     * </pre>
     */
    public void compensate(Long orderId, String reason, boolean refundPayment) {
        SagaInstance saga = sagaInstanceRepository.findByOrderId(orderId).orElse(null);
        if (saga != null && SagaOrchestratorService.STATUS_COMPENSATED.equals(saga.getStatus())) {
            log.info("Compensation already completed for order {}", orderId);
            return;
        }

        log.warn("Starting saga compensation for order {} reason={} refundPayment={}", orderId, reason, refundPayment);

        if (refundPayment) {
            try {
                paymentClient.refundByOrderId(orderId);
                log.info("Payment refund completed for order {}", orderId);
            } catch (Exception ex) {
                log.error("Payment refund failed for order {}: {}", orderId, ex.getMessage());
            }
        }

        orderService.cancelOrderForCompensation(orderId).join();
        log.info("Order {} cancelled as part of compensation ({})", orderId, reason);
    }
}
