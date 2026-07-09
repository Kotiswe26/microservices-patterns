package com.key.deliveryservice.mapper;

import com.key.deliveryservice.dto.CreateDeliveryDto;
import com.key.deliveryservice.dto.DeliveryDto;
import com.key.deliveryservice.entity.Delivery;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Mapper class for converting between Delivery entity and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class DeliveryMapper {

    /**
     * Converts Delivery entity to DeliveryDto.
     * 
     * @param delivery the delivery entity
     * @return DeliveryDto containing delivery data
     */
    public DeliveryDto toDto(Delivery delivery) {
        if (delivery == null) {
            return null;
        }
        
        return DeliveryDto.builder()
            .id(delivery.getId())
            .trackingNumber(delivery.getTrackingNumber())
            .orderId(delivery.getOrderId())
            .userId(delivery.getUserId())
            .deliveryAddress(delivery.getDeliveryAddress())
            .deliveryCity(delivery.getDeliveryCity())
            .deliveryState(delivery.getDeliveryState())
            .deliveryPostalCode(delivery.getDeliveryPostalCode())
            .deliveryCountry(delivery.getDeliveryCountry())
            .status(delivery.getStatus())
            .estimatedDeliveryDate(delivery.getEstimatedDeliveryDate())
            .actualDeliveryDate(delivery.getActualDeliveryDate())
            .carrier(delivery.getCarrier())
            .trackingUrl(delivery.getTrackingUrl())
            .build();
    }

    /**
     * Converts CreateDeliveryDto to Delivery entity.
     * 
     * @param createDeliveryDto the create delivery DTO
     * @return Delivery entity
     */
    public Delivery toEntity(CreateDeliveryDto createDeliveryDto) {
        if (createDeliveryDto == null) {
            return null;
        }
        
        return Delivery.builder()
            .trackingNumber(generateTrackingNumber())
            .orderId(createDeliveryDto.getOrderId())
            .userId(createDeliveryDto.getUserId())
            .deliveryAddress(createDeliveryDto.getDeliveryAddress())
            .deliveryCity(createDeliveryDto.getDeliveryCity())
            .deliveryState(createDeliveryDto.getDeliveryState())
            .deliveryPostalCode(createDeliveryDto.getDeliveryPostalCode())
            .deliveryCountry(createDeliveryDto.getDeliveryCountry())
            .status(com.key.deliveryservice.entity.DeliveryStatus.PENDING)
            .estimatedDeliveryDate(createDeliveryDto.getEstimatedDeliveryDate())
            .carrier(createDeliveryDto.getCarrier())
            .trackingUrl(generateTrackingUrl())
            .build();
    }

    /**
     * Generates a unique tracking number.
     * 
     * @return unique tracking number
     */
    private String generateTrackingNumber() {
        return "TRK-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    }

    /**
     * Generates a tracking URL.
     * 
     * @return tracking URL
     */
    private String generateTrackingUrl() {
        return "https://track.example.com/track";
    }
}
