package com.key.orderservice.saga;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Command message sent by the saga orchestrator to participant microservices.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SagaCommand {

    private String eventId;
    private String commandType;
    private Long orderId;
    private Long userId;
    private Double amount;
    private LocalDateTime timestamp;
}
