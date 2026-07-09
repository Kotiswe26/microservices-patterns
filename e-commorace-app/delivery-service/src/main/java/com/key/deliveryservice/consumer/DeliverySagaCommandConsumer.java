package com.key.deliveryservice.consumer;

import com.key.deliveryservice.dto.CreateDeliveryDto;
import com.key.deliveryservice.event.DeliveryEvent;
import com.key.deliveryservice.event.SagaCommand;
import com.key.deliveryservice.event.SagaCommandTypes;
import com.key.deliveryservice.idempotency.IdempotencyService;
import com.key.deliveryservice.producer.DeliveryEventProducer;
import com.key.deliveryservice.service.DeliveryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Saga participant (hybrid: orchestrator command handler).
 * Executes CREATE_DELIVERY commands — does not listen to PAYMENT_COMPLETED for saga steps.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeliverySagaCommandConsumer {

    private final DeliveryService deliveryService;
    private final IdempotencyService idempotencyService;
    private final DeliveryEventProducer deliveryEventProducer;

    @Value("${saga.simulate-delivery-failure:false}")
    private boolean simulateDeliveryFailure;

    @KafkaListener(
            topics = "${spring.kafka.topic.saga-commands:saga-commands}",
            groupId = "delivery-service-saga-command-group",
            properties = {
                    "spring.json.value.default.type=com.key.deliveryservice.event.SagaCommand",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleSagaCommand(SagaCommand command) {
        if (!SagaCommandTypes.CREATE_DELIVERY.equals(command.getCommandType())) {
            return;
        }

        log.info("Delivery saga command received: orderId={}", command.getOrderId());

        if (idempotencyService.alreadyProcessed(command.getEventId())) {
            log.info("Duplicate CREATE_DELIVERY command {} skipped", command.getEventId());
            return;
        }

        if (simulateDeliveryFailure) {
            log.warn("Simulated delivery failure for order {}", command.getOrderId());
            deliveryEventProducer.publishDeliveryEvent(DeliveryEvent.builder()
                    .eventId(UUID.randomUUID().toString())
                    .eventType("DELIVERY_FAILED")
                    .orderId(command.getOrderId())
                    .userId(command.getUserId())
                    .status("FAILED")
                    .timestamp(LocalDateTime.now())
                    .build());
            idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
            return;
        }

        if (!deliveryService.getDeliveriesByOrderId(command.getOrderId()).join().isEmpty()) {
            idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
            return;
        }

        CreateDeliveryDto dto = new CreateDeliveryDto();
        dto.setOrderId(command.getOrderId());
        dto.setUserId(command.getUserId());
        dto.setDeliveryAddress("Auto-generated");
        dto.setDeliveryCity("N/A");
        dto.setDeliveryState("N/A");
        dto.setDeliveryPostalCode("000000");
        dto.setDeliveryCountry("N/A");
        dto.setCarrier("DEFAULT");
        deliveryService.createDelivery(dto).join();
        idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
    }
}
