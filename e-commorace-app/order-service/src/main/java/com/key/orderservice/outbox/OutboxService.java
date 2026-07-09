package com.key.orderservice.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.key.orderservice.event.OrderEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Value("${spring.kafka.topic.order-events:order-events}")
    private String orderEventsTopic;

    @Transactional
    public void enqueueOrderEvent(OrderEvent event) {
        try {
            outboxEventRepository.save(OutboxEvent.builder()
                    .topic(orderEventsTopic)
                    .messageKey(event.getOrderId().toString())
                    .payload(objectMapper.writeValueAsString(event))
                    .eventType(event.getEventType())
                    .published(false)
                    .createdAt(LocalDateTime.now())
                    .build());
            log.debug("Enqueued outbox event {} for order {}", event.getEventType(), event.getOrderId());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize order event for outbox", ex);
        }
    }
}
