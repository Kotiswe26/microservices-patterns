package com.key.cartservice.repository;

import com.key.cartservice.entity.Cart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository interface for Cart entity.
 * Provides database operations for cart management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {

    /**
     * Finds a cart by user ID.
     * 
     * @param userId the user ID to search for
     * @return Optional containing the cart if found
     */
    Optional<Cart> findByUserId(Long userId);
}
