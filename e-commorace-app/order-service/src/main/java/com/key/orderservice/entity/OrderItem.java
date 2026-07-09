package com.key.orderservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing an item in an order.
 * Stores product information and quantity for each order item.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "order_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItem {

    /**
     * Primary key for the order item entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The order this item belongs to.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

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
     * Quantity of the product ordered.
     */
    @Column(nullable = false)
    private Integer quantity;

    /**
     * Total price for this order item (price * quantity).
     */
    @Column(nullable = false)
    private Double totalPrice;

    /**
     * Timestamp when the order item was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * JPA lifecycle callback to set creation timestamp before persist.
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        this.totalPrice = this.price * this.quantity;
    }
}
