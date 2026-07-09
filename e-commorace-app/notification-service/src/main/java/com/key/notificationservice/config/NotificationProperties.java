package com.key.notificationservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "notification.mail")
public class NotificationProperties {

    private String from = "kotiswe26@gmail.com";
    private String customerTo = "kotiswe26@gmail.com";
    private String adminTo = "kotiswe26@gmail.com";
    private boolean enabled = true;
}
