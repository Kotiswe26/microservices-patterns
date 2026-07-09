package com.key.inventoryservice.idempotency;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private final ProcessedEventRepository processedEventRepository;

    @Transactional(readOnly = true)
    public boolean alreadyProcessed(String eventId) {
        return eventId != null && processedEventRepository.existsById(eventId);
    }

    @Transactional
    public void markProcessed(String eventId, String eventType, Long orderId) {
        if (eventId == null || processedEventRepository.existsById(eventId)) {
            return;
        }
        processedEventRepository.save(ProcessedEvent.builder()
                .eventId(eventId)
                .eventType(eventType)
                .orderId(orderId)
                .processedAt(LocalDateTime.now())
                .build());
    }
}
