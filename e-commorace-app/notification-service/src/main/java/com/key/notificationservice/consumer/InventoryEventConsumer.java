package com.key.notificationservice.consumer;

import com.key.notificationservice.event.InventoryEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "inventory-events",
            groupId = "notification-service-inventory",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.InventoryEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleInventoryEvent(InventoryEvent event) {
        log.info("Inventory event received: type={}, productId={}", event.getEventType(), event.getProductId());
        if ("LOW_STOCK_ALERT".equals(event.getEventType())) {
            notificationService.notifyAdmin(
                    "Low Stock Alert - SKU " + event.getSku(),
                    "Product ID " + event.getProductId() + " is low on stock. Available: " + event.getAvailableQuantity());
        }
    }
}
