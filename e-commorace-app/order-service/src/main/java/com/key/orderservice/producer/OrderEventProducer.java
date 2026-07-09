package com.key.orderservice.producer;

import com.key.orderservice.event.OrderEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Producer service for publishing order events to Kafka.
 * Handles event publishing for order-related operations.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderEventProducer {

    private final KafkaTemplate<String, OrderEvent> kafkaTemplate;

    @Value("${spring.kafka.topic.order-events:order-events}")
    private String orderEventsTopic;

    /**
     * Publishes an order event to Kafka.
     * 
     * @param event the order event to publish
     */
    public void publishOrderEvent(OrderEvent event) {
        try {
            log.info("Publishing order event: {} for order: {}", event.getEventType(), event.getOrderId());
            kafkaTemplate.send(orderEventsTopic, event.getOrderId().toString(), event);
            log.info("Order event published successfully");
        } catch (Exception e) {
            log.error("Failed to publish order event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to publish order event", e);
        }
    }
}
