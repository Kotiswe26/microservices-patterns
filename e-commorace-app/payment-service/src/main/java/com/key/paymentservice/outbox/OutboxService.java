package com.key.paymentservice.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.key.paymentservice.event.PaymentEvent;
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

    @Value("${spring.kafka.topic.payment-events:payment-events}")
    private String paymentEventsTopic;

    @Transactional
    public void enqueuePaymentEvent(PaymentEvent event) {
        try {
            String messageKey = event.getPaymentId() != null
                    ? event.getPaymentId().toString()
                    : event.getOrderId().toString();
            outboxEventRepository.save(OutboxEvent.builder()
                    .topic(paymentEventsTopic)
                    .messageKey(messageKey)
                    .payload(objectMapper.writeValueAsString(event))
                    .eventType(event.getEventType())
                    .published(false)
                    .createdAt(LocalDateTime.now())
                    .build());
            log.debug("Enqueued payment outbox event {} for order {}", event.getEventType(), event.getOrderId());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize payment event for outbox", ex);
        }
    }
}
