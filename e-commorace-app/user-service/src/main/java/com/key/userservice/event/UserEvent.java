package com.key.userservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for user-related operations.
 * Used for publishing user events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (CREATED, UPDATED, DELETED).
     */
    private String eventType;

    /**
     * User ID associated with the event.
     */
    private Long userId;

    /**
     * Username of the user.
     */
    private String username;

    /**
     * Email of the user.
     */
    private String email;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
