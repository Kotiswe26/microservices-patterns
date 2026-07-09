package com.key.cartservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for cart-related operations.
 * Used for publishing cart events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (ITEM_ADDED, ITEM_UPDATED, ITEM_REMOVED, CART_CLEARED).
     */
    private String eventType;

    /**
     * Cart ID associated with the event.
     */
    private Long cartId;

    /**
     * User ID associated with the cart.
     */
    private Long userId;

    /**
     * Product ID (if applicable).
     */
    private Long productId;

    /**
     * Quantity of the product.
     */
    private Integer quantity;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
