package com.key.userservice.producer;

import com.key.userservice.event.UserEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Producer service for publishing user events to Kafka.
 * Handles event publishing for user-related operations.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserEventProducer {

    private final KafkaTemplate<String, UserEvent> kafkaTemplate;

    @Value("${spring.kafka.topic.user-events:user-events}")
    private String userEventsTopic;

    /**
     * Publishes a user event to Kafka.
     * 
     * @param event the user event to publish
     */
    public void publishUserEvent(UserEvent event) {
        try {
            log.info("Publishing user event: {} for user: {}", event.getEventType(), event.getUserId());
            kafkaTemplate.send(userEventsTopic, event.getUserId().toString(), event);
            log.info("User event published successfully");
        } catch (Exception e) {
            log.error("Failed to publish user event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to publish user event", e);
        }
    }
}
