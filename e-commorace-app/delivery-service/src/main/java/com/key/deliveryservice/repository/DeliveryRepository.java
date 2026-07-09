package com.key.deliveryservice.repository;

import com.key.deliveryservice.entity.Delivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Delivery entity.
 * Provides database operations for delivery management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    /**
     * Finds a delivery by tracking number.
     * 
     * @param trackingNumber the tracking number to search for
     * @return Optional containing the delivery if found
     */
    Optional<Delivery> findByTrackingNumber(String trackingNumber);

    /**
     * Finds all deliveries for a specific order.
     * 
     * @param orderId the order ID
     * @return List of deliveries
     */
    List<Delivery> findByOrderId(Long orderId);

    /**
     * Finds all deliveries for a specific user.
     * 
     * @param userId the user ID
     * @return List of deliveries
     */
    List<Delivery> findByUserId(Long userId);
}
