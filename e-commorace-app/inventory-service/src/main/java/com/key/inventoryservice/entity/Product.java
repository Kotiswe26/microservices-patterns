package com.key.inventoryservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing a product in inventory.
 * Stores product information and stock levels.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "products")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    /**
     * Primary key for the product entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Product SKU (Stock Keeping Unit).
     */
    @Column(unique = true, nullable = false)
    private String sku;

    /**
     * Product name.
     */
    @Column(nullable = false)
    private String name;

    /**
     * Product description.
     */
    private String description;

    /**
     * Product category.
     */
    private String category;

    /**
     * Product price.
     */
    @Column(nullable = false)
    private Double price;

    /**
     * Available stock quantity.
     */
    @Column(nullable = false)
    private Integer availableQuantity;

    /**
     * Reserved quantity (for orders in progress).
     */
    @Column(nullable = false)
    @Builder.Default
    private Integer reservedQuantity = 0;

    /**
     * Total stock quantity (available + reserved).
     */
    @Column(nullable = false)
    private Integer totalQuantity;

    /**
     * Reorder threshold (minimum stock before reorder).
     */
    @Column(nullable = false)
    @Builder.Default
    private Integer reorderThreshold = 10;

    /**
     * Product status (ACTIVE, INACTIVE, OUT_OF_STOCK).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private ProductStatus status = ProductStatus.ACTIVE;

    /**
     * Timestamp when the product was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the product was last updated.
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
