package com.key.invoiceservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for invoice-related operations.
 * Used for publishing invoice events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (INVOICE_CREATED, INVOICE_ISSUED, INVOICE_PAID, INVOICE_CANCELLED).
     */
    private String eventType;

    /**
     * Invoice ID associated with the event.
     */
    private Long invoiceId;

    /**
     * Invoice number.
     */
    private String invoiceNumber;

    /**
     * Order ID associated with the invoice.
     */
    private Long orderId;

    /**
     * User ID associated with the invoice.
     */
    private Long userId;

    /**
     * Invoice amount.
     */
    private Double amount;

    /**
     * Invoice status.
     */
    private String status;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
