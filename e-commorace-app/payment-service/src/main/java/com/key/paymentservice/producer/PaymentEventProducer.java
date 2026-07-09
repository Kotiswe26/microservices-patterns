package com.key.paymentservice.producer;

import com.key.paymentservice.event.PaymentEvent;
import com.key.paymentservice.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Producer service for publishing payment events to Kafka.
 * Handles event publishing for payment-related operations.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentEventProducer {

    private final OutboxService outboxService;

    /**
     * Enqueues a payment event in the transactional outbox for reliable Kafka delivery.
     */
    public void publishPaymentEvent(PaymentEvent event) {
        log.info("Enqueuing payment event: {} for order: {}", event.getEventType(), event.getOrderId());
        outboxService.enqueuePaymentEvent(event);
    }
}
