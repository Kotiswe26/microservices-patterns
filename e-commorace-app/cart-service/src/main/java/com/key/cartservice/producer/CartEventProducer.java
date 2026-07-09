package com.key.cartservice.producer;

import com.key.cartservice.event.CartEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Producer service for publishing cart events to Kafka.
 * Handles event publishing for cart-related operations.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartEventProducer {

    private final KafkaTemplate<String, CartEvent> kafkaTemplate;

    @Value("${spring.kafka.topic.cart-events:cart-events}")
    private String cartEventsTopic;

    /**
     * Publishes a cart event to Kafka.
     * 
     * @param event the cart event to publish
     */
    public void publishCartEvent(CartEvent event) {
        try {
            log.info("Publishing cart event: {} for cart: {}", event.getEventType(), event.getCartId());
            kafkaTemplate.send(cartEventsTopic, event.getCartId().toString(), event);
            log.info("Cart event published successfully");
        } catch (Exception e) {
            log.error("Failed to publish cart event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to publish cart event", e);
        }
    }
}
