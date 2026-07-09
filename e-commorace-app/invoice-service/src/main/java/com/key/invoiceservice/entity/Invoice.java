package com.key.invoiceservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing an invoice in the system.
 * Stores invoice information including order details and billing information.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "invoices")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Invoice {

    /**
     * Primary key for the invoice entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique invoice number.
     */
    @Column(unique = true, nullable = false)
    private String invoiceNumber;

    /**
     * Order ID associated with this invoice.
     */
    @Column(nullable = false)
    private Long orderId;

    /**
     * User ID associated with this invoice.
     */
    @Column(nullable = false)
    private Long userId;

    /**
     * Invoice amount.
     */
    @Column(nullable = false)
    private Double amount;

    /**
     * Tax amount.
     */
    @Column(nullable = false)
    @Builder.Default
    private Double taxAmount = 0.0;

    /**
     * Total amount including tax.
     */
    @Column(nullable = false)
    private Double totalAmount;

    /**
     * Invoice status (DRAFT, ISSUED, PAID, CANCELLED).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private InvoiceStatus status = InvoiceStatus.DRAFT;

    /**
     * Billing address.
     */
    @Column(nullable = false)
    private String billingAddress;

    /**
     * Billing city.
     */
    @Column(nullable = false)
    private String billingCity;

    /**
     * Billing state.
     */
    @Column(nullable = false)
    private String billingState;

    /**
     * Billing postal code.
     */
    @Column(nullable = false)
    private String billingPostalCode;

    /**
     * Billing country.
     */
    @Column(nullable = false)
    private String billingCountry;

    /**
     * Due date for payment.
     */
    private LocalDateTime dueDate;

    /**
     * Payment date.
     */
    private LocalDateTime paymentDate;

    /**
     * Timestamp when the invoice was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the invoice was last updated.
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
