package com.key.notificationservice.consumer;

import com.key.notificationservice.event.OrderEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "order-events",
            groupId = "notification-service-order",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.OrderEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleOrderEvent(OrderEvent event) {
        log.info("Order event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        String orderRef = event.getOrderNumber() != null ? event.getOrderNumber() : "Order #" + event.getOrderId();
        String body = "Order reference: " + orderRef
                + "\nOrder ID: " + event.getOrderId()
                + "\nUser ID: " + event.getUserId()
                + "\nStatus: " + event.getStatus()
                + "\nTotal: " + event.getTotalAmount();

        switch (event.getEventType()) {
            case "ORDER_CREATED" -> notificationService.notifyCustomerAndAdmin(
                    "Order Placed - " + orderRef,
                    "Thank you for your order.\n\n" + body);
            case "ORDER_CONFIRMED" -> notificationService.notifyCustomerAndAdmin(
                    "Order Confirmed - " + orderRef,
                    "Your order has been confirmed and payment was successful.\n\n" + body);
            case "ORDER_CANCELLED" -> notificationService.notifyCustomerAndAdmin(
                    "Order Cancelled - " + orderRef,
                    "Your order was cancelled. Reserved stock has been released.\n\n" + body);
            case "ORDER_PROCESSING", "ORDER_SHIPPED", "ORDER_DELIVERED" -> notificationService.notifyCustomerAndAdmin(
                    "Order Update - " + orderRef,
                    "Your order status is now: " + event.getStatus() + "\n\n" + body);
            default -> log.debug("No email template for order event type {}", event.getEventType());
        }
    }
}
