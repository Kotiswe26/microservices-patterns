package com.key.orderservice.entity;

/**
 * Enum representing the status of an order.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum OrderStatus {
    /**
     * Order has been created but not yet confirmed.
     */
    PENDING,
    
    /**
     * Order has been confirmed and payment is being processed.
     */
    CONFIRMED,
    
    /**
     * Order is being processed for shipment.
     */
    PROCESSING,
    
    /**
     * Order has been shipped.
     */
    SHIPPED,
    
    /**
     * Order has been delivered to the customer.
     */
    DELIVERED,
    
    /**
     * Order has been cancelled.
     */
    CANCELLED
}
