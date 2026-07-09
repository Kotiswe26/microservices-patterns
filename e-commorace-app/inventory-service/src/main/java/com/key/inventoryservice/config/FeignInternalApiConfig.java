package com.key.inventoryservice.config;

import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FeignInternalApiConfig {

    @Bean
    public RequestInterceptor internalApiKeyInterceptor(
            @Value("${app.internal-api-key:changeme-internal-key}") String internalApiKey) {
        return template -> {
            if (template.url().contains("/internal/")) {
                template.header("X-Internal-Api-Key", internalApiKey);
            }
        };
    }
}
