package com.key.orderservice.repository;

import com.key.orderservice.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository interface for OrderItem entity.
 * Provides database operations for order item management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    /**
     * Finds order items by order ID.
     * 
     * @param orderId the order ID to search for
     * @return List of order items
     */
    List<OrderItem> findByOrderId(Long orderId);
}
