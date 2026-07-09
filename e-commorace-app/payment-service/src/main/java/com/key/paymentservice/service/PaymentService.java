package com.key.paymentservice.service;

import com.key.paymentservice.dto.CreatePaymentDto;
import com.key.paymentservice.dto.PaymentDto;
import com.key.paymentservice.entity.Payment;
import com.key.paymentservice.entity.PaymentStatus;
import com.key.paymentservice.event.PaymentEvent;
import com.key.paymentservice.exception.ResourceNotFoundException;
import com.key.paymentservice.mapper.PaymentMapper;
import com.key.paymentservice.producer.PaymentEventProducer;
import com.key.paymentservice.repository.PaymentRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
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
 * Core service for payment lifecycle management in the e-commerce platform.
 * Persists payments, simulates gateway processing, publishes Kafka payment events, and
 * supports saga compensation refunds. Read and refund operations are protected by
 * Resilience4j circuit breaker, retry, bulkhead, and time limiter annotations; companion
 * {@code *Fallback} methods handle degraded responses when those policies trip.
 *
 * <pre>
 * Payment creation (high level)
 * .... CreatePaymentDto
 * ....   |
 * ....   v
 * .... Persist payment (PENDING)
 * ....   |
 * ....   v
 * .... processPayment (gateway simulation)
 * ....   |
 * ....   v
 * .... Update status COMPLETED or FAILED
 * ....   |
 * ....   v
 * .... Publish PAYMENT_COMPLETED / PAYMENT_FAILED event
 * </pre>
 *
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final PaymentEventProducer paymentEventProducer;

    @Value("${saga.simulate-payment-failure:false}")
    private boolean simulatePaymentFailure;

    /**
     * Creates and processes a new payment for an order. Persists the entity, runs
     * {@link #processPayment(Payment)} to determine success or failure, updates status,
     * and publishes a PAYMENT_COMPLETED or PAYMENT_FAILED Kafka event.
     *
     * @param createPaymentDto the payment creation payload
     * @return a completed future with the resulting {@link PaymentDto}
     *
     * <pre>
     * createPayment flow
     * .... Receive CreatePaymentDto
     * ....   |
     * ....   v
     * .... paymentMapper.toEntity -> paymentRepository.save
     * ....   |
     * ....   v
     * .... processPayment(savedPayment)
     * ....   |
     * ....   v
     * .... Set status COMPLETED or FAILED; save again
     * ....   |
     * ....   v
     * .... Build PaymentEvent; paymentEventProducer.publish
     * ....   |
     * ....   v
     * .... Return paymentMapper.toDto(savedPayment)
     * </pre>
     */
    @Transactional
    public CompletableFuture<PaymentDto> createPayment(CreatePaymentDto createPaymentDto) {
        log.info("Creating new payment for order ID: {}", createPaymentDto.getOrderId());
        
        Payment payment = paymentMapper.toEntity(createPaymentDto);
        Payment savedPayment = paymentRepository.save(payment);
        
        // Simulate payment processing
        boolean paymentSuccessful = processPayment(savedPayment);
        savedPayment.setStatus(paymentSuccessful ? PaymentStatus.COMPLETED : PaymentStatus.FAILED);
        savedPayment = paymentRepository.save(savedPayment);
        
        // Publish payment event
        PaymentEvent event = PaymentEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType(paymentSuccessful ? "PAYMENT_COMPLETED" : "PAYMENT_FAILED")
            .paymentId(savedPayment.getId())
            .transactionId(savedPayment.getTransactionId())
            .orderId(savedPayment.getOrderId())
            .userId(savedPayment.getUserId())
            .amount(savedPayment.getAmount())
            .status(savedPayment.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        paymentEventProducer.publishPaymentEvent(event);
        
        log.info("Payment created successfully with ID: {}", savedPayment.getId());
        return CompletableFuture.completedFuture(paymentMapper.toDto(savedPayment));
    }

    /**
     * Resilience4j fallback for {@link #createPayment(CreatePaymentDto)}.
     * Invoked when the primary payment creation fails due to circuit breaker open state,
     * exhausted retries, bulkhead rejection, or time limiter timeout. Logs the failure
     * and returns a completed future with {@code null}.
     *
     * @param createPaymentDto the original payload passed to the failed call
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * createPaymentFallback flow
     * .... createPayment fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<PaymentDto> createPaymentFallback(CreatePaymentDto createPaymentDto, Exception exception) {
        log.error("Fallback triggered for create payment: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Simulates payment gateway processing. Returns {@code false} when the
     * {@code saga.simulate-payment-failure} property is enabled; otherwise always succeeds.
     * In production this would integrate with an external payment provider.
     *
     * @param payment the payment entity being processed
     * @return {@code true} if payment succeeds, {@code false} if simulated failure
     *
     * <pre>
     * processPayment flow
     * .... simulatePaymentFailure == true?
     * ....   |
     * ....   +--> yes: log warning -> return false
     * ....   |
     * ....   v (no)
     * .... return true
     * </pre>
     */
    private boolean processPayment(Payment payment) {
        if (simulatePaymentFailure) {
            log.warn("Simulated payment failure for order {}", payment.getOrderId());
            return false;
        }
        return true;
    }

    /**
     * Retrieves a payment by primary key with Spring Cache lookup. Protected by Resilience4j
     * circuit breaker, retry, bulkhead, and time limiter on the {@code payment-service} instance.
     *
     * @param id the payment primary key
     * @return a completed future with the {@link PaymentDto}
     * @throws ResourceNotFoundException if no payment exists for the ID
     *
     * <pre>
     * getPaymentById flow
     * .... @Cacheable check (payment-cache, key=id)
     * ....   |
     * ....   v
     * .... paymentRepository.findById(id)
     * ....   |
     * ....   +--> empty? throw ResourceNotFoundException
     * ....   v
     * .... paymentMapper.toDto -> return future
     * </pre>
     */
    @Cacheable(value = "payment-cache", key = "#id")
    @CircuitBreaker(name = "payment-service", fallbackMethod = "getPaymentFallback")
    @Retry(name = "payment-service")
    @Bulkhead(name = "payment-service")
    @TimeLimiter(name = "payment-service")
    public CompletableFuture<PaymentDto> getPaymentById(Long id) {
        log.info("Fetching payment by ID: {}", id);
        Payment payment = paymentRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Payment not found with ID: " + id));
        return CompletableFuture.completedFuture(paymentMapper.toDto(payment));
    }

    /**
     * Resilience4j fallback for {@link #getPaymentById(Long)}.
     * Invoked when resilience policies prevent the cached lookup from completing.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param id the payment ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * getPaymentFallback flow
     * .... getPaymentById fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<PaymentDto> getPaymentFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get payment: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a payment by its unique transaction ID. Protected by Resilience4j policies
     * on the {@code payment-service} instance with fallback to
     * {@link #getPaymentByTransactionFallback(String, Exception)}.
     *
     * @param transactionId the external transaction identifier
     * @return a completed future with the {@link PaymentDto}
     * @throws ResourceNotFoundException if no payment matches the transaction ID
     *
     * <pre>
     * getPaymentByTransactionId flow
     * .... Receive transactionId
     * ....   |
     * ....   v
     * .... paymentRepository.findByTransactionId(transactionId)
     * ....   |
     * ....   +--> empty? throw ResourceNotFoundException
     * ....   v
     * .... paymentMapper.toDto -> return future
     * </pre>
     */
    @CircuitBreaker(name = "payment-service", fallbackMethod = "getPaymentByTransactionFallback")
    @Retry(name = "payment-service")
    @Bulkhead(name = "payment-service")
    @TimeLimiter(name = "payment-service")
    public CompletableFuture<PaymentDto> getPaymentByTransactionId(String transactionId) {
        log.info("Fetching payment by transaction ID: {}", transactionId);
        Payment payment = paymentRepository.findByTransactionId(transactionId)
            .orElseThrow(() -> new ResourceNotFoundException("Payment not found with transaction ID: " + transactionId));
        return CompletableFuture.completedFuture(paymentMapper.toDto(payment));
    }

    /**
     * Resilience4j fallback for {@link #getPaymentByTransactionId(String)}.
     * Invoked when the transaction lookup fails under resilience policy constraints.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param transactionId the transaction ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * getPaymentByTransactionFallback flow
     * .... getPaymentByTransactionId fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<PaymentDto> getPaymentByTransactionFallback(String transactionId, Exception exception) {
        log.error("Fallback triggered for get payment by transaction: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves all payments associated with a given order ID and maps each to {@link PaymentDto}.
     *
     * @param orderId the order primary key
     * @return a completed future with a list of payment DTOs (possibly empty)
     *
     * <pre>
     * getPaymentsByOrderId flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... paymentRepository.findByOrderId(orderId)
     * ....   |
     * ....   v
     * .... Stream -> paymentMapper.toDto
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(list)
     * </pre>
     */
    public CompletableFuture<List<PaymentDto>> getPaymentsByOrderId(Long orderId) {
        log.info("Fetching payments for order ID: {}", orderId);
        List<Payment> payments = paymentRepository.findByOrderId(orderId);
        List<PaymentDto> paymentDtos = payments.stream()
            .map(paymentMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(paymentDtos);
    }

    /**
     * Resilience4j fallback for {@link #getPaymentsByOrderId(Long)}.
     * Invoked when the order-scoped payment query fails under resilience policy constraints.
     * Logs the failure and returns an empty list wrapped in a completed future.
     *
     * @param orderId the order ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing an empty list
     *
     * <pre>
     * getOrderPaymentsFallback flow
     * .... getPaymentsByOrderId fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(List.of())
     * </pre>
     */
    public CompletableFuture<List<PaymentDto>> getOrderPaymentsFallback(Long orderId, Exception exception) {
        log.error("Fallback triggered for get order payments: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Refunds the completed payment for an order as part of saga compensation. Idempotent:
     * returns an existing REFUNDED payment if one exists, or {@code null} if there is no
     * COMPLETED payment to refund. Delegates to {@link #refundPayment(Long)} when applicable.
     *
     * @param orderId the order whose payment should be refunded
     * @return a completed future with the refunded {@link PaymentDto}, or {@code null} if
     *         no completed payment exists
     *
     * <pre>
     * refundPaymentByOrderId flow
     * .... paymentRepository.findByOrderId(orderId)
     * ....   |
     * ....   v
     * .... Any payment with status REFUNDED?
     * ....   |
     * ....   +--> yes: return that PaymentDto (idempotent)
     * ....   |
     * ....   v
     * .... Any payment with status COMPLETED?
     * ....   |
     * ....   +--> no: return null
     * ....   |
     * ....   v
     * .... refundPayment(completed.getId())
     * </pre>
     */
    @Transactional
    public CompletableFuture<PaymentDto> refundPaymentByOrderId(Long orderId) {
        log.info("Saga compensation refund requested for order ID: {}", orderId);
        List<Payment> payments = paymentRepository.findByOrderId(orderId);

        Payment refunded = payments.stream()
                .filter(payment -> payment.getStatus() == PaymentStatus.REFUNDED)
                .findFirst()
                .orElse(null);
        if (refunded != null) {
            log.info("Payment for order {} already refunded", orderId);
            return CompletableFuture.completedFuture(paymentMapper.toDto(refunded));
        }

        Payment completed = payments.stream()
                .filter(payment -> payment.getStatus() == PaymentStatus.COMPLETED)
                .findFirst()
                .orElse(null);
        if (completed == null) {
            log.info("No completed payment to refund for order {}", orderId);
            return CompletableFuture.completedFuture(null);
        }

        return refundPayment(completed.getId());
    }

    /**
     * Retrieves all payments for a given user ID. Protected by Resilience4j policies on
     * the {@code payment-service} instance with fallback to
     * {@link #getUserPaymentsFallback(Long, Exception)}.
     *
     * @param userId the user primary key
     * @return a completed future with a list of payment DTOs (possibly empty)
     *
     * <pre>
     * getPaymentsByUserId flow
     * .... Receive userId
     * ....   |
     * ....   v
     * .... paymentRepository.findByUserId(userId)
     * ....   |
     * ....   v
     * .... Stream -> paymentMapper.toDto
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(list)
     * </pre>
     */
    @CircuitBreaker(name = "payment-service", fallbackMethod = "getUserPaymentsFallback")
    @Retry(name = "payment-service")
    @Bulkhead(name = "payment-service")
    @TimeLimiter(name = "payment-service")
    public CompletableFuture<List<PaymentDto>> getPaymentsByUserId(Long userId) {
        log.info("Fetching payments for user ID: {}", userId);
        List<Payment> payments = paymentRepository.findByUserId(userId);
        List<PaymentDto> paymentDtos = payments.stream()
            .map(paymentMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(paymentDtos);
    }

    /**
     * Resilience4j fallback for {@link #getPaymentsByUserId(Long)}.
     * Invoked when the user-scoped payment query fails under resilience policy constraints.
     * Logs the failure and returns an empty list wrapped in a completed future.
     *
     * @param userId the user ID that was requested
     * @param exception the exception that triggered the fallback
     * @return a completed future containing an empty list
     *
     * <pre>
     * getUserPaymentsFallback flow
     * .... getPaymentsByUserId fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(List.of())
     * </pre>
     */
    public CompletableFuture<List<PaymentDto>> getUserPaymentsFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for get user payments: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Refunds a completed payment by ID. Validates status is COMPLETED, sets REFUNDED,
     * evicts the cache entry, and publishes a PAYMENT_REFUNDED Kafka event.
     *
     * @param id the payment primary key
     * @return a completed future with the refunded {@link PaymentDto}
     * @throws ResourceNotFoundException if the payment does not exist
     * @throws IllegalArgumentException if the payment is not in COMPLETED status
     *
     * <pre>
     * refundPayment flow
     * .... paymentRepository.findById(id)
     * ....   |
     * ....   +--> empty? throw ResourceNotFoundException
     * ....   v
     * .... status != COMPLETED? -----> throw IllegalArgumentException
     * ....   |
     * ....   v
     * .... setStatus(REFUNDED); save
     * ....   |
     * ....   v
     * .... Publish PAYMENT_REFUNDED event
     * ....   |
     * ....   v
     * .... Return paymentMapper.toDto
     * </pre>
     */
    @Transactional
    @CacheEvict(value = "payment-cache", key = "#id")
    @CircuitBreaker(name = "payment-service", fallbackMethod = "refundPaymentFallback")
    @Retry(name = "payment-service")
    @Bulkhead(name = "payment-service")
    @TimeLimiter(name = "payment-service")
    public CompletableFuture<PaymentDto> refundPayment(Long id) {
        log.info("Refunding payment with ID: {}", id);
        Payment payment = paymentRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Payment not found with ID: " + id));
        
        if (payment.getStatus() != PaymentStatus.COMPLETED) {
            throw new IllegalArgumentException("Only completed payments can be refunded");
        }
        
        payment.setStatus(PaymentStatus.REFUNDED);
        Payment refundedPayment = paymentRepository.save(payment);
        
        // Publish refund event
        PaymentEvent event = PaymentEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("PAYMENT_REFUNDED")
            .paymentId(refundedPayment.getId())
            .transactionId(refundedPayment.getTransactionId())
            .orderId(refundedPayment.getOrderId())
            .userId(refundedPayment.getUserId())
            .amount(refundedPayment.getAmount())
            .status(refundedPayment.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        paymentEventProducer.publishPaymentEvent(event);
        
        log.info("Payment refunded successfully");
        return CompletableFuture.completedFuture(paymentMapper.toDto(refundedPayment));
    }

    /**
     * Resilience4j fallback for {@link #refundPayment(Long)}.
     * Invoked when the refund operation fails under resilience policy constraints.
     * Logs the failure and returns a completed future with {@code null}.
     *
     * @param id the payment ID that was being refunded
     * @param exception the exception that triggered the fallback
     * @return a completed future containing {@code null}
     *
     * <pre>
     * refundPaymentFallback flow
     * .... refundPayment fails (Resilience4j policy)
     * ....   |
     * ....   v
     * .... Log error with exception message
     * ....   |
     * ....   v
     * .... Return CompletableFuture.completedFuture(null)
     * </pre>
     */
    public CompletableFuture<PaymentDto> refundPaymentFallback(Long id, Exception exception) {
        log.error("Fallback triggered for refund payment: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
