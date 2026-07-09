package com.key.invoiceservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Data Transfer Object for creating a new invoice.
 * Contains fields required for invoice creation.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateInvoiceDto {

    /**
     * Order ID associated with this invoice.
     */
    @NotNull(message = "Order ID is required")
    private Long orderId;

    /**
     * User ID associated with this invoice.
     */
    @NotNull(message = "User ID is required")
    private Long userId;

    /**
     * Invoice amount.
     */
    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be greater than 0")
    private Double amount;

    /**
     * Tax amount.
     */
    private Double taxAmount;

    /**
     * Billing address.
     */
    @NotBlank(message = "Billing address is required")
    private String billingAddress;

    /**
     * Billing city.
     */
    @NotBlank(message = "Billing city is required")
    private String billingCity;

    /**
     * Billing state.
     */
    @NotBlank(message = "Billing state is required")
    private String billingState;

    /**
     * Billing postal code.
     */
    @NotBlank(message = "Billing postal code is required")
    private String billingPostalCode;

    /**
     * Billing country.
     */
    @NotBlank(message = "Billing country is required")
    private String billingCountry;

    /**
     * Due date for payment.
     */
    private LocalDateTime dueDate;
}
