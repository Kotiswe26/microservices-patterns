package com.key.orderservice.consumer;

import com.key.orderservice.entity.OrderStatus;
import com.key.orderservice.event.PaymentEvent;
import com.key.orderservice.event.PaymentEventTypes;
import com.key.orderservice.idempotency.IdempotencyService;
import com.key.orderservice.saga.SagaCommandPublisher;
import com.key.orderservice.saga.SagaCompensationService;
import com.key.orderservice.saga.SagaOrchestratorService;
import com.key.orderservice.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Saga orchestrator reply handler (hybrid: orchestrator side).
 * Reacts to payment domain events and drives the next saga steps or compensation.
 * Notification-service consumes the same events separately (choreography side-effect).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventConsumer {

    private final OrderService orderService;
    private final SagaOrchestratorService sagaOrchestratorService;
    private final SagaCompensationService sagaCompensationService;
    private final SagaCommandPublisher sagaCommandPublisher;
    private final IdempotencyService idempotencyService;

    @KafkaListener(topics = "payment-events", groupId = "order-service-orchestrator-group")
    public void handlePaymentEvent(PaymentEvent event) {
        log.info("Payment event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        if (idempotencyService.alreadyProcessed(event.getEventId())) {
            log.info("Duplicate payment event {} skipped", event.getEventId());
            return;
        }

        if (PaymentEventTypes.PAYMENT_COMPLETED.equals(event.getEventType())) {
            orderService.updateOrderStatus(event.getOrderId(), OrderStatus.CONFIRMED).join();
            sagaOrchestratorService.onPaymentCompleted(event.getOrderId());
            sagaCommandPublisher.publishPostPaymentCommands(
                    event.getOrderId(), event.getUserId(), event.getAmount());
        } else if (PaymentEventTypes.PAYMENT_FAILED.equals(event.getEventType())) {
            sagaOrchestratorService.onPaymentFailed(event.getOrderId());
            sagaCompensationService.compensate(event.getOrderId(), "PAYMENT_FAILED", false);
        }

        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
    }
}
