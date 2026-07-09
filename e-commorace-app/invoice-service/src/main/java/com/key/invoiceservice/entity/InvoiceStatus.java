package com.key.invoiceservice.entity;

/**
 * Enum representing the status of an invoice.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum InvoiceStatus {
    /**
     * Invoice is in draft state.
     */
    DRAFT,
    
    /**
     * Invoice has been issued.
     */
    ISSUED,
    
    /**
     * Invoice has been paid.
     */
    PAID,
    
    /**
     * Invoice has been cancelled.
     */
    CANCELLED
}
