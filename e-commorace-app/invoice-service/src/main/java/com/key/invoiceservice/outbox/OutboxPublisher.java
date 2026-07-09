package com.key.invoiceservice.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.key.invoiceservice.event.InvoiceEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, InvoiceEvent> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${saga.outbox.poll-interval-ms:3000}")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> pending = outboxEventRepository.findTop50ByPublishedFalseOrderByCreatedAtAsc();
        if (pending.isEmpty()) {
            return;
        }

        for (OutboxEvent outboxEvent : pending) {
            try {
                InvoiceEvent event = objectMapper.readValue(outboxEvent.getPayload(), InvoiceEvent.class);
                kafkaTemplate.send(outboxEvent.getTopic(), outboxEvent.getMessageKey(), event).get();
                outboxEvent.setPublished(true);
                outboxEvent.setPublishedAt(LocalDateTime.now());
                log.info("Published invoice outbox event {} key {}", outboxEvent.getEventType(), outboxEvent.getMessageKey());
            } catch (Exception ex) {
                log.error("Failed to publish invoice outbox event id={}: {}", outboxEvent.getId(), ex.getMessage());
            }
        }
    }
}
