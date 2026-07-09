package com.key.inventoryservice.producer;

import com.key.inventoryservice.event.InventoryEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Producer service for publishing inventory events to Kafka.
 * Handles event publishing for inventory-related operations.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryEventProducer {

    private final KafkaTemplate<String, InventoryEvent> kafkaTemplate;

    @Value("${spring.kafka.topic.inventory-events:inventory-events}")
    private String inventoryEventsTopic;

    /**
     * Publishes an inventory event to Kafka.
     * 
     * @param event the inventory event to publish
     */
    public void publishInventoryEvent(InventoryEvent event) {
        try {
            log.info("Publishing inventory event: {} for product: {}", event.getEventType(), event.getProductId());
            kafkaTemplate.send(inventoryEventsTopic, event.getProductId().toString(), event);
            log.info("Inventory event published successfully");
        } catch (Exception e) {
            log.error("Failed to publish inventory event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to publish inventory event", e);
        }
    }
}
