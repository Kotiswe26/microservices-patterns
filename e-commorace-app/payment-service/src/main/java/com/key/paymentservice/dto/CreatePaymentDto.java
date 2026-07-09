package com.key.paymentservice.dto;

import com.key.paymentservice.entity.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for creating a new payment.
 * Contains fields required for payment creation.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentDto {

    /**
     * Order ID associated with this payment.
     */
    @NotNull(message = "Order ID is required")
    private Long orderId;

    /**
     * User ID making the payment.
     */
    @NotNull(message = "User ID is required")
    private Long userId;

    /**
     * Payment amount.
     */
    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be greater than 0")
    private Double amount;

    /**
     * Payment method.
     */
    @NotNull(message = "Payment method is required")
    private PaymentMethod paymentMethod;

    /**
     * Currency code.
     */
    private String currency;

    /**
     * Payment description.
     */
    private String description;
}
