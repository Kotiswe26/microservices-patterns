package com.key.invoiceservice.dto;

import com.key.invoiceservice.entity.InvoiceStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Data Transfer Object for Invoice operations.
 * Used for transferring invoice data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceDto {

    /**
     * Unique identifier for the invoice.
     */
    private Long id;

    /**
     * Unique invoice number.
     */
    private String invoiceNumber;

    /**
     * Order ID associated with this invoice.
     */
    private Long orderId;

    /**
     * User ID associated with this invoice.
     */
    private Long userId;

    /**
     * Invoice amount.
     */
    private Double amount;

    /**
     * Tax amount.
     */
    private Double taxAmount;

    /**
     * Total amount including tax.
     */
    private Double totalAmount;

    /**
     * Invoice status.
     */
    private InvoiceStatus status;

    /**
     * Billing address.
     */
    private String billingAddress;

    /**
     * Billing city.
     */
    private String billingCity;

    /**
     * Billing state.
     */
    private String billingState;

    /**
     * Billing postal code.
     */
    private String billingPostalCode;

    /**
     * Billing country.
     */
    private String billingCountry;

    /**
     * Due date for payment.
     */
    private LocalDateTime dueDate;

    /**
     * Payment date.
     */
    private LocalDateTime paymentDate;
}
