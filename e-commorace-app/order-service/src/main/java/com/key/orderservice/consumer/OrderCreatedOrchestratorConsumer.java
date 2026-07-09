package com.key.orderservice.consumer;

import com.key.orderservice.event.OrderEvent;
import com.key.orderservice.idempotency.IdempotencyService;
import com.key.orderservice.saga.SagaCommandPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Saga orchestrator entry point (hybrid: orchestrator side).
 * Consumes ORDER_CREATED and publishes PROCESS_PAYMENT command — does not rely on
 * payment-service listening to order-events directly (choreography removed for saga steps).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedOrchestratorConsumer {

    private final SagaCommandPublisher sagaCommandPublisher;
    private final IdempotencyService idempotencyService;

    @KafkaListener(
            topics = "${spring.kafka.topic.order-events:order-events}",
            groupId = "order-service-orchestrator-group",
            properties = {
                    "spring.json.value.default.type=com.key.orderservice.event.OrderEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleOrderEvent(OrderEvent event) {
        if (!"ORDER_CREATED".equals(event.getEventType())) {
            return;
        }

        String idempotencyKey = "orch-cmd:" + event.getEventId();
        if (idempotencyService.alreadyProcessed(idempotencyKey)) {
            log.info("Duplicate ORDER_CREATED orchestration {} skipped", event.getEventId());
            return;
        }

        log.info("Orchestrator starting saga for orderId={} — publishing PROCESS_PAYMENT", event.getOrderId());
        sagaCommandPublisher.publishProcessPayment(
                event.getOrderId(),
                event.getUserId(),
                event.getTotalAmount());
        idempotencyService.markProcessed(idempotencyKey, "ORCHESTRATOR_PROCESS_PAYMENT", event.getOrderId());
    }
}
