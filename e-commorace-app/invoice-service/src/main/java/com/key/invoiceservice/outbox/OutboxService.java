package com.key.invoiceservice.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.key.invoiceservice.event.InvoiceEvent;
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

    @Value("${spring.kafka.topic.invoice-events:invoice-events}")
    private String invoiceEventsTopic;

    @Transactional
    public void enqueueInvoiceEvent(InvoiceEvent event) {
        try {
            String messageKey = event.getInvoiceId() != null
                    ? event.getInvoiceId().toString()
                    : event.getOrderId().toString();
            outboxEventRepository.save(OutboxEvent.builder()
                    .topic(invoiceEventsTopic)
                    .messageKey(messageKey)
                    .payload(objectMapper.writeValueAsString(event))
                    .eventType(event.getEventType())
                    .published(false)
                    .createdAt(LocalDateTime.now())
                    .build());
            log.debug("Enqueued invoice outbox event {} for order {}", event.getEventType(), event.getOrderId());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize invoice event for outbox", ex);
        }
    }
}
