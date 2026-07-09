package com.key.inventoryservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentEvent {

    private String eventId;
    private String eventType;
    private Long paymentId;
    private String transactionId;
    private Long orderId;
    private Long userId;
    private Double amount;
    private String status;
    private LocalDateTime timestamp;
}
