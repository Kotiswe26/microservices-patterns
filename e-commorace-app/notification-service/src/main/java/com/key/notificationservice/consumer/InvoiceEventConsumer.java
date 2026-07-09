package com.key.notificationservice.consumer;

import com.key.notificationservice.event.InvoiceEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "invoice-events",
            groupId = "notification-service-invoice",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.InvoiceEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleInvoiceEvent(InvoiceEvent event) {
        log.info("Invoice event received: type={}, invoiceId={}", event.getEventType(), event.getInvoiceId());

        String body = "Invoice: " + event.getInvoiceNumber()
                + "\nOrder ID: " + event.getOrderId()
                + "\nUser ID: " + event.getUserId()
                + "\nAmount: " + event.getAmount()
                + "\nStatus: " + event.getStatus();

        if ("INVOICE_CREATED".equals(event.getEventType())) {
            notificationService.notifyCustomerAndAdmin(
                    "Invoice Generated - " + event.getInvoiceNumber(),
                    "Your invoice is ready.\n\n" + body);
        } else if ("INVOICE_FAILED".equals(event.getEventType())) {
            notificationService.notifyAdmin(
                    "Invoice Failed - Order #" + event.getOrderId(),
                    "Invoice generation failed and saga compensation may be required.\n\n" + body);
        }
    }
}
