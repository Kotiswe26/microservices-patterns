package com.key.orderservice.service;

import com.key.orderservice.client.InventoryClient;
import com.key.orderservice.client.ProductResponse;
import com.key.orderservice.client.UserClient;
import com.key.orderservice.client.UserResponse;
import com.key.orderservice.dto.CreateOrderDto;
import com.key.orderservice.dto.OrderDto;
import com.key.orderservice.entity.Order;
import com.key.orderservice.entity.OrderItem;
import com.key.orderservice.entity.OrderStatus;
import com.key.orderservice.event.OrderEvent;
import com.key.orderservice.exception.ResourceNotFoundException;
import com.key.orderservice.mapper.OrderMapper;
import com.key.orderservice.outbox.OutboxService;
import com.key.orderservice.repository.OrderItemRepository;
import com.key.orderservice.repository.OrderRepository;
import com.key.orderservice.saga.SagaOrchestratorService;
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
 * Core service for order lifecycle management in the e-commerce platform.
 * Validates users and inventory, persists orders, publishes domain events via the outbox
 * pattern, and coordinates distributed saga steps through {@link SagaOrchestratorService}.
 * Companion {@code *Fallback} methods are invoked by Resilience4j when circuit breaker,
 * retry, bulkhead, or time limiter policies fail.
 *
 * <pre>
 * Order creation (high level)
 * .... Client request
 * ....   |
 * ....   v
 * .... Validate user (UserClient)
 * ....   |
 * ....   v
 * .... Validate & reserve stock (InventoryClient)
 * ....   |
 * ....   v
 * .... Persist order + items
 * ....   |
 * ....   v
 * .... Enqueue ORDER_CREATED event (Outbox)
 * ....   |
 * ....   v
 * .... Start saga (SagaOrchestratorService)
 * </pre>
 *
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderMapper orderMapper;
    private final OutboxService outboxService;
    private final UserClient userClient;
    private final InventoryClient inventoryClient;
    private final SagaOrchestratorService sagaOrchestratorService;

    /**
     * Creates a new order after validating the user, checking stock, reserving inventory,
     * persisting the order and line items, publishing an ORDER_CREATED outbox event, and
     * notifying the saga orchestrator that the order was created.
     *
     * @param createOrderDto the order creation payload containing user ID and line items
     * @return a completed future with the persisted order mapped to {@link OrderDto}
     * @throws ResourceNotFoundException if the user or any product is not found
     * @throws IllegalArgumentException if the user is inactive or stock is insufficient
     *
     * <pre>
     * createOrder flow
     * .... Receive CreateOrderDto
     * ....   |
     * ....   v
     * .... userClient.getUserById -----> null? throw ResourceNotFoundException
     * ....   |
     * ....   v
     * .... user.active == false? -----> throw IllegalArgumentException
     * ....   |
     * ....   v
     * .... For each item: inventoryClient.getProductById
     * ....   |              |
     * ....   |              +--> insufficient stock? throw IllegalArgumentException
     * ....   v
     * .... For each item: inventoryClient.reserveStock
     * ....   |
     * ....   v
     * .... Save order entity, save items, recalculate totalAmount
     * ....   |
     * ....   v
     * .... outboxService.enqueueOrderEvent(ORDER_CREATED)
     * ....   |
     * ....   v
     * .... sagaOrchestratorService.onOrderCreated(orderId)
     * ....   |
     * ....   v
     * .... Return OrderDto (with items loaded)
     * </pre>
     */
    @Transactional
    public CompletableFuture<OrderDto> createOrder(CreateOrderDto createOrderDto) {
        log.info("Creating new order for user ID: {}", createOrderDto.getUserId());
        

        // 1. Validate user exists and is active
        UserResponse user = userClient.getUserById(createOrderDto.getUserId());
        if (user == null) {
            throw new ResourceNotFoundException("User not found with ID: " + createOrderDto.getUserId());
        }
        if (Boolean.FALSE.equals(user.getActive())) {
            throw new IllegalArgumentException("User account is not active: " + createOrderDto.getUserId());
        }

        // 2. Validate stock availability for each item
        for (var item : createOrderDto.getItems()) {
            ProductResponse product = inventoryClient.getProductById(item.getProductId());
            if (product == null) {
                throw new ResourceNotFoundException("Product not found with ID: " + item.getProductId());
            }
            if (product.getAvailableQuantity() < item.getQuantity()) {
                throw new IllegalArgumentException("Insufficient stock for product: " + item.getProductId()
                        + ". Available: " + product.getAvailableQuantity());
            }
        }

        // 3. Reserve stock for each item
        for (var item : createOrderDto.getItems()) {
            inventoryClient.reserveStock(item.getProductId(), item.getQuantity());
        }
        Order order = orderMapper.toEntity(createOrderDto);
        Order savedOrder = orderRepository.save(order);
        
        double totalAmount = 0.0;
        for (var itemDto : createOrderDto.getItems()) {
            OrderItem item = orderMapper.toEntity(itemDto, savedOrder);
            OrderItem savedItem = orderItemRepository.save(item);
            totalAmount += savedItem.getTotalPrice();
        }
        
        savedOrder.setTotalAmount(totalAmount);
        savedOrder = orderRepository.save(savedOrder);
        
        // Publish order created event
        OrderEvent event = OrderEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("ORDER_CREATED")
            .orderId(savedOrder.getId())
            .orderNumber(savedOrder.getOrderNumber())
            .userId(savedOrder.getUserId())
            .status(savedOrder.getStatus().name())
            .totalAmount(savedOrder.getTotalAmount())
            .timestamp(LocalDateTime.now())
            .build();
        outboxService.enqueueOrderEvent(event);
        sagaOrchestratorService.onOrderCreated(savedOrder.getId());
        
        log.info("Order created successfully with ID: {}", savedOrder.getId());
        Order orderWithItems = orderRepository.findByIdWithItems(savedOrder.getId())
            .orElse(savedOrder);
        return CompletableFuture.completedFuture(orderMapper.toDto(orderWithItems));
    }

    /**
     * Resilience4j fallback for {@link #createOrder(CreateOrderDto)}.
     * Invoked when the primary method fails due to circuit breaker open state, exhausted
     * retries, bulkhead rejection, or time limiter timeout. Logs the failure and returns
     * a completed future with {@code null} instead of propagating the exception.
     *
     * @param createOrderDto the original order creation payload passed to the failed call
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * createOrderFallback flow
     * .... createOrder fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<OrderDto> createOrderFallback(CreateOrderDto createOrderDto, Exception exception) {
        log.error("Fallback triggered for create order: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Loads a single order by primary key, eagerly fetching its line items, and maps the
     * entity to {@link OrderDto}.
     *
     * @param id the order primary key
     * @return a completed future with the order DTO
     * @throws ResourceNotFoundException if no order exists for the given ID
     *
     * <pre>
     * getOrderById flow
     * .... Receive order id
     * ....   |
     * ....   v
     * .... orderRepository.findByIdWithItems(id)
     * ....   |
     * ....   +--> empty? throw ResourceNotFoundException
     * ....   v
     * .... orderMapper.toDto(order)
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(dto)
     * </pre>
     */
    public CompletableFuture<OrderDto> getOrderById(Long id) {
        log.info("Fetching order by ID: {}", id);
        Order order = orderRepository.findByIdWithItems(id)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + id));
        return CompletableFuture.completedFuture(orderMapper.toDto(order));
    }

    /**
     * Resilience4j fallback for {@link #getOrderById(Long)}.
     * Invoked when resilience policies prevent the primary lookup from completing.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param id the order ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * getOrderFallback flow
     * .... getOrderById fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<OrderDto> getOrderFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get order: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Loads a single order by its human-readable order number and maps it to {@link OrderDto}.
     * Does not eagerly load line items (uses the standard findByOrderNumber query).
     *
     * @param orderNumber the unique order number string
     * @return a completed future with the order DTO
     * @throws ResourceNotFoundException if no order matches the order number
     *
     * <pre>
     * getOrderByOrderNumber flow
     * .... Receive orderNumber
     * ....   |
     * ....   v
     * .... orderRepository.findByOrderNumber(orderNumber)
     * ....   |
     * ....   +--> empty? throw ResourceNotFoundException
     * ....   v
     * .... orderMapper.toDto(order)
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(dto)
     * </pre>
     */
    public CompletableFuture<OrderDto> getOrderByOrderNumber(String orderNumber) {
        log.info("Fetching order by order number: {}", orderNumber);
        Order order = orderRepository.findByOrderNumber(orderNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found with order number: " + orderNumber));
        return CompletableFuture.completedFuture(orderMapper.toDto(order));
    }

    /**
     * Resilience4j fallback for {@link #getOrderByOrderNumber(String)}.
     * Invoked when the primary lookup fails under resilience policy constraints.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param orderNumber the order number that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * getOrderByNumberFallback flow
     * .... getOrderByOrderNumber fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<OrderDto> getOrderByNumberFallback(String orderNumber, Exception exception) {
        log.error("Fallback triggered for get order by number: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves all orders belonging to a specific user, including line items, and maps
     * each entity to {@link OrderDto}.
     *
     * @param userId the owning user's primary key
     * @return a completed future with a list of order DTOs (possibly empty)
     *
     * <pre>
     * getOrdersByUserId flow
     * .... Receive userId
     * ....   |
     * ....   v
     * .... orderRepository.findByUserIdWithItems(userId)
     * ....   |
     * ....   v
     * .... Stream orders -> orderMapper.toDto
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(list)
     * </pre>
     */
    public CompletableFuture<List<OrderDto>> getOrdersByUserId(Long userId) {
        log.info("Fetching orders for user ID: {}", userId);
        List<Order> orders = orderRepository.findByUserIdWithItems(userId);
        List<OrderDto> orderDtos = orders.stream()
            .map(orderMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(orderDtos);
    }

    /**
     * Retrieves every order in the system (admin operation) and maps each to {@link OrderDto}.
     * Does not eagerly load line items.
     *
     * @return a completed future with all order DTOs
     *
     * <pre>
     * getAllOrders flow
     * .... Log "Fetching all orders"
     * ....   |
     * ....   v
     * .... orderRepository.findAll()
     * ....   |
     * ....   v
     * .... Stream -> orderMapper.toDto
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(list)
     * </pre>
     */
    public CompletableFuture<List<OrderDto>> getAllOrders() {
        log.info("Fetching all orders");
        List<OrderDto> orderDtos = orderRepository.findAll().stream()
            .map(orderMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(orderDtos);
    }

    /**
     * Resilience4j fallback for {@link #getAllOrders()}.
     * Invoked when the admin list query fails under resilience policy constraints.
     * Logs the failure and returns an empty list wrapped in a completed future.
     *
     * @param exception the exception that triggered the fallback
     * @return a completed future containing an empty list
     *
     * <pre>
     * getAllOrdersFallback flow
     * .... getAllOrders fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(List.of())
     * </pre>
     */
    public CompletableFuture<List<OrderDto>> getAllOrdersFallback(Exception exception) {
        log.error("Fallback triggered for get all orders: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Resilience4j fallback for {@link #getOrdersByUserId(Long)}.
     * Invoked when the user-scoped order query fails under resilience policy constraints.
     * Logs the failure and returns an empty list wrapped in a completed future.
     *
     * @param userId the user ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing an empty list
     *
     * <pre>
     * getUserOrdersFallback flow
     * .... getOrdersByUserId fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(List.of())
     * </pre>
     */
    public CompletableFuture<List<OrderDto>> getUserOrdersFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for get user orders: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Updates an order's status, persists the change, evicts the order cache entry, and
     * publishes an outbox event whose type reflects the new status (e.g. ORDER_SHIPPED).
     *
     * @param id the order primary key
     * @param status the new {@link OrderStatus} value
     * @return a completed future with the updated order DTO (including items)
     * @throws ResourceNotFoundException if the order does not exist
     *
     * <pre>
     * updateOrderStatus flow
     * .... Receive id + status
     * ....   |
     * ....   v
     * .... findByIdWithItems(id) -----> empty? throw ResourceNotFoundException
     * ....   |
     * ....   v
     * .... order.setStatus(status); save
     * ....   |
     * ....   v
     * .... Build OrderEvent (ORDER_{status})
     * ....   |
     * ....   v
     * .... outboxService.enqueueOrderEvent(event)
     * ....   |
     * ....   v
     * .... Reload order with items -> return OrderDto
     * </pre>
     */
    @Transactional
    @CacheEvict(value = "order-cache", key = "#id")
    public CompletableFuture<OrderDto> updateOrderStatus(Long id, OrderStatus status) {
        log.info("Updating order status for ID: {} to {}", id, status);
        Order order = orderRepository.findByIdWithItems(id)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + id));
        
        order.setStatus(status);
        orderRepository.save(order);
        
        // Publish order status update event
        OrderEvent event = OrderEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("ORDER_" + status.name())
            .orderId(order.getId())
            .orderNumber(order.getOrderNumber())
            .userId(order.getUserId())
            .status(order.getStatus().name())
            .totalAmount(order.getTotalAmount())
            .timestamp(LocalDateTime.now())
            .build();
        outboxService.enqueueOrderEvent(event);
        
        log.info("Order status updated successfully");
        Order orderWithItems = orderRepository.findByIdWithItems(id).orElse(order);
        return CompletableFuture.completedFuture(orderMapper.toDto(orderWithItems));
    }

    /**
     * Resilience4j fallback for {@link #updateOrderStatus(Long, OrderStatus)}.
     * Invoked when the status update fails under resilience policy constraints.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param id the order ID that was being updated
     * @param status the status that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * updateOrderStatusFallback flow
     * .... updateOrderStatus fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<OrderDto> updateOrderStatusFallback(Long id, OrderStatus status, Exception exception) {
        log.error("Fallback triggered for update order status: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Cancels an order by delegating to {@link #updateOrderStatus(Long, OrderStatus)} with
     * {@link OrderStatus#CANCELLED}. Evicts the cached order entry for the given ID.
     *
     * @param id the order primary key
     * @return a completed future with the cancelled order DTO
     *
     * <pre>
     * cancelOrder flow
     * .... Receive order id
     * ....   |
     * ....   v
     * .... updateOrderStatus(id, CANCELLED)
     * ....   |
     * ....   v
     * .... Return resulting OrderDto future
     * </pre>
     */
    @Transactional
    @CacheEvict(value = "order-cache", key = "#id")
    public CompletableFuture<OrderDto> cancelOrder(Long id) {
        log.info("Cancelling order with ID: {}", id);
        return updateOrderStatus(id, OrderStatus.CANCELLED);
    }

    /**
     * Cancels an order as part of saga compensation. Idempotent for terminal states:
     * if the order is already {@link OrderStatus#CANCELLED} or {@link OrderStatus#DELIVERED},
     * returns the current order without attempting another status change.
     *
     * @param id the order primary key
     * @return a completed future with the order DTO (unchanged or cancelled)
     * @throws ResourceNotFoundException if the order does not exist
     *
     * <pre>
     * cancelOrderForCompensation flow
     * .... Receive order id
     * ....   |
     * ....   v
     * .... findByIdWithItems(id) -----> empty? throw ResourceNotFoundException
     * ....   |
     * ....   v
     * .... status == CANCELLED or DELIVERED?
     * ....   |
     * ....   +--> yes: return current OrderDto (no-op)
     * ....   |
     * ....   v (no)
     * .... cancelOrder(id)
     * </pre>
     */
    @Transactional
    @CacheEvict(value = "order-cache", key = "#id")
    public CompletableFuture<OrderDto> cancelOrderForCompensation(Long id) {
        Order order = orderRepository.findByIdWithItems(id)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + id));
        if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.DELIVERED) {
            log.info("Order {} already terminal ({}), skipping cancel for compensation", id, order.getStatus());
            return CompletableFuture.completedFuture(orderMapper.toDto(order));
        }
        return cancelOrder(id);
    }

    /**
     * Resilience4j fallback for {@link #cancelOrder(Long)}.
     * Invoked when order cancellation fails under resilience policy constraints.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param id the order ID that was being cancelled
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * cancelOrderFallback flow
     * .... cancelOrder fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<OrderDto> cancelOrderFallback(Long id, Exception exception) {
        log.error("Fallback triggered for cancel order: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
