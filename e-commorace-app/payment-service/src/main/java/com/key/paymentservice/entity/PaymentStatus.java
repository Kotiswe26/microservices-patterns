package com.key.paymentservice.entity;

/**
 * Enum representing the status of a payment.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum PaymentStatus {
    /**
     * Payment is pending processing.
     */
    PENDING,
    
    /**
     * Payment has been completed successfully.
     */
    COMPLETED,
    
    /**
     * Payment has failed.
     */
    FAILED,
    
    /**
     * Payment has been refunded.
     */
    REFUNDED
}
