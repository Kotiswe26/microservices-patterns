package com.key.deliveryservice.producer;

import com.key.deliveryservice.event.DeliveryEvent;
import com.key.deliveryservice.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryEventProducer {

    private final OutboxService outboxService;

    public void publishDeliveryEvent(DeliveryEvent event) {
        log.info("Enqueuing delivery event: {} for order: {}", event.getEventType(), event.getOrderId());
        outboxService.enqueueDeliveryEvent(event);
    }
}
