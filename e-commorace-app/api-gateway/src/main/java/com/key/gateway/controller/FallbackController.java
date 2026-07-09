package com.key.gateway.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * Fallback controller for handling circuit breaker failures.
 * Accepts any HTTP method so POST/PUT routed through the gateway do not return 405.
 */
@Slf4j
@RestController
@RequestMapping("/fallback")
public class FallbackController {

    /**
     * Circuit-breaker fallback endpoint for routes targeting user-service. Invoked by Spring
     * Cloud Gateway when user-service is unavailable or the breaker is open; delegates to
     * {@link #serviceUnavailable(String)} with the service name {@code "user-service"}.
     *
     * <pre>
     * Gateway circuit breaker open (user-service route)
     *     |
     *     v
     * forward to /fallback/user-service
     *     |
     *     v
     * serviceUnavailable("user-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/user-service")
    public ResponseEntity<Map<String, Object>> userServiceFallback() {
        return serviceUnavailable("user-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting cart-service. Invoked when
     * cart-service calls fail or the breaker opens; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (cart-service route)
     *     |
     *     v
     * forward to /fallback/cart-service
     *     |
     *     v
     * serviceUnavailable("cart-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/cart-service")
    public ResponseEntity<Map<String, Object>> cartServiceFallback() {
        return serviceUnavailable("cart-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting order-service. Invoked when
     * order-service is down or the breaker is open; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (order-service route)
     *     |
     *     v
     * forward to /fallback/order-service
     *     |
     *     v
     * serviceUnavailable("order-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/order-service")
    public ResponseEntity<Map<String, Object>> orderServiceFallback() {
        return serviceUnavailable("order-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting payment-service. Invoked when
     * payment-service is unreachable or the breaker opens; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (payment-service route)
     *     |
     *     v
     * forward to /fallback/payment-service
     *     |
     *     v
     * serviceUnavailable("payment-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/payment-service")
    public ResponseEntity<Map<String, Object>> paymentServiceFallback() {
        return serviceUnavailable("payment-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting invoice-service. Invoked when
     * invoice-service is unavailable or the breaker is open; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (invoice-service route)
     *     |
     *     v
     * forward to /fallback/invoice-service
     *     |
     *     v
     * serviceUnavailable("invoice-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/invoice-service")
    public ResponseEntity<Map<String, Object>> invoiceServiceFallback() {
        return serviceUnavailable("invoice-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting inventory-service. Invoked when
     * inventory-service is down or the breaker is open; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (inventory-service route)
     *     |
     *     v
     * forward to /fallback/inventory-service
     *     |
     *     v
     * serviceUnavailable("inventory-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/inventory-service")
    public ResponseEntity<Map<String, Object>> inventoryServiceFallback() {
        return serviceUnavailable("inventory-service");
    }

    /**
     * Circuit-breaker fallback endpoint for routes targeting delivery-service. Invoked when
     * delivery-service is unreachable or the breaker opens; returns a standardized unavailable response.
     *
     * <pre>
     * Gateway circuit breaker open (delivery-service route)
     *     |
     *     v
     * forward to /fallback/delivery-service
     *     |
     *     v
     * serviceUnavailable("delivery-service")
     *     |
     *     v
     * HTTP 503 + JSON error body
     * </pre>
     *
     * @return HTTP 503 Service Unavailable with a structured error payload
     */
    @RequestMapping("/delivery-service")
    public ResponseEntity<Map<String, Object>> deliveryServiceFallback() {
        return serviceUnavailable("delivery-service");
    }

    /**
     * Builds a consistent HTTP 503 Service Unavailable response for any downstream microservice
     * whose circuit breaker has tripped. Logs a warning, constructs a JSON map with
     * {@code status=error}, a human-readable message naming the unavailable service, and the
     * {@code service} identifier, then returns it as the response body.
     *
     * <pre>
     * service name (e.g. "order-service")
     *     |
     *     v
     * log.warn("{service} fallback triggered")
     *     |
     *     v
     * build Map: status="error"
     *     ....message="{service} is currently unavailable..."
     *     ....service=service
     *     |
     *     v
     * ResponseEntity.status(SERVICE_UNAVAILABLE).body(response)
     * </pre>
     *
     * @param service logical name of the unavailable downstream service
     * @return HTTP 503 with a JSON body describing the outage
     */
    private ResponseEntity<Map<String, Object>> serviceUnavailable(String service) {
        log.warn("{} fallback triggered", service);
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("message", service + " is currently unavailable. Please try again later.");
        response.put("service", service);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
    }
}
