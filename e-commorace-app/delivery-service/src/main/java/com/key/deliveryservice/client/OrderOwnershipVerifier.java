package com.key.deliveryservice.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Component
public class OrderOwnershipVerifier {

    private final RestTemplate restTemplate;
    private final String orderServiceUrl;
    private final String internalApiKey;

    public OrderOwnershipVerifier(
            RestTemplate restTemplate,
            @Value("${order.service.url:http://order-service:8083}") String orderServiceUrl,
            @Value("${app.internal-api-key:changeme-internal-key}") String internalApiKey) {
        this.restTemplate = restTemplate;
        this.orderServiceUrl = orderServiceUrl;
        this.internalApiKey = internalApiKey;
    }

    public boolean isOwnedByUser(Long orderId, String userId) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            ResponseEntity<Map> response = restTemplate.exchange(
                    orderServiceUrl + "/internal/orders/" + orderId,
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    Map.class);
            Map<?, ?> order = response.getBody();
            if (order == null || order.get("userId") == null) {
                return false;
            }
            return order.get("userId").toString().equals(userId);
        } catch (Exception ex) {
            return false;
        }
    }
}
