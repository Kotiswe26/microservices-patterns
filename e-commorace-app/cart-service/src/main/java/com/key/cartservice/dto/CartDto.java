package com.key.cartservice.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Data Transfer Object for Cart operations.
 * Used for transferring cart data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartDto {

    /**
     * Unique identifier for the cart.
     */
    private Long id;

    /**
     * User ID associated with this cart.
     */
    private Long userId;

    /**
     * Total price of all items in the cart.
     */
    private Double totalPrice;

    /**
     * Total quantity of items in the cart.
     */
    private Integer totalItems;

    /**
     * List of cart items.
     */
    private List<CartItemDto> items;
}
