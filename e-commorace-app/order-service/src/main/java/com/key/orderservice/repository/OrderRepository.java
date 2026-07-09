package com.key.orderservice.repository;

import com.key.orderservice.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Order entity.
 * Provides database operations for order management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * Finds an order by order number.
     * 
     * @param orderNumber the order number to search for
     * @return Optional containing the order if found
     */
    Optional<Order> findByOrderNumber(String orderNumber);

    /**
     * Finds all orders for a specific user.
     * 
     * @param userId the user ID
     * @return List of orders
     */
    List<Order> findByUserId(Long userId);

    /**
     * Finds orders by user ID and status.
     * 
     * @param userId the user ID
     * @param status the order status
     * @return List of orders
     */
    List<Order> findByUserIdAndStatus(Long userId, com.key.orderservice.entity.OrderStatus status);

    @Query("SELECT o FROM Order o LEFT JOIN FETCH o.items WHERE o.id = :id")
    Optional<Order> findByIdWithItems(@Param("id") Long id);

    @Query("SELECT DISTINCT o FROM Order o LEFT JOIN FETCH o.items WHERE o.userId = :userId ORDER BY o.id DESC")
    List<Order> findByUserIdWithItems(@Param("userId") Long userId);
}
