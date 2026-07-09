package com.key.notificationservice.consumer;

import com.key.notificationservice.event.UserEvent;
import com.key.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class UserEventConsumer {

    private final NotificationService notificationService;

    @KafkaListener(
            topics = "user-events",
            groupId = "notification-service-user",
            properties = {
                    "spring.json.value.default.type=com.key.notificationservice.event.UserEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void handleUserEvent(UserEvent event) {
        log.info("User event received: type={}, userId={}", event.getEventType(), event.getUserId());
        if ("CREATED".equals(event.getEventType())) {
            String body = "Hello " + event.getUsername() + ", your account has been created successfully.";
            notificationService.notifyCustomerAndAdmin(
                    "Welcome to E-Commerce",
                    body);
        }
    }
}
