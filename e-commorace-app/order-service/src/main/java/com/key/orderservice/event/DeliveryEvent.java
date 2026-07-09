package com.key.orderservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for delivery-related operations.
 * Used for publishing delivery events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (DELIVERY_CREATED, DELIVERY_SHIPPED, DELIVERY_IN_TRANSIT, DELIVERY_DELIVERED, DELIVERY_CANCELLED).
     */
    private String eventType;

    /**
     * Delivery ID associated with the event.
     */
    private Long deliveryId;

    /**
     * Tracking number.
     */
    private String trackingNumber;

    /**
     * Order ID associated with the delivery.
     */
    private Long orderId;

    /**
     * User ID associated with the delivery.
     */
    private Long userId;

    /**
     * Delivery status.
     */
    private String status;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
