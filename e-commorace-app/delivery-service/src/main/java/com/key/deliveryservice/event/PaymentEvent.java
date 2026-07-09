package com.key.deliveryservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event class for payment-related operations.
 * Used for publishing payment events to Kafka for distributed communication.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentEvent {

    /**
     * Unique identifier for the event.
     */
    private String eventId;

    /**
     * Type of event (PAYMENT_INITIATED, PAYMENT_COMPLETED, PAYMENT_FAILED, PAYMENT_REFUNDED).
     */
    private String eventType;

    /**
     * Payment ID associated with the event.
     */
    private Long paymentId;

    /**
     * Transaction ID.
     */
    private String transactionId;

    /**
     * Order ID associated with the payment.
     */
    private Long orderId;

    /**
     * User ID associated with the payment.
     */
    private Long userId;

    /**
     * Payment amount.
     */
    private Double amount;

    /**
     * Payment status.
     */
    private String status;

    /**
     * Timestamp when the event occurred.
     */
    private LocalDateTime timestamp;
}
