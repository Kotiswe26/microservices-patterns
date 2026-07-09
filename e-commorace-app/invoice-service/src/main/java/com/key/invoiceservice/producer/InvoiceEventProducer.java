package com.key.invoiceservice.producer;

import com.key.invoiceservice.event.InvoiceEvent;
import com.key.invoiceservice.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class InvoiceEventProducer {

    private final OutboxService outboxService;

    public void publishInvoiceEvent(InvoiceEvent event) {
        log.info("Enqueuing invoice event: {} for order: {}", event.getEventType(), event.getOrderId());
        outboxService.enqueueInvoiceEvent(event);
    }
}
