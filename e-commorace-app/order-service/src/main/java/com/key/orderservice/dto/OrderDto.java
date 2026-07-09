package com.key.orderservice.dto;

import com.key.orderservice.entity.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Data Transfer Object for Order operations.
 * Used for transferring order data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderDto {

    /**
     * Unique identifier for the order.
     */
    private Long id;

    /**
     * Unique order number.
     */
    private String orderNumber;

    /**
     * User ID who placed the order.
     */
    private Long userId;

    /**
     * Total order amount.
     */
    private Double totalAmount;

    /**
     * Order status.
     */
    private OrderStatus status;

    /**
     * Shipping address.
     */
    private String shippingAddress;

    /**
     * Shipping city.
     */
    private String shippingCity;

    /**
     * Shipping state.
     */
    private String shippingState;

    /**
     * Shipping postal code.
     */
    private String shippingPostalCode;

    /**
     * Shipping country.
     */
    private String shippingCountry;

    /**
     * Payment ID.
     */
    private Long paymentId;

    /**
     * Invoice ID.
     */
    private Long invoiceId;

    /**
     * List of order items.
     */
    private List<OrderItemDto> items;
}
