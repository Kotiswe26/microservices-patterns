package com.key.deliveryservice.security;

import com.key.deliveryservice.client.OrderOwnershipVerifier;
import com.key.deliveryservice.repository.DeliveryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service("deliveryAuthorization")
@RequiredArgsConstructor
public class DeliveryAuthorizationService {

    private final DeliveryRepository deliveryRepository;
    private final OrderOwnershipVerifier orderOwnershipVerifier;

    public boolean canAccessDelivery(Long deliveryId, String userId) {
        return deliveryRepository.findById(deliveryId)
                .map(delivery -> delivery.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessDeliveryByTrackingNumber(String trackingNumber, String userId) {
        return deliveryRepository.findByTrackingNumber(trackingNumber)
                .map(delivery -> delivery.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessDeliveriesByOrderId(Long orderId, String userId) {
        return deliveryRepository.findByOrderId(orderId).stream()
                .findFirst()
                .map(delivery -> delivery.getUserId().toString().equals(userId))
                .orElseGet(() -> orderOwnershipVerifier.isOwnedByUser(orderId, userId));
    }
}
