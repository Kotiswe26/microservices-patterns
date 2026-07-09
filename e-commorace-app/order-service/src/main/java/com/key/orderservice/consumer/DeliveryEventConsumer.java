package com.key.orderservice.consumer;

import com.key.orderservice.entity.OrderStatus;
import com.key.orderservice.event.DeliveryEvent;
import com.key.orderservice.idempotency.IdempotencyService;
import com.key.orderservice.saga.SagaCompensationService;
import com.key.orderservice.saga.SagaOrchestratorService;
import com.key.orderservice.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Saga orchestrator reply handler (hybrid: orchestrator side) for DELIVERY_CREATED/FAILED.
 * Also updates order status on SHIPPED/DELIVERED. Notification-service listens separately (choreography).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryEventConsumer {

    private final OrderService orderService;
    private final SagaOrchestratorService sagaOrchestratorService;
    private final SagaCompensationService sagaCompensationService;
    private final IdempotencyService idempotencyService;

    @KafkaListener(
            topics = "delivery-events",
            groupId = "order-service-orchestrator-group",
            properties = {
                    "spring.json.value.default.type=com.key.orderservice.event.DeliveryEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleDeliveryEvent(DeliveryEvent event) {
        log.info("Delivery event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        if (idempotencyService.alreadyProcessed(event.getEventId())) {
            log.info("Duplicate delivery event {} skipped", event.getEventId());
            return;
        }

        if ("DELIVERY_CREATED".equals(event.getEventType())) {
            sagaOrchestratorService.onDeliveryCreated(event.getOrderId());
        } else if ("DELIVERY_FAILED".equals(event.getEventType())) {
            sagaOrchestratorService.onDeliveryFailed(event.getOrderId());
            sagaCompensationService.compensate(event.getOrderId(), "DELIVERY_FAILED", true);
        } else if (DeliveryEventTypes.DELIVERY_SHIPPED.equals(event.getEventType())) {
            orderService.updateOrderStatus(event.getOrderId(), OrderStatus.SHIPPED).join();
        } else if (DeliveryEventTypes.DELIVERY_DELIVERED.equals(event.getEventType())) {
            orderService.updateOrderStatus(event.getOrderId(), OrderStatus.DELIVERED).join();
        }

        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
    }
}
