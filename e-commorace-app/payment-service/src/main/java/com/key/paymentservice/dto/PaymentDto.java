package com.key.paymentservice.dto;

import com.key.paymentservice.entity.PaymentMethod;
import com.key.paymentservice.entity.PaymentStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for Payment operations.
 * Used for transferring payment data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentDto {

    /**
     * Unique identifier for the payment.
     */
    private Long id;

    /**
     * Unique payment transaction ID.
     */
    private String transactionId;

    /**
     * Order ID associated with this payment.
     */
    private Long orderId;

    /**
     * User ID making the payment.
     */
    private Long userId;

    /**
     * Payment amount.
     */
    private Double amount;

    /**
     * Payment method.
     */
    private PaymentMethod paymentMethod;

    /**
     * Payment status.
     */
    private PaymentStatus status;

    /**
     * Currency code.
     */
    private String currency;

    /**
     * Payment description.
     */
    private String description;
}
