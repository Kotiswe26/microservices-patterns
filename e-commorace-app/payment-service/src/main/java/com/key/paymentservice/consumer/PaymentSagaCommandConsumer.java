package com.key.paymentservice.consumer;

import com.key.paymentservice.dto.CreatePaymentDto;
import com.key.paymentservice.entity.PaymentMethod;
import com.key.paymentservice.event.SagaCommand;
import com.key.paymentservice.event.SagaCommandTypes;
import com.key.paymentservice.idempotency.IdempotencyService;
import com.key.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Saga participant (hybrid: orchestrator command handler).
 * Executes PROCESS_PAYMENT commands from the orchestrator — does not listen to ORDER_CREATED.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentSagaCommandConsumer {

    private final PaymentService paymentService;
    private final IdempotencyService idempotencyService;

    @KafkaListener(
            topics = "${spring.kafka.topic.saga-commands:saga-commands}",
            groupId = "payment-service-saga-command-group",
            properties = {
                    "spring.json.value.default.type=com.key.paymentservice.event.SagaCommand",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleSagaCommand(SagaCommand command) {
        if (!SagaCommandTypes.PROCESS_PAYMENT.equals(command.getCommandType())) {
            return;
        }

        log.info("Payment saga command received: orderId={}", command.getOrderId());

        if (idempotencyService.alreadyProcessed(command.getEventId())) {
            log.info("Duplicate PROCESS_PAYMENT command {} skipped", command.getEventId());
            return;
        }

        if (!paymentService.getPaymentsByOrderId(command.getOrderId()).join().isEmpty()) {
            log.info("Payment already exists for order {} — marking command processed", command.getOrderId());
            idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
            return;
        }

        CreatePaymentDto paymentDto = new CreatePaymentDto();
        paymentDto.setOrderId(command.getOrderId());
        paymentDto.setUserId(command.getUserId());
        paymentDto.setAmount(command.getAmount());
        paymentDto.setPaymentMethod(PaymentMethod.CREDIT_CARD);
        paymentService.createPayment(paymentDto).join();
        idempotencyService.markProcessed(command.getEventId(), command.getCommandType(), command.getOrderId());
    }
}
