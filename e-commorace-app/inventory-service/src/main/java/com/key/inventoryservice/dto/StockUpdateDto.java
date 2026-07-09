package com.key.inventoryservice.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for stock updates.
 * Contains fields required for updating product stock.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockUpdateDto {

    /**
     * Product ID.
     */
    @NotNull(message = "Product ID is required")
    private Long productId;

    /**
     * Quantity to add (positive) or remove (negative).
     */
    @NotNull(message = "Quantity is required")
    private Integer quantity;
}
