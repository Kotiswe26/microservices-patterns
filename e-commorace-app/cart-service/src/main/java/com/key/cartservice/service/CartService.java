package com.key.cartservice.service;

import com.key.cartservice.client.InventoryClient;
import com.key.cartservice.client.ProductResponse;
import com.key.cartservice.dto.CartDto;
import com.key.cartservice.dto.CartItemDto;
import com.key.cartservice.entity.Cart;
import com.key.cartservice.entity.CartItem;
import com.key.cartservice.event.CartEvent;
import com.key.cartservice.exception.ResourceNotFoundException;
import com.key.cartservice.mapper.CartMapper;
import com.key.cartservice.producer.CartEventProducer;
import com.key.cartservice.repository.CartItemRepository;
import com.key.cartservice.repository.CartRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Service class for cart operations.
 * Implements business logic for cart management with resilience patterns.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartService {

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final CartMapper cartMapper;
    private final CartEventProducer cartEventProducer;
    private final InventoryClient inventoryClient;

    /**
     * Retrieves the shopping cart for the given user. If no cart exists yet, a new
     * empty cart is created and persisted before returning the result.
     *
     * <pre>
     * getCartByUserId(userId)
     *       |
     *       v
     * Log fetch request .... userId
     *       |
     *       v
     * cartRepository.findByUserId(userId)
     *       |
     *       +---- found? ---- yes ----> use existing Cart
     *       |
     *       no
     *       |
     *       v
     * createNewCart(userId) .... persist new Cart
     *       |
     *       v
     * cartMapper.toDto(cart)
     *       |
     *       v
     * CompletableFuture.completedFuture(CartDto)
     * </pre>
     *
     * @param userId the user ID whose cart should be fetched or created
     * @return a completed future containing the user's cart as a {@link CartDto}
     */
    @Transactional
    public CompletableFuture<CartDto> getCartByUserId(Long userId) {
        log.info("Fetching cart for user ID: {}", userId);
        Cart cart = cartRepository.findByUserId(userId)
            .orElseGet(() -> createNewCart(userId));
        return CompletableFuture.completedFuture(cartMapper.toDto(cart));
    }

    /**
     * Resilience4j fallback invoked when {@link #getCartByUserId(Long)} fails due to
     * circuit breaker, timeout, or other configured fault-tolerance triggers. Logs the
     * error and returns a completed future with a {@code null} cart payload.
     *
     * <pre>
     * getCartByUserId fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param userId the user ID that was being queried when the failure occurred
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of cart data
     */
    public CompletableFuture<CartDto> getCartFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for get cart: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Creates and persists a new empty cart for the specified user with zero total price
     * and zero total items.
     *
     * <pre>
     * createNewCart(userId)
     *       |
     *       v
     * Log creation .... userId
     *       |
     *       v
     * Build Cart .... userId, totalPrice=0.0, totalItems=0
     *       |
     *       v
     * cartRepository.save(cart)
     *       |
     *       v
     * return persisted Cart
     * </pre>
     *
     * @param userId the user ID to associate with the new cart
     * @return the newly saved {@link Cart} entity
     */
    private Cart createNewCart(Long userId) {
        log.info("Creating new cart for user ID: {}", userId);
        Cart cart = Cart.builder()
            .userId(userId)
            .totalPrice(0.0)
            .totalItems(0)
            .build();
        return cartRepository.save(cart);
    }

    /**
     * Adds a product to the user's cart after validating product existence and stock
     * availability via the inventory service. Merges quantity if the product is already
     * in the cart, recalculates totals, publishes an {@code ITEM_ADDED} event, and evicts
     * the cart cache entry for the user.
     *
     * <pre>
     * addItemToCart(userId, itemDto)
     *       |
     *       v
     * inventoryClient.getProductById(productId)
     *       |
     *       +---- null? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * Check availableQuantity >= requested quantity
     *       |
     *       +---- insufficient? ---- yes ----> throw IllegalArgumentException
     *       |
     *       v
     * Find or create Cart for userId
     *       |
     *       v
     * findByCartIdAndProductId(cartId, productId)
     *       |
     *       +---- exists? ---- yes ----> increment quantity, save item
     *       |
     *       no
     *       |
     *       v
     * cartMapper.toEntity .... save new CartItem
     *       |
     *       v
     * updateCartTotals(cart)
     *       |
     *       v
     * Build & publish CartEvent .... ITEM_ADDED
     *       |
     *       v
     * return CompletableFuture(CartDto)
     * </pre>
     *
     * @param userId the user ID whose cart receives the item
     * @param itemDto the product ID and quantity to add
     * @return a completed future containing the updated cart as a {@link CartDto}
     * @throws ResourceNotFoundException if the product does not exist in inventory
     * @throws IllegalArgumentException if requested quantity exceeds available stock
     */
    @Transactional
    @CacheEvict(value = "cart-cache", key = "#userId")
    public CompletableFuture<CartDto> addItemToCart(Long userId, CartItemDto itemDto) {
        ProductResponse product = inventoryClient.getProductById(itemDto.getProductId());
        if (product == null) {
            throw new ResourceNotFoundException("Product not found with ID: " + itemDto.getProductId());
        }
        if (product.getAvailableQuantity() < itemDto.getQuantity()) {
            throw new IllegalArgumentException("Insufficient stock. Available: " + product.getAvailableQuantity());
        }
        log.info("Adding item to cart for user ID: {}, product ID: {}", userId, itemDto.getProductId());
        Cart cart = cartRepository.findByUserId(userId)
            .orElseGet(() -> createNewCart(userId));
        
        CartItem existingItem = cartItemRepository.findByCartIdAndProductId(cart.getId(), itemDto.getProductId())
            .orElse(null);
        
        if (existingItem != null) {
            existingItem.setQuantity(existingItem.getQuantity() + itemDto.getQuantity());
            cartItemRepository.save(existingItem);
        } else {
            CartItem newItem = cartMapper.toEntity(itemDto, cart);
            cartItemRepository.save(newItem);
        }
        
        updateCartTotals(cart);
        
        // Publish cart event
        CartEvent event = CartEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("ITEM_ADDED")
            .cartId(cart.getId())
            .userId(userId)
            .productId(itemDto.getProductId())
            .quantity(itemDto.getQuantity())
            .timestamp(LocalDateTime.now())
            .build();
        cartEventProducer.publishCartEvent(event);
        
        log.info("Item added to cart successfully");
        return CompletableFuture.completedFuture(cartMapper.toDto(cart));
    }

    /**
     * Resilience4j fallback invoked when {@link #addItemToCart(Long, CartItemDto)} fails.
     * Logs the error and returns a completed future with a {@code null} cart payload.
     *
     * <pre>
     * addItemToCart fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param userId the user ID whose cart was being updated
     * @param itemDto the cart item that failed to be added
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of cart data
     */
    public CompletableFuture<CartDto> addItemFallback(Long userId, CartItemDto itemDto, Exception exception) {
        log.error("Fallback triggered for add item: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Updates the quantity of an existing cart line item for the given user and product.
     * Recalculates cart totals, publishes an {@code ITEM_UPDATED} event, and evicts the
     * cart cache entry for the user.
     *
     * <pre>
     * updateCartItem(userId, productId, quantity)
     *       |
     *       v
     * cartRepository.findByUserId(userId)
     *       |
     *       +---- not found? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * findByCartIdAndProductId(cartId, productId)
     *       |
     *       +---- not found? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * item.setQuantity(quantity) .... save item
     *       |
     *       v
     * updateCartTotals(cart)
     *       |
     *       v
     * Build & publish CartEvent .... ITEM_UPDATED
     *       |
     *       v
     * return CompletableFuture(CartDto)
     * </pre>
     *
     * @param userId the user ID whose cart contains the item
     * @param productId the product ID of the line item to update
     * @param quantity the new quantity to set on the line item
     * @return a completed future containing the updated cart as a {@link CartDto}
     * @throws ResourceNotFoundException if the cart or cart item does not exist
     */
    @Transactional
    @CacheEvict(value = "cart-cache", key = "#userId")
    public CompletableFuture<CartDto> updateCartItem(Long userId, Long productId, Integer quantity) {
        log.info("Updating item in cart for user ID: {}, product ID: {}, quantity: {}", userId, productId, quantity);
        Cart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user ID: " + userId));
        
        CartItem item = cartItemRepository.findByCartIdAndProductId(cart.getId(), productId)
            .orElseThrow(() -> new ResourceNotFoundException("Item not found in cart"));
        
        item.setQuantity(quantity);
        cartItemRepository.save(item);
        updateCartTotals(cart);
        
        // Publish cart event
        CartEvent event = CartEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("ITEM_UPDATED")
            .cartId(cart.getId())
            .userId(userId)
            .productId(productId)
            .quantity(quantity)
            .timestamp(LocalDateTime.now())
            .build();
        cartEventProducer.publishCartEvent(event);
        
        log.info("Item updated in cart successfully");
        return CompletableFuture.completedFuture(cartMapper.toDto(cart));
    }

    /**
     * Resilience4j fallback invoked when {@link #updateCartItem(Long, Long, Integer)} fails.
     * Logs the error and returns a completed future with a {@code null} cart payload.
     *
     * <pre>
     * updateCartItem fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param userId the user ID whose cart was being updated
     * @param productId the product ID of the item that failed to update
     * @param quantity the quantity that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of cart data
     */
    public CompletableFuture<CartDto> updateItemFallback(Long userId, Long productId, Integer quantity, Exception exception) {
        log.error("Fallback triggered for update item: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Removes a product line item from the user's cart, recalculates totals, publishes
     * an {@code ITEM_REMOVED} event, and evicts the cart cache entry for the user.
     *
     * <pre>
     * removeItemFromCart(userId, productId)
     *       |
     *       v
     * cartRepository.findByUserId(userId)
     *       |
     *       +---- not found? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * findByCartIdAndProductId(cartId, productId)
     *       |
     *       +---- not found? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * cartItemRepository.delete(item)
     *       |
     *       v
     * updateCartTotals(cart)
     *       |
     *       v
     * Build & publish CartEvent .... ITEM_REMOVED
     *       |
     *       v
     * return CompletableFuture(CartDto)
     * </pre>
     *
     * @param userId the user ID whose cart contains the item
     * @param productId the product ID of the line item to remove
     * @return a completed future containing the updated cart as a {@link CartDto}
     * @throws ResourceNotFoundException if the cart or cart item does not exist
     */
    @Transactional
    @CacheEvict(value = "cart-cache", key = "#userId")
    public CompletableFuture<CartDto> removeItemFromCart(Long userId, Long productId) {
        log.info("Removing item from cart for user ID: {}, product ID: {}", userId, productId);
        Cart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user ID: " + userId));
        
        CartItem item = cartItemRepository.findByCartIdAndProductId(cart.getId(), productId)
            .orElseThrow(() -> new ResourceNotFoundException("Item not found in cart"));
        
        cartItemRepository.delete(item);
        updateCartTotals(cart);
        
        // Publish cart event
        CartEvent event = CartEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("ITEM_REMOVED")
            .cartId(cart.getId())
            .userId(userId)
            .productId(productId)
            .timestamp(LocalDateTime.now())
            .build();
        cartEventProducer.publishCartEvent(event);
        
        log.info("Item removed from cart successfully");
        return CompletableFuture.completedFuture(cartMapper.toDto(cart));
    }

    /**
     * Resilience4j fallback invoked when {@link #removeItemFromCart(Long, Long)} fails.
     * Logs the error and returns a completed future with a {@code null} cart payload.
     *
     * <pre>
     * removeItemFromCart fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param userId the user ID whose cart was being modified
     * @param productId the product ID of the item that failed to remove
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of cart data
     */
    public CompletableFuture<CartDto> removeItemFallback(Long userId, Long productId, Exception exception) {
        log.error("Fallback triggered for remove item: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Deletes all line items from the user's cart, resets total price and total items to
     * zero, persists the empty cart, publishes a {@code CART_CLEARED} event, and evicts
     * the cart cache entry for the user.
     *
     * <pre>
     * clearCart(userId)
     *       |
     *       v
     * cartRepository.findByUserId(userId)
     *       |
     *       +---- not found? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * cartItemRepository.deleteByCartId(cartId)
     *       |
     *       v
     * cart.setTotalPrice(0.0) .... setTotalItems(0)
     *       |
     *       v
     * cartRepository.save(cart)
     *       |
     *       v
     * Build & publish CartEvent .... CART_CLEARED
     *       |
     *       v
     * return CompletableFuture(CartDto)
     * </pre>
     *
     * @param userId the user ID whose cart should be cleared
     * @return a completed future containing the cleared cart as a {@link CartDto}
     * @throws ResourceNotFoundException if no cart exists for the user
     */
    @Transactional
    @CacheEvict(value = "cart-cache", key = "#userId")
    public CompletableFuture<CartDto> clearCart(Long userId) {
        log.info("Clearing cart for user ID: {}", userId);
        Cart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user ID: " + userId));
        
        cartItemRepository.deleteByCartId(cart.getId());
        cart.setTotalPrice(0.0);
        cart.setTotalItems(0);
        cartRepository.save(cart);
        
        // Publish cart event
        CartEvent event = CartEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("CART_CLEARED")
            .cartId(cart.getId())
            .userId(userId)
            .timestamp(LocalDateTime.now())
            .build();
        cartEventProducer.publishCartEvent(event);
        
        log.info("Cart cleared successfully");
        return CompletableFuture.completedFuture(cartMapper.toDto(cart));
    }

    /**
     * Resilience4j fallback invoked when {@link #clearCart(Long)} fails. Logs the error
     * and returns a completed future with a {@code null} cart payload.
     *
     * <pre>
     * clearCart fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param userId the user ID whose cart was being cleared
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of cart data
     */
    public CompletableFuture<CartDto> clearCartFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for clear cart: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Recalculates and persists aggregate fields on a cart by summing line-item prices
     * and quantities from the database.
     *
     * <pre>
     * updateCartTotals(cart)
     *       |
     *       v
     * cartItemRepository.findByCartId(cartId)
     *       |
     *       v
     * Sum item totalPrice .... totalPrice
     *       |
     *       v
     * Sum item quantity .... totalItems
     *       |
     *       v
     * cart.setTotalPrice .... setTotalItems
     *       |
     *       v
     * cartRepository.save(cart)
     * </pre>
     *
     * @param cart the cart entity whose totals should be recalculated and saved
     */
    private void updateCartTotals(Cart cart) {
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        double totalPrice = items.stream()
            .mapToDouble(CartItem::getTotalPrice)
            .sum();
        int totalItems = items.stream()
            .mapToInt(CartItem::getQuantity)
            .sum();
        
        cart.setTotalPrice(totalPrice);
        cart.setTotalItems(totalItems);
        cartRepository.save(cart);
    }
}
