package com.key.deliveryservice.service;

import com.key.deliveryservice.dto.CreateDeliveryDto;
import com.key.deliveryservice.dto.DeliveryDto;
import com.key.deliveryservice.entity.Delivery;
import com.key.deliveryservice.entity.DeliveryStatus;
import com.key.deliveryservice.event.DeliveryEvent;
import com.key.deliveryservice.exception.ResourceNotFoundException;
import com.key.deliveryservice.mapper.DeliveryMapper;
import com.key.deliveryservice.producer.DeliveryEventProducer;
import com.key.deliveryservice.repository.DeliveryRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Service class for delivery operations.
 * Implements business logic for delivery management with resilience patterns.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryService {

    private final DeliveryRepository deliveryRepository;
    private final DeliveryMapper deliveryMapper;
    private final DeliveryEventProducer deliveryEventProducer;

    /**
     * Creates a new delivery from the supplied DTO, persists it to the database,
     * publishes a {@code DELIVERY_CREATED} domain event, and returns the created delivery as a DTO.
     *
     * <pre>
     * CreateDeliveryDto
     *       |
     *       v
     * deliveryMapper.toEntity()
     *       |
     *       v
     * deliveryRepository.save()
     *       |
     *       v
     * build DeliveryEvent (DELIVERY_CREATED)
     *       |
     *       v
     * deliveryEventProducer.publishDeliveryEvent()
     *       |
     *       v
     * deliveryMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param createDeliveryDto the delivery creation data
     * @return a completed future containing the {@link DeliveryDto} of the created delivery
     */
    @Transactional
    public CompletableFuture<DeliveryDto> createDelivery(CreateDeliveryDto createDeliveryDto) {
        log.info("Creating new delivery for order ID: {}", createDeliveryDto.getOrderId());
        
        Delivery delivery = deliveryMapper.toEntity(createDeliveryDto);
        Delivery savedDelivery = deliveryRepository.save(delivery);
        
        // Publish delivery created event
        DeliveryEvent event = DeliveryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("DELIVERY_CREATED")
            .deliveryId(savedDelivery.getId())
            .trackingNumber(savedDelivery.getTrackingNumber())
            .orderId(savedDelivery.getOrderId())
            .userId(savedDelivery.getUserId())
            .status(savedDelivery.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        deliveryEventProducer.publishDeliveryEvent(event);
        
        log.info("Delivery created successfully with ID: {}", savedDelivery.getId());
        return CompletableFuture.completedFuture(deliveryMapper.toDto(savedDelivery));
    }

    /**
     * Resilience4j fallback invoked when {@link #createDelivery(CreateDeliveryDto)} fails
     * due to circuit breaker, timeout, or other fault conditions. Logs the error and
     * returns a completed future with a {@code null} delivery DTO.
     *
     * <pre>
     * createDelivery() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param createDeliveryDto the delivery creation data that triggered the failed call
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<DeliveryDto> createDeliveryFallback(CreateDeliveryDto createDeliveryDto, Exception exception) {
        log.error("Fallback triggered for create delivery: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single delivery by its primary key. Results are cached under
     * {@code delivery-cache}. Protected by circuit breaker, retry, bulkhead, and time limiter.
     * Throws {@link ResourceNotFoundException} when no delivery exists for the given ID.
     *
     * <pre>
     * Long id
     *       |
     *       v
     * @Cacheable check (delivery-cache)
     *       |
     *       v
     * deliveryRepository.findById(id)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * deliveryMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param id the delivery ID
     * @return a completed future containing the {@link DeliveryDto} for the delivery
     */
    @Cacheable(value = "delivery-cache", key = "#id")
    @CircuitBreaker(name = "delivery-service", fallbackMethod = "getDeliveryFallback")
    @Retry(name = "delivery-service")
    @Bulkhead(name = "delivery-service")
    @TimeLimiter(name = "delivery-service")
    public CompletableFuture<DeliveryDto> getDeliveryById(Long id) {
        log.info("Fetching delivery by ID: {}", id);
        Delivery delivery = deliveryRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with ID: " + id));
        return CompletableFuture.completedFuture(deliveryMapper.toDto(delivery));
    }

    /**
     * Resilience4j fallback invoked when {@link #getDeliveryById(Long)} fails.
     * Logs the error and returns a completed future with a {@code null} delivery DTO.
     *
     * <pre>
     * getDeliveryById() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the delivery ID that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<DeliveryDto> getDeliveryFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get delivery: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single delivery by its tracking number.
     * Protected by circuit breaker, retry, bulkhead, and time limiter.
     * Throws {@link ResourceNotFoundException} when no delivery matches the tracking number.
     *
     * <pre>
     * String trackingNumber
     *       |
     *       v
     * deliveryRepository.findByTrackingNumber(trackingNumber)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * deliveryMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param trackingNumber the unique shipment tracking number
     * @return a completed future containing the {@link DeliveryDto} for the delivery
     */
    @CircuitBreaker(name = "delivery-service", fallbackMethod = "getDeliveryByTrackingFallback")
    @Retry(name = "delivery-service")
    @Bulkhead(name = "delivery-service")
    @TimeLimiter(name = "delivery-service")
    public CompletableFuture<DeliveryDto> getDeliveryByTrackingNumber(String trackingNumber) {
        log.info("Fetching delivery by tracking number: {}", trackingNumber);
        Delivery delivery = deliveryRepository.findByTrackingNumber(trackingNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with tracking number: " + trackingNumber));
        return CompletableFuture.completedFuture(deliveryMapper.toDto(delivery));
    }

    /**
     * Resilience4j fallback invoked when {@link #getDeliveryByTrackingNumber(String)} fails.
     * Logs the error and returns a completed future with a {@code null} delivery DTO.
     *
     * <pre>
     * getDeliveryByTrackingNumber() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param trackingNumber the tracking number that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<DeliveryDto> getDeliveryByTrackingFallback(String trackingNumber, Exception exception) {
        log.error("Fallback triggered for get delivery by tracking: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves all deliveries associated with a given order ID, maps each entity to a DTO,
     * and returns the collection wrapped in a completed future.
     *
     * <pre>
     * Long orderId
     *       |
     *       v
     * deliveryRepository.findByOrderId(orderId)
     *       |
     *       v
     * stream().map(deliveryMapper::toDto).collect()
     *       |
     *       v
     * CompletableFuture.completedFuture(deliveryDtos)
     * </pre>
     *
     * @param orderId the order ID whose deliveries should be retrieved
     * @return a completed future containing a list of {@link DeliveryDto} (possibly empty)
     */
    public CompletableFuture<List<DeliveryDto>> getDeliveriesByOrderId(Long orderId) {
        log.info("Fetching deliveries for order ID: {}", orderId);
        List<Delivery> deliveries = deliveryRepository.findByOrderId(orderId);
        List<DeliveryDto> deliveryDtos = deliveries.stream()
            .map(deliveryMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(deliveryDtos);
    }

    /**
     * Resilience4j fallback invoked when order-delivery retrieval fails.
     * Logs the error and returns a completed future with an empty list.
     *
     * <pre>
     * getDeliveriesByOrderId() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(List.of())
     * </pre>
     *
     * @param orderId the order ID that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing an empty list
     */
    public CompletableFuture<List<DeliveryDto>> getOrderDeliveriesFallback(Long orderId, Exception exception) {
        log.error("Fallback triggered for get order deliveries: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Retrieves all deliveries belonging to a given user ID, maps each entity to a DTO,
     * and returns the collection. Protected by circuit breaker, retry, bulkhead, and time limiter.
     *
     * <pre>
     * Long userId
     *       |
     *       v
     * deliveryRepository.findByUserId(userId)
     *       |
     *       v
     * stream().map(deliveryMapper::toDto).collect()
     *       |
     *       v
     * CompletableFuture.completedFuture(deliveryDtos)
     * </pre>
     *
     * @param userId the user ID whose deliveries should be retrieved
     * @return a completed future containing a list of {@link DeliveryDto} (possibly empty)
     */
    @CircuitBreaker(name = "delivery-service", fallbackMethod = "getUserDeliveriesFallback")
    @Retry(name = "delivery-service")
    @Bulkhead(name = "delivery-service")
    @TimeLimiter(name = "delivery-service")
    public CompletableFuture<List<DeliveryDto>> getDeliveriesByUserId(Long userId) {
        log.info("Fetching deliveries for user ID: {}", userId);
        List<Delivery> deliveries = deliveryRepository.findByUserId(userId);
        List<DeliveryDto> deliveryDtos = deliveries.stream()
            .map(deliveryMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(deliveryDtos);
    }

    /**
     * Resilience4j fallback invoked when user-delivery retrieval fails.
     * Logs the error and returns a completed future with an empty list.
     *
     * <pre>
     * getDeliveriesByUserId() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(List.of())
     * </pre>
     *
     * @param userId the user ID that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing an empty list
     */
    public CompletableFuture<List<DeliveryDto>> getUserDeliveriesFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for get user deliveries: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Updates the status of an existing delivery, sets the actual delivery date when status
     * is {@link DeliveryStatus#DELIVERED}, persists the change, evicts cache, publishes a
     * status-specific domain event, and returns the updated DTO.
     * Throws {@link ResourceNotFoundException} when the delivery does not exist.
     *
     * <pre>
     * Long id, DeliveryStatus status
     *       |
     *       v
     * deliveryRepository.findById(id)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * delivery.setStatus(status)
     *       |
     *       v
     * status == DELIVERED? .... yes ....> setActualDeliveryDate(now)
     *       |
     *       v
     * deliveryRepository.save()
     *       |
     *       v
     * @CacheEvict (delivery-cache)
     *       |
     *       v
     * build DeliveryEvent (DELIVERY_{status})
     *       |
     *       v
     * deliveryEventProducer.publishDeliveryEvent()
     *       |
     *       v
     * deliveryMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param id the delivery ID to update
     * @param status the new {@link DeliveryStatus} value
     * @return a completed future containing the updated {@link DeliveryDto}
     */
    @Transactional
    @CacheEvict(value = "delivery-cache", key = "#id")
    @CircuitBreaker(name = "delivery-service", fallbackMethod = "updateDeliveryStatusFallback")
    @Retry(name = "delivery-service")
    @Bulkhead(name = "delivery-service")
    @TimeLimiter(name = "delivery-service")
    public CompletableFuture<DeliveryDto> updateDeliveryStatus(Long id, DeliveryStatus status) {
        log.info("Updating delivery status for ID: {} to {}", id, status);
        Delivery delivery = deliveryRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with ID: " + id));
        
        delivery.setStatus(status);
        
        if (status == DeliveryStatus.DELIVERED) {
            delivery.setActualDeliveryDate(LocalDateTime.now());
        }
        
        Delivery updatedDelivery = deliveryRepository.save(delivery);
        
        // Publish delivery status update event
        DeliveryEvent event = DeliveryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("DELIVERY_" + status.name())
            .deliveryId(updatedDelivery.getId())
            .trackingNumber(updatedDelivery.getTrackingNumber())
            .orderId(updatedDelivery.getOrderId())
            .userId(updatedDelivery.getUserId())
            .status(updatedDelivery.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        deliveryEventProducer.publishDeliveryEvent(event);
        
        log.info("Delivery status updated successfully");
        return CompletableFuture.completedFuture(deliveryMapper.toDto(updatedDelivery));
    }

    /**
     * Resilience4j fallback invoked when {@link #updateDeliveryStatus(Long, DeliveryStatus)} fails.
     * Logs the error and returns a completed future with a {@code null} delivery DTO.
     *
     * <pre>
     * updateDeliveryStatus() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the delivery ID that was requested to be updated
     * @param status the status that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<DeliveryDto> updateDeliveryStatusFallback(Long id, DeliveryStatus status, Exception exception) {
        log.error("Fallback triggered for update delivery status: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
