package com.key.orderservice.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for Order Item operations.
 * Used for transferring order item data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItemDto {

    /**
     * Unique identifier for the order item.
     */
    private Long id;

    /**
     * Order ID this item belongs to.
     */
    private Long orderId;

    /**
     * Product ID.
     */
    @NotNull(message = "Product ID is required")
    private Long productId;

    /**
     * Product name.
     */
    @NotBlank(message = "Product name is required")
    private String productName;

    /**
     * Product price per unit.
     */
    @NotNull(message = "Price is required")
    private Double price;

    /**
     * Quantity of the product.
     */
    @NotNull(message = "Quantity is required")
    @Min(value = 1, message = "Quantity must be at least 1")
    private Integer quantity;

    /**
     * Total price for this order item.
     */
    private Double totalPrice;
}
