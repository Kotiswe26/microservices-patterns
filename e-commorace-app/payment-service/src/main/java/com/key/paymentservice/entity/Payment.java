package com.key.paymentservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing a payment in the system.
 * Stores payment information including amount, method, and status.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "payments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Payment {

    /**
     * Primary key for the payment entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique payment transaction ID.
     */
    @Column(unique = true, nullable = false)
    private String transactionId;

    /**
     * Order ID associated with this payment.
     */
    @Column(nullable = false)
    private Long orderId;

    /**
     * User ID making the payment.
     */
    @Column(nullable = false)
    private Long userId;

    /**
     * Payment amount.
     */
    @Column(nullable = false)
    private Double amount;

    /**
     * Payment method (CREDIT_CARD, DEBIT_CARD, PAYPAL, BANK_TRANSFER).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMethod paymentMethod;

    /**
     * Payment status (PENDING, COMPLETED, FAILED, REFUNDED).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private PaymentStatus status = PaymentStatus.PENDING;

    /**
     * Currency code (e.g., USD, EUR).
     */
    @Column(nullable = false)
    @Builder.Default
    private String currency = "USD";

    /**
     * Payment description.
     */
    private String description;

    /**
     * Timestamp when the payment was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the payment was last updated.
     */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * JPA lifecycle callback to set creation timestamp before persist.
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    /**
     * JPA lifecycle callback to update timestamp before update.
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
