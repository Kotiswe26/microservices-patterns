package com.key.paymentservice.entity;

/**
 * Enum representing the payment method.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum PaymentMethod {
    /**
     * Credit card payment.
     */
    CREDIT_CARD,
    
    /**
     * Debit card payment.
     */
    DEBIT_CARD,
    
    /**
     * PayPal payment.
     */
    PAYPAL,
    
    /**
     * Bank transfer payment.
     */
    BANK_TRANSFER
}
