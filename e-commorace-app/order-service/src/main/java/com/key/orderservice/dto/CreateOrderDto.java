package com.key.orderservice.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Data Transfer Object for creating a new order.
 * Contains fields required for order creation.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderDto {

    /**
     * User ID placing the order.
     */
    @NotNull(message = "User ID is required")
    private Long userId;

    /**
     * Shipping address.
     */
    @NotBlank(message = "Shipping address is required")
    private String shippingAddress;

    /**
     * Shipping city.
     */
    @NotBlank(message = "Shipping city is required")
    private String shippingCity;

    /**
     * Shipping state.
     */
    @NotBlank(message = "Shipping state is required")
    private String shippingState;

    /**
     * Shipping postal code.
     */
    @NotBlank(message = "Shipping postal code is required")
    private String shippingPostalCode;

    /**
     * Shipping country.
     */
    @NotBlank(message = "Shipping country is required")
    private String shippingCountry;

    /**
     * List of order items.
     */
    @NotEmpty(message = "Order must contain at least one item")
    @Valid
    private List<OrderItemDto> items;
}
