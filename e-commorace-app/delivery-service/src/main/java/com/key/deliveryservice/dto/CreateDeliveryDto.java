package com.key.deliveryservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Data Transfer Object for creating a new delivery.
 * Contains fields required for delivery creation.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateDeliveryDto {

    /**
     * Order ID associated with this delivery.
     */
    @NotNull(message = "Order ID is required")
    private Long orderId;

    /**
     * User ID associated with this delivery.
     */
    @NotNull(message = "User ID is required")
    private Long userId;

    /**
     * Delivery address.
     */
    @NotBlank(message = "Delivery address is required")
    private String deliveryAddress;

    /**
     * Delivery city.
     */
    @NotBlank(message = "Delivery city is required")
    private String deliveryCity;

    /**
     * Delivery state.
     */
    @NotBlank(message = "Delivery state is required")
    private String deliveryState;

    /**
     * Delivery postal code.
     */
    @NotBlank(message = "Delivery postal code is required")
    private String deliveryPostalCode;

    /**
     * Delivery country.
     */
    @NotBlank(message = "Delivery country is required")
    private String deliveryCountry;

    /**
     * Estimated delivery date.
     */
    private LocalDateTime estimatedDeliveryDate;

    /**
     * Carrier name.
     */
    private String carrier;
}
