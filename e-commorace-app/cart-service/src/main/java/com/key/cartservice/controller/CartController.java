package com.key.cartservice.controller;

import com.key.cartservice.dto.CartDto;
import com.key.cartservice.dto.CartItemDto;
import com.key.cartservice.service.CartService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.concurrent.CompletableFuture;

/**
 * REST controller for cart operations.
 * Provides endpoints for cart management with rate limiting.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/carts")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    /**
     * Handles {@code GET /api/carts/user/{userId}} to retrieve the shopping cart for
     * the specified user. Delegates to {@link CartService#getCartByUserId(Long)} and
     * wraps the result in an HTTP 200 response. Access is restricted to admins, support
     * staff, or the cart owner.
     *
     * <pre>
     * GET /api/carts/user/{userId}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | SUPPORT | owner
     *       |
     *       v
     * @RateLimiter .... cart-service
     *       |
     *       v
     * Log REST request .... userId
     *       |
     *       v
     * cartService.getCartByUserId(userId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(cart)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param userId the path variable identifying the cart owner
     * @return a future that completes with HTTP 200 and the user's {@link CartDto}
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
    @RateLimiter(name = "cart-service")
    public CompletableFuture<ResponseEntity<CartDto>> getCartByUserId(@PathVariable Long userId) {
        log.info("REST request to get cart for user ID: {}", userId);
        return cartService.getCartByUserId(userId)
            .thenApply(cart -> ResponseEntity.ok(cart));
    }

    /**
     * Handles {@code POST /api/carts/user/{userId}/items} to add a product line item to
     * the user's cart. Validates the request body, delegates to
     * {@link CartService#addItemToCart(Long, CartItemDto)}, and returns HTTP 200 with
     * the updated cart. Access is restricted to admins or the cart owner.
     *
     * <pre>
     * POST /api/carts/user/{userId}/items
     *       |
     *       v
     * @Valid @RequestBody CartItemDto .... validate payload
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | owner
     *       |
     *       v
     * @RateLimiter .... cart-service
     *       |
     *       v
     * Log REST request .... userId
     *       |
     *       v
     * cartService.addItemToCart(userId, itemDto)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(cart)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param userId the path variable identifying the cart owner
     * @param itemDto the validated request body containing product ID and quantity
     * @return a future that completes with HTTP 200 and the updated {@link CartDto}
     */
    @PostMapping("/user/{userId}/items")
    @PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
    @RateLimiter(name = "cart-service")
    public CompletableFuture<ResponseEntity<CartDto>> addItemToCart(
            @PathVariable Long userId,
            @Valid @RequestBody CartItemDto itemDto) {
        log.info("REST request to add item to cart for user ID: {}", userId);
        return cartService.addItemToCart(userId, itemDto)
            .thenApply(cart -> ResponseEntity.ok(cart));
    }

    /**
     * Handles {@code PUT /api/carts/user/{userId}/items/{productId}} to update the
     * quantity of an existing cart line item. Delegates to
     * {@link CartService#updateCartItem(Long, Long, Integer)} and returns HTTP 200 with
     * the updated cart. Access is restricted to admins or the cart owner.
     *
     * <pre>
     * PUT /api/carts/user/{userId}/items/{productId}?quantity=N
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | owner
     *       |
     *       v
     * @RateLimiter .... cart-service
     *       |
     *       v
     * Log REST request .... userId, productId
     *       |
     *       v
     * cartService.updateCartItem(userId, productId, quantity)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(cart)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param userId the path variable identifying the cart owner
     * @param productId the path variable identifying the line item's product
     * @param quantity the query parameter specifying the new item quantity
     * @return a future that completes with HTTP 200 and the updated {@link CartDto}
     */
    @PutMapping("/user/{userId}/items/{productId}")
    @PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
    @RateLimiter(name = "cart-service")
    public CompletableFuture<ResponseEntity<CartDto>> updateCartItem(
            @PathVariable Long userId,
            @PathVariable Long productId,
            @RequestParam Integer quantity) {
        log.info("REST request to update item in cart for user ID: {}, product ID: {}", userId, productId);
        return cartService.updateCartItem(userId, productId, quantity)
            .thenApply(cart -> ResponseEntity.ok(cart));
    }

    /**
     * Handles {@code DELETE /api/carts/user/{userId}/items/{productId}} to remove a
     * product line item from the user's cart. Delegates to
     * {@link CartService#removeItemFromCart(Long, Long)} and returns HTTP 200 with the
     * updated cart. Access is restricted to admins or the cart owner.
     *
     * <pre>
     * DELETE /api/carts/user/{userId}/items/{productId}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | owner
     *       |
     *       v
     * @RateLimiter .... cart-service
     *       |
     *       v
     * Log REST request .... userId, productId
     *       |
     *       v
     * cartService.removeItemFromCart(userId, productId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(cart)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param userId the path variable identifying the cart owner
     * @param productId the path variable identifying the product to remove
     * @return a future that completes with HTTP 200 and the updated {@link CartDto}
     */
    @DeleteMapping("/user/{userId}/items/{productId}")
    @PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
    @RateLimiter(name = "cart-service")
    public CompletableFuture<ResponseEntity<CartDto>> removeItemFromCart(
            @PathVariable Long userId,
            @PathVariable Long productId) {
        log.info("REST request to remove item from cart for user ID: {}, product ID: {}", userId, productId);
        return cartService.removeItemFromCart(userId, productId)
            .thenApply(cart -> ResponseEntity.ok(cart));
    }

    /**
     * Handles {@code DELETE /api/carts/user/{userId}} to remove all line items from the
     * user's cart. Delegates to {@link CartService#clearCart(Long)} and returns HTTP 200
     * with the emptied cart. Access is restricted to admins or the cart owner.
     *
     * <pre>
     * DELETE /api/carts/user/{userId}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | owner
     *       |
     *       v
     * @RateLimiter .... cart-service
     *       |
     *       v
     * Log REST request .... userId
     *       |
     *       v
     * cartService.clearCart(userId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(cart)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param userId the path variable identifying the cart owner
     * @return a future that completes with HTTP 200 and the cleared {@link CartDto}
     */
    @DeleteMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
    @RateLimiter(name = "cart-service")
    public CompletableFuture<ResponseEntity<CartDto>> clearCart(@PathVariable Long userId) {
        log.info("REST request to clear cart for user ID: {}", userId);
        return cartService.clearCart(userId)
            .thenApply(cart -> ResponseEntity.ok(cart));
    }

}
