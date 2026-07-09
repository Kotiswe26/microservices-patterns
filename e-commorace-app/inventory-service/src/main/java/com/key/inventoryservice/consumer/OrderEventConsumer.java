package com.key.inventoryservice.consumer;

import com.key.inventoryservice.client.OrderClient;
import com.key.inventoryservice.client.OrderItemResponse;
import com.key.inventoryservice.client.OrderResponse;
import com.key.inventoryservice.event.OrderEvent;
import com.key.inventoryservice.event.OrderEventTypes;
import com.key.inventoryservice.idempotency.IdempotencyService;
import com.key.inventoryservice.service.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventConsumer {

    private final InventoryService inventoryService;
    private final OrderClient orderClient;
    private final IdempotencyService idempotencyService;

    @KafkaListener(topics = "order-events", groupId = "inventory-service-order-group")
    public void handleOrderEvent(OrderEvent event) {
        if (!OrderEventTypes.ORDER_CANCELLED.equals(event.getEventType())) {
            return;
        }

        if (idempotencyService.alreadyProcessed(event.getEventId())) {
            log.info("Duplicate ORDER_CANCELLED event {} skipped", event.getEventId());
            return;
        }

        log.info("Releasing stock for cancelled order {}", event.getOrderId());
        OrderResponse order = orderClient.getOrderById(event.getOrderId());
        if (order == null || order.getItems() == null) {
            return;
        }

        for (OrderItemResponse item : order.getItems()) {
            inventoryService.releaseStock(item.getProductId(), item.getQuantity()).join();
        }

        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
        log.info("Stock released for cancelled order {}", event.getOrderId());
    }
}
