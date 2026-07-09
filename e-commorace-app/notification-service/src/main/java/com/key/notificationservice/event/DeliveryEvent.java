package com.key.notificationservice.event;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryEvent {
    private String eventId;
    private String eventType;
    private Long deliveryId;
    private String trackingNumber;
    private Long orderId;
    private Long userId;
    private String status;
    private LocalDateTime timestamp;
}
