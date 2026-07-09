package com.key.invoiceservice.consumer;

import com.key.invoiceservice.dto.CreateInvoiceDto;
import com.key.invoiceservice.event.InvoiceEvent;
import com.key.invoiceservice.event.SagaCommand;
import com.key.invoiceservice.event.SagaCommandTypes;
import com.key.invoiceservice.idempotency.IdempotencyService;
import com.key.invoiceservice.producer.InvoiceEventProducer;
import com.key.invoiceservice.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Saga participant (hybrid: orchestrator command handler).
 * Executes CREATE_INVOICE commands — does not listen to PAYMENT_COMPLETED for saga steps.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceSagaCommandConsumer {

    private final InvoiceService invoiceService;
    private final IdempotencyService idempotencyService;
    private final InvoiceEventProducer invoiceEventProducer;

    @Value("${saga.simulate-invoice-failure:false}")
    private boolean simulateInvoiceFailure;

    @KafkaListener(
            topics = "${spring.kafka.topic.saga-commands:saga-commands}",
            groupId = "invoice-service-saga-command-group",
            properties = {
                    "spring.json.value.default.type=com.key.invoiceservice.event.SagaCommand",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleSagaCommand(SagaCommand command) {
        if (!SagaCommandTypes.CREATE_INVOICE.equals(command.getCommandType())) {
            return;
        }

        log.info("Invoice saga command received: orderId={}", command.getOrderId());

        if (idempotencyService.alreadyProcessed(command.getEventId())) {
            log.info("Duplicate CREATE_INVOICE command {} skipped", command.getEventId());
            return;
        }

        if (simulateInvoiceFailure) {
            log.warn("Simulated invoice failure for order {}", command.getOrderId());
            invoiceEventProducer.publishInvoiceEvent(InvoiceEvent.builder()
                    .eventId(UUID.randomUUID().toString())
                    .eventType("INVOICE_FAILED")
                    .orderId(command.getOrderId())
                    .userId(command.getUserId())
                    .amount(command.getAmount())
                    .status("FAILED")
                    .timestamp(LocalDateTime.now())
                    .build());
            idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
            return;
        }

        if (!invoiceService.getInvoicesByOrderId(command.getOrderId()).join().isEmpty()) {
            idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
            return;
        }

        CreateInvoiceDto dto = new CreateInvoiceDto();
        dto.setOrderId(command.getOrderId());
        dto.setUserId(command.getUserId());
        dto.setAmount(command.getAmount());
        dto.setBillingAddress("Auto-generated");
        dto.setBillingCity("N/A");
        dto.setBillingState("N/A");
        dto.setBillingPostalCode("000000");
        dto.setBillingCountry("N/A");
        invoiceService.createInvoice(dto).join();
        idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
    }
}
