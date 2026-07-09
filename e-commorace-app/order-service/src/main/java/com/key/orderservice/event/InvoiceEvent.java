package com.key.orderservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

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
