package com.key.inventoryservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for creating a new product.
 * Contains fields required for product creation.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateProductDto {

    /**
     * Product SKU.
     */
    @NotBlank(message = "SKU is required")
    private String sku;

    /**
     * Product name.
     */
    @NotBlank(message = "Product name is required")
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
    @NotNull(message = "Price is required")
    @DecimalMin(value = "0.01", message = "Price must be greater than 0")
    private Double price;

    /**
     * Initial stock quantity.
     */
    @NotNull(message = "Quantity is required")
    @Min(value = 0, message = "Quantity cannot be negative")
    private Integer quantity;

    /**
     * Reorder threshold.
     */
    private Integer reorderThreshold;
}
