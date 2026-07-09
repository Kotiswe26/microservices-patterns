package com.key.inventoryservice.repository;

import com.key.inventoryservice.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Product entity.
 * Provides database operations for product management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * Finds a product by SKU.
     * 
     * @param sku the SKU to search for
     * @return Optional containing the product if found
     */
    Optional<Product> findBySku(String sku);

    /**
     * Finds products by category.
     * 
     * @param category the category to search for
     * @return List of products
     */
    List<Product> findByCategory(String category);

    /**
     * Finds products with low stock (available quantity below reorder threshold).
     * 
     * @param reorderThreshold the reorder threshold
     * @return List of products with low stock
     */
    @Query("SELECT p FROM Product p WHERE p.availableQuantity < p.reorderThreshold")
    List<Product> findLowStockProducts();
}
