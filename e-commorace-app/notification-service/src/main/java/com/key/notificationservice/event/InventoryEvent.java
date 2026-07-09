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
public class InventoryEvent {
    private String eventId;
    private String eventType;
    private Long productId;
    private String sku;
    private Integer quantity;
    private Integer availableQuantity;
    private LocalDateTime timestamp;
}
