package com.key.paymentservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for order-related operations.
 * Used for publishing order events to Kafka for distributed communication.
 *
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (ORDER_CREATED, ORDER_CONFIRMED, ORDER_SHIPPED, ORDER_DELIVERED, ORDER_CANCELLED).
     */
    private String eventType;

    /**
     * Order ID associated with the event.
     */
    private Long orderId;

    /**
     * Order number.
     */
    private String orderNumber;

    /**
     * User ID associated with the order.
     */
    private Long userId;

    /**
     * Order status.
     */
    private String status;

    /**
     * Total order amount.
     */
    private Double totalAmount;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
