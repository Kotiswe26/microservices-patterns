package com.key.inventoryservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for inventory-related operations.
 * Used for publishing inventory events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (STOCK_UPDATED, STOCK_RESERVED, STOCK_RELEASED, LOW_STOCK_ALERT).
     */
    private String eventType;

    /**
     * Product ID associated with the event.
     */
    private Long productId;

    /**
     * Product SKU.
     */
    private String sku;

    /**
     * Quantity change.
     */
    private Integer quantity;

    /**
     * Available quantity after change.
     */
    private Integer availableQuantity;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
