package com.key.deliveryservice.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.key.deliveryservice.event.DeliveryEvent;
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

    @Value("${spring.kafka.topic.delivery-events:delivery-events}")
    private String deliveryEventsTopic;

    @Transactional
    public void enqueueDeliveryEvent(DeliveryEvent event) {
        try {
            String messageKey = event.getDeliveryId() != null
                    ? event.getDeliveryId().toString()
                    : event.getOrderId().toString();
            outboxEventRepository.save(OutboxEvent.builder()
                    .topic(deliveryEventsTopic)
                    .messageKey(messageKey)
                    .payload(objectMapper.writeValueAsString(event))
                    .eventType(event.getEventType())
                    .published(false)
                    .createdAt(LocalDateTime.now())
                    .build());
            log.debug("Enqueued delivery outbox event {} for order {}", event.getEventType(), event.getOrderId());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize delivery event for outbox", ex);
        }
    }
}
