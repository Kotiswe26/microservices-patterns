package com.key.orderservice.consumer;

import com.key.orderservice.event.InvoiceEvent;
import com.key.orderservice.idempotency.IdempotencyService;
import com.key.orderservice.saga.SagaCompensationService;
import com.key.orderservice.saga.SagaOrchestratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Saga orchestrator reply handler (hybrid: orchestrator side).
 * Updates saga state from invoice domain events. Notification-service listens separately (choreography).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceEventConsumer {

    private final SagaOrchestratorService sagaOrchestratorService;
    private final SagaCompensationService sagaCompensationService;
    private final IdempotencyService idempotencyService;

    @KafkaListener(
            topics = "invoice-events",
            groupId = "order-service-orchestrator-group",
            properties = {
                    "spring.json.value.default.type=com.key.orderservice.event.InvoiceEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleInvoiceEvent(InvoiceEvent event) {
        log.info("Invoice event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        if (idempotencyService.alreadyProcessed(event.getEventId())) {
            log.info("Duplicate invoice event {} skipped", event.getEventId());
            return;
        }

        if ("INVOICE_CREATED".equals(event.getEventType())) {
            sagaOrchestratorService.onInvoiceCreated(event.getOrderId());
        } else if ("INVOICE_FAILED".equals(event.getEventType())) {
            sagaOrchestratorService.onInvoiceFailed(event.getOrderId());
            sagaCompensationService.compensate(event.getOrderId(), "INVOICE_FAILED", true);
        }

        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
    }
}
