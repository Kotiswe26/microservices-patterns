package com.key.notificationservice.consumer;

import com.key.notificationservice.event.DeliveryEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "delivery-events",
            groupId = "notification-service-delivery",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.DeliveryEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleDeliveryEvent(DeliveryEvent event) {
        log.info("Delivery event received: type={}, orderId={}", event.getEventType(), event.getOrderId());

        String body = "Order ID: " + event.getOrderId()
                + "\nUser ID: " + event.getUserId()
                + "\nTracking: " + event.getTrackingNumber()
                + "\nStatus: " + event.getStatus();

        switch (event.getEventType()) {
            case "DELIVERY_CREATED" -> notificationService.notifyCustomerAndAdmin(
                    "Delivery Scheduled - Order #" + event.getOrderId(),
                    "Your delivery has been scheduled.\n\n" + body);
            case "DELIVERY_SHIPPED" -> {
                notificationService.notifyCustomerAndAdmin(
                        "Order Shipped - Order #" + event.getOrderId(),
                        "Your order has shipped.\n\n" + body);
                notificationService.sendSms("+10000000000",
                        "Order #" + event.getOrderId() + " shipped. Track: " + event.getTrackingNumber());
            }
            case "DELIVERY_DELIVERED" -> notificationService.notifyCustomerAndAdmin(
                    "Order Delivered - Order #" + event.getOrderId(),
                    "Your order has been delivered. Thank you for shopping with us!\n\n" + body);
            case "DELIVERY_FAILED" -> notificationService.notifyAdmin(
                    "Delivery Failed - Order #" + event.getOrderId(),
                    "Delivery creation failed and saga compensation may be required.\n\n" + body);
            default -> log.debug("No email template for delivery event type {}", event.getEventType());
        }
    }
}
