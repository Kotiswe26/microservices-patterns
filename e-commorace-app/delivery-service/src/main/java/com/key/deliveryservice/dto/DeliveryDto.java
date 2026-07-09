package com.key.deliveryservice.dto;

import com.key.deliveryservice.entity.DeliveryStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Data Transfer Object for Delivery operations.
 * Used for transferring delivery data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryDto {

    /**
     * Unique identifier for the delivery.
     */
    private Long id;

    /**
     * Unique tracking number.
     */
    private String trackingNumber;

    /**
     * Order ID associated with this delivery.
     */
    private Long orderId;

    /**
     * User ID associated with this delivery.
     */
    private Long userId;

    /**
     * Delivery address.
     */
    private String deliveryAddress;

    /**
     * Delivery city.
     */
    private String deliveryCity;

    /**
     * Delivery state.
     */
    private String deliveryState;

    /**
     * Delivery postal code.
     */
    private String deliveryPostalCode;

    /**
     * Delivery country.
     */
    private String deliveryCountry;

    /**
     * Delivery status.
     */
    private DeliveryStatus status;

    /**
     * Estimated delivery date.
     */
    private LocalDateTime estimatedDeliveryDate;

    /**
     * Actual delivery date.
     */
    private LocalDateTime actualDeliveryDate;

    /**
     * Carrier name.
     */
    private String carrier;

    /**
     * Tracking URL.
     */
    private String trackingUrl;
}
