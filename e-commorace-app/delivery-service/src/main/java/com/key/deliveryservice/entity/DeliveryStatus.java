package com.key.deliveryservice.entity;

/**
 * Enum representing the status of a delivery.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum DeliveryStatus {
    /**
     * Delivery is pending.
     */
    PENDING,
    
    /**
     * Delivery has been shipped.
     */
    SHIPPED,
    
    /**
     * Delivery is in transit.
     */
    IN_TRANSIT,
    
    /**
     * Delivery has been delivered.
     */
    DELIVERED,
    
    /**
     * Delivery has been cancelled.
     */
    CANCELLED
}
