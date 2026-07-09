package com.key.orderservice.saga;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Publishes saga orchestrator commands to Kafka. Participant services execute these commands
 * and reply with domain events (payment-events, invoice-events, delivery-events).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaCommandPublisher {

    private final KafkaTemplate<String, SagaCommand> sagaCommandKafkaTemplate;

    @Value("${spring.kafka.topic.saga-commands:saga-commands}")
    private String sagaCommandsTopic;

    public void publishProcessPayment(Long orderId, Long userId, Double amount) {
        publish(SagaCommandTypes.PROCESS_PAYMENT, orderId, userId, amount);
    }

    public void publishCreateInvoice(Long orderId, Long userId, Double amount) {
        publish(SagaCommandTypes.CREATE_INVOICE, orderId, userId, amount);
    }

    public void publishCreateDelivery(Long orderId, Long userId) {
        publish(SagaCommandTypes.CREATE_DELIVERY, orderId, userId, null);
    }

    /**
     * After payment succeeds, orchestrator dispatches invoice and delivery steps in parallel.
     */
    public void publishPostPaymentCommands(Long orderId, Long userId, Double amount) {
        publishCreateInvoice(orderId, userId, amount);
        publishCreateDelivery(orderId, userId);
    }

    private void publish(String commandType, Long orderId, Long userId, Double amount) {
        SagaCommand command = SagaCommand.builder()
                .eventId(UUID.randomUUID().toString())
                .commandType(commandType)
                .orderId(orderId)
                .userId(userId)
                .amount(amount)
                .timestamp(LocalDateTime.now())
                .build();
        sagaCommandKafkaTemplate.send(sagaCommandsTopic, orderId.toString(), command);
        log.info("Orchestrator published saga command {} for orderId={}", commandType, orderId);
    }
}
