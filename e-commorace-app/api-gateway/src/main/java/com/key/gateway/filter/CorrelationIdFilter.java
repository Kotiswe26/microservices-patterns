package com.key.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Global filter to add correlation ID to all requests for distributed tracing.
 * This filter generates a unique correlation ID for each request if not already present.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Component
public class CorrelationIdFilter implements GlobalFilter, Ordered {

    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    /**
     * Processes the incoming request and adds a correlation ID header if not present.
     * 
     * @param exchange the server web exchange
     * @param chain the gateway filter chain
     * @return Mono<Void> indicating completion of the filter chain
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String correlationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
        
        if (correlationId == null || correlationId.isEmpty()) {
            correlationId = UUID.randomUUID().toString();
            log.debug("Generated new correlation ID: {}", correlationId);
        } else {
            log.debug("Using existing correlation ID: {}", correlationId);
        }

        ServerWebExchange modifiedExchange = exchange.mutate()
            .request(exchange.getRequest().mutate()
                .header(CORRELATION_ID_HEADER, correlationId)
                .build())
            .build();

        return chain.filter(modifiedExchange);
    }

    /**
     * Returns the order of this filter in the filter chain.
     * Higher order means the filter is executed later.
     * 
     * @return the order value
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
