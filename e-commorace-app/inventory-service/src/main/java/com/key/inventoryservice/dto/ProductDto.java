package com.key.inventoryservice.dto;

import com.key.inventoryservice.entity.ProductStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for Product operations.
 * Used for transferring product data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductDto {

    /**
     * Unique identifier for the product.
     */
    private Long id;

    /**
     * Product SKU.
     */
    private String sku;

    /**
     * Product name.
     */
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
    private Double price;

    /**
     * Available stock quantity.
     */
    private Integer availableQuantity;

    /**
     * Reserved quantity.
     */
    private Integer reservedQuantity;

    /**
     * Total stock quantity.
     */
    private Integer totalQuantity;

    /**
     * Reorder threshold.
     */
    private Integer reorderThreshold;

    /**
     * Product status.
     */
    private ProductStatus status;
}
