package com.key.cartservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing an item in a shopping cart.
 * Stores product information and quantity for each cart item.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "cart_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartItem {

    /**
     * Primary key for the cart item entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The cart this item belongs to.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", nullable = false)
    private Cart cart;

    /**
     * Product ID.
     */
    @Column(nullable = false)
    private Long productId;

    /**
     * Product name.
     */
    @Column(nullable = false)
    private String productName;

    /**
     * Product price per unit.
     */
    @Column(nullable = false)
    private Double price;

    /**
     * Quantity of the product in the cart.
     */
    @Column(nullable = false)
    private Integer quantity;

    /**
     * Total price for this cart item (price * quantity).
     */
    @Column(nullable = false)
    private Double totalPrice;

    /**
     * Timestamp when the cart item was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the cart item was last updated.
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
        updateTotalPrice();
    }

    /**
     * JPA lifecycle callback to update timestamp before update.
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
        updateTotalPrice();
    }

    /**
     * Updates the total price based on price and quantity.
     */
    private void updateTotalPrice() {
        this.totalPrice = this.price * this.quantity;
    }
}
