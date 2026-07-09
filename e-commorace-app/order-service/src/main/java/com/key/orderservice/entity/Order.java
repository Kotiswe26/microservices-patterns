package com.key.orderservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Entity representing an order in the system.
 * Stores order information including customer details, items, and status.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "orders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order {

    /**
     * Primary key for the order entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique order number.
     */
    @Column(unique = true, nullable = false)
    private String orderNumber;

    /**
     * User ID who placed the order.
     */
    @Column(nullable = false)
    private Long userId;

    /**
     * Total order amount.
     */
    @Column(nullable = false)
    private Double totalAmount;

    /**
     * Order status (PENDING, CONFIRMED, PROCESSING, SHIPPED, DELIVERED, CANCELLED).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private OrderStatus status = OrderStatus.PENDING;

    /**
     * Shipping address.
     */
    @Column(nullable = false)
    private String shippingAddress;

    /**
     * Shipping city.
     */
    @Column(nullable = false)
    private String shippingCity;

    /**
     * Shipping state.
     */
    @Column(nullable = false)
    private String shippingState;

    /**
     * Shipping postal code.
     */
    @Column(nullable = false)
    private String shippingPostalCode;

    /**
     * Shipping country.
     */
    @Column(nullable = false)
    private String shippingCountry;

    /**
     * Payment ID associated with the order.
     */
    private Long paymentId;

    /**
     * Invoice ID associated with the order.
     */
    private Long invoiceId;

    /**
     * List of order items.
     */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    /**
     * Timestamp when the order was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the order was last updated.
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
