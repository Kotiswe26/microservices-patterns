package com.key.deliveryservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing a delivery in the system.
 * Stores delivery information including shipping details and tracking status.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "deliveries")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Delivery {

    /**
     * Primary key for the delivery entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique tracking number.
     */
    @Column(unique = true, nullable = false)
    private String trackingNumber;

    /**
     * Order ID associated with this delivery.
     */
    @Column(nullable = false)
    private Long orderId;

    /**
     * User ID associated with this delivery.
     */
    @Column(nullable = false)
    private Long userId;

    /**
     * Delivery address.
     */
    @Column(nullable = false)
    private String deliveryAddress;

    /**
     * Delivery city.
     */
    @Column(nullable = false)
    private String deliveryCity;

    /**
     * Delivery state.
     */
    @Column(nullable = false)
    private String deliveryState;

    /**
     * Delivery postal code.
     */
    @Column(nullable = false)
    private String deliveryPostalCode;

    /**
     * Delivery country.
     */
    @Column(nullable = false)
    private String deliveryCountry;

    /**
     * Delivery status (PENDING, SHIPPED, IN_TRANSIT, DELIVERED, CANCELLED).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private DeliveryStatus status = DeliveryStatus.PENDING;

    /**
     * Estimated delivery date.
     */
    private LocalDateTime estimatedDeliveryDate;

    /**
     * Actual delivery date.
     */
    private LocalDateTime actualDeliveryDate;

    /**
     * Carrier name.
     */
    private String carrier;

    /**
     * Tracking URL.
     */
    private String trackingUrl;

    /**
     * Timestamp when the delivery was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the delivery was last updated.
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
