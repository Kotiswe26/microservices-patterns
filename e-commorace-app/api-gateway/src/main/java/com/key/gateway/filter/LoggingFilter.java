package com.key.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Global filter for logging all incoming requests and outgoing responses.
 * This filter logs request details including path, method, and correlation ID.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Component
public class LoggingFilter implements GlobalFilter, Ordered {

    /**
     * Logs the incoming request details before passing it to the next filter.
     * 
     * @param exchange the server web exchange
     * @param chain the gateway filter chain
     * @return Mono<Void> indicating completion of the filter chain
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
        String path = exchange.getRequest().getPath().value();
        String method = exchange.getRequest().getMethod().name();

        log.info("Incoming Request - CorrelationId: {}, Method: {}, Path: {}", correlationId, method, path);

        return chain.filter(exchange).then(Mono.fromRunnable(() -> {
            int statusCode = exchange.getResponse().getStatusCode() != null 
                ? exchange.getResponse().getStatusCode().value() 
                : 0;
            log.info("Outgoing Response - CorrelationId: {}, Status: {}", correlationId, statusCode);
        }));
    }

    /**
     * Returns the order of this filter in the filter chain.
     * 
     * @return the order value
     */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
