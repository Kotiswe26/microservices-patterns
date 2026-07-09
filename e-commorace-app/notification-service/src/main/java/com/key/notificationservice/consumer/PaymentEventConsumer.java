package com.key.notificationservice.consumer;

import com.key.notificationservice.event.PaymentEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "payment-events",
            groupId = "notification-service-payment",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.PaymentEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handlePaymentEvent(PaymentEvent event) {
        log.info("Payment event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        String body = "Order ID: " + event.getOrderId()
                + "\nUser ID: " + event.getUserId()
                + "\nAmount: " + event.getAmount()
                + "\nTransaction: " + event.getTransactionId()
                + "\nStatus: " + event.getStatus();

        if ("PAYMENT_COMPLETED".equals(event.getEventType())) {
            notificationService.notifyCustomerAndAdmin(
                    "Payment Successful - Order #" + event.getOrderId(),
                    "Your payment was processed successfully.\n\n" + body);
        } else if ("PAYMENT_FAILED".equals(event.getEventType())) {
            notificationService.notifyCustomerAndAdmin(
                    "Payment Failed - Order #" + event.getOrderId(),
                    "Your payment could not be processed. Please retry checkout.\n\n" + body);
        }
    }
}
