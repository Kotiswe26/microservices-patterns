package com.key.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

/**
 * Configuration class for API Gateway.
 * Provides custom key resolver for rate limiting based on user IP address.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Configuration
public class GatewayConfig {

    /**
     * Creates a key resolver that uses the user's IP address for rate limiting.
     * This ensures that rate limiting is applied per IP address.
     * 
     * @return KeyResolver that resolves to the user's IP address
     */
    @Bean
    public KeyResolver userKeyResolver() {
        return exchange -> Mono.just(
            exchange.getRequest().getRemoteAddress() != null 
                ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress() 
                : "anonymous"
        );
    }
}
