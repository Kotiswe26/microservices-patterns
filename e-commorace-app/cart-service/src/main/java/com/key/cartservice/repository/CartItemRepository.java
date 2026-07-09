package com.key.cartservice.repository;

import com.key.cartservice.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for CartItem entity.
 * Provides database operations for cart item management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    /**
     * Finds cart items by cart ID.
     * 
     * @param cartId the cart ID to search for
     * @return List of cart items
     */
    List<CartItem> findByCartId(Long cartId);

    /**
     * Finds a cart item by cart ID and product ID.
     * 
     * @param cartId the cart ID
     * @param productId the product ID
     * @return Optional containing the cart item if found
     */
    Optional<CartItem> findByCartIdAndProductId(Long cartId, Long productId);

    /**
     * Deletes all cart items for a specific cart.
     * 
     * @param cartId the cart ID
     */
    void deleteByCartId(Long cartId);
}
