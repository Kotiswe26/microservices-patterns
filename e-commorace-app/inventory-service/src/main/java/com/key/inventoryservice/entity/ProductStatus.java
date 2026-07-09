package com.key.inventoryservice.entity;

/**
 * Enum representing the status of a product.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
public enum ProductStatus {
    /**
     * Product is active and available for purchase.
     */
    ACTIVE,
    
    /**
     * Product is inactive and not available for purchase.
     */
    INACTIVE,
    
    /**
     * Product is out of stock.
     */
    OUT_OF_STOCK
}
