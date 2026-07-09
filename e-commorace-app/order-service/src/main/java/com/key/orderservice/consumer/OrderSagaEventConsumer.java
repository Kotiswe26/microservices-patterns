package com.key.orderservice.consumer;

import com.key.orderservice.event.OrderEvent;
import com.key.orderservice.idempotency.IdempotencyService;
import com.key.orderservice.saga.SagaOrchestratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Hybrid saga: orchestrator compensation ack after stock release (choreography participant:
 * inventory-service releases stock on ORDER_CANCELLED, then this consumer marks saga COMPENSATED).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderSagaEventConsumer {

    private final SagaOrchestratorService sagaOrchestratorService;
    private final IdempotencyService idempotencyService;

    @KafkaListener(
            topics = "${spring.kafka.topic.order-events:order-events}",
            groupId = "order-service-saga-order-group",
            properties = {
                    "spring.json.value.default.type=com.key.orderservice.event.OrderEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleOrderEvent(OrderEvent event) {
        if (!"ORDER_CANCELLED".equals(event.getEventType())) {
            return;
        }

        if (idempotencyService.alreadyProcessed(event.getEventId())) {
            log.info("Duplicate ORDER_CANCELLED event {} skipped", event.getEventId());
            return;
        }

        log.info("Saga compensation completed for cancelled order {}", event.getOrderId());
        sagaOrchestratorService.onCompensationCompleted(event.getOrderId());
        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
    }
}
