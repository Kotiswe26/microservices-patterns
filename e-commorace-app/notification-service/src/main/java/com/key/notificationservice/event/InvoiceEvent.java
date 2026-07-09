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
public class InvoiceEvent {
    private String eventId;
    private String eventType;
    private Long invoiceId;
    private String invoiceNumber;
    private Long orderId;
    private Long userId;
    private Double amount;
    private String status;
    private LocalDateTime timestamp;
}
