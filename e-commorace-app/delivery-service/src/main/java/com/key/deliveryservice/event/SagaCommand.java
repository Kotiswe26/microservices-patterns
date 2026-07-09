package com.key.deliveryservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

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
