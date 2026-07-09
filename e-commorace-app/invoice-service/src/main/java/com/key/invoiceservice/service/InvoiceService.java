package com.key.invoiceservice.service;

import com.key.invoiceservice.dto.CreateInvoiceDto;
import com.key.invoiceservice.dto.InvoiceDto;
import com.key.invoiceservice.entity.Invoice;
import com.key.invoiceservice.entity.InvoiceStatus;
import com.key.invoiceservice.event.InvoiceEvent;
import com.key.invoiceservice.exception.ResourceNotFoundException;
import com.key.invoiceservice.mapper.InvoiceMapper;
import com.key.invoiceservice.producer.InvoiceEventProducer;
import com.key.invoiceservice.repository.InvoiceRepository;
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
 * Service class for invoice operations.
 * Implements business logic for invoice management with resilience patterns.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceMapper invoiceMapper;
    private final InvoiceEventProducer invoiceEventProducer;

    /**
     * Creates a new invoice from the supplied DTO, persists it to the database,
     * publishes an {@code INVOICE_CREATED} domain event, and returns the created invoice as a DTO.
     *
     * <pre>
     * CreateInvoiceDto
     *       |
     *       v
     * invoiceMapper.toEntity()
     *       |
     *       v
     * invoiceRepository.save()
     *       |
     *       v
     * build InvoiceEvent (INVOICE_CREATED)
     *       |
     *       v
     * invoiceEventProducer.publishInvoiceEvent()
     *       |
     *       v
     * invoiceMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param createInvoiceDto the invoice creation data
     * @return a completed future containing the {@link InvoiceDto} of the created invoice
     */
    @Transactional
    public CompletableFuture<InvoiceDto> createInvoice(CreateInvoiceDto createInvoiceDto) {
        log.info("Creating new invoice for order ID: {}", createInvoiceDto.getOrderId());
        
        Invoice invoice = invoiceMapper.toEntity(createInvoiceDto);
        Invoice savedInvoice = invoiceRepository.save(invoice);
        
        // Publish invoice created event
        InvoiceEvent event = InvoiceEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("INVOICE_CREATED")
            .invoiceId(savedInvoice.getId())
            .invoiceNumber(savedInvoice.getInvoiceNumber())
            .orderId(savedInvoice.getOrderId())
            .userId(savedInvoice.getUserId())
            .amount(savedInvoice.getAmount())
            .status(savedInvoice.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        invoiceEventProducer.publishInvoiceEvent(event);
        
        log.info("Invoice created successfully with ID: {}", savedInvoice.getId());
        return CompletableFuture.completedFuture(invoiceMapper.toDto(savedInvoice));
    }

    /**
     * Resilience4j fallback invoked when {@link #createInvoice(CreateInvoiceDto)} fails
     * due to circuit breaker, timeout, or other fault conditions. Logs the error and
     * returns a completed future with a {@code null} invoice DTO.
     *
     * <pre>
     * createInvoice() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param createInvoiceDto the invoice creation data that triggered the failed call
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<InvoiceDto> createInvoiceFallback(CreateInvoiceDto createInvoiceDto, Exception exception) {
        log.error("Fallback triggered for create invoice: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single invoice by its primary key. Results are cached under
     * {@code invoice-cache}. Protected by circuit breaker, retry, bulkhead, and time limiter.
     * Throws {@link ResourceNotFoundException} when no invoice exists for the given ID.
     *
     * <pre>
     * Long id
     *       |
     *       v
     * @Cacheable check (invoice-cache)
     *       |
     *       v
     * invoiceRepository.findById(id)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * invoiceMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param id the invoice ID
     * @return a completed future containing the {@link InvoiceDto} for the invoice
     */
    @Cacheable(value = "invoice-cache", key = "#id")
    @CircuitBreaker(name = "invoice-service", fallbackMethod = "getInvoiceFallback")
    @Retry(name = "invoice-service")
    @Bulkhead(name = "invoice-service")
    @TimeLimiter(name = "invoice-service")
    public CompletableFuture<InvoiceDto> getInvoiceById(Long id) {
        log.info("Fetching invoice by ID: {}", id);
        Invoice invoice = invoiceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Invoice not found with ID: " + id));
        return CompletableFuture.completedFuture(invoiceMapper.toDto(invoice));
    }

    /**
     * Resilience4j fallback invoked when {@link #getInvoiceById(Long)} fails.
     * Logs the error and returns a completed future with a {@code null} invoice DTO.
     *
     * <pre>
     * getInvoiceById() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the invoice ID that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<InvoiceDto> getInvoiceFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get invoice: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single invoice by its human-readable invoice number.
     * Protected by circuit breaker, retry, bulkhead, and time limiter.
     * Throws {@link ResourceNotFoundException} when no invoice matches the number.
     *
     * <pre>
     * String invoiceNumber
     *       |
     *       v
     * invoiceRepository.findByInvoiceNumber(invoiceNumber)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * invoiceMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param invoiceNumber the unique invoice number
     * @return a completed future containing the {@link InvoiceDto} for the invoice
     */
    @CircuitBreaker(name = "invoice-service", fallbackMethod = "getInvoiceByNumberFallback")
    @Retry(name = "invoice-service")
    @Bulkhead(name = "invoice-service")
    @TimeLimiter(name = "invoice-service")
    public CompletableFuture<InvoiceDto> getInvoiceByInvoiceNumber(String invoiceNumber) {
        log.info("Fetching invoice by invoice number: {}", invoiceNumber);
        Invoice invoice = invoiceRepository.findByInvoiceNumber(invoiceNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Invoice not found with invoice number: " + invoiceNumber));
        return CompletableFuture.completedFuture(invoiceMapper.toDto(invoice));
    }

    /**
     * Resilience4j fallback invoked when {@link #getInvoiceByInvoiceNumber(String)} fails.
     * Logs the error and returns a completed future with a {@code null} invoice DTO.
     *
     * <pre>
     * getInvoiceByInvoiceNumber() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param invoiceNumber the invoice number that was requested
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<InvoiceDto> getInvoiceByNumberFallback(String invoiceNumber, Exception exception) {
        log.error("Fallback triggered for get invoice by number: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves all invoices associated with a given order ID, maps each entity to a DTO,
     * and returns the collection wrapped in a completed future.
     *
     * <pre>
     * Long orderId
     *       |
     *       v
     * invoiceRepository.findByOrderId(orderId)
     *       |
     *       v
     * stream().map(invoiceMapper::toDto).collect()
     *       |
     *       v
     * CompletableFuture.completedFuture(invoiceDtos)
     * </pre>
     *
     * @param orderId the order ID whose invoices should be retrieved
     * @return a completed future containing a list of {@link InvoiceDto} (possibly empty)
     */
    public CompletableFuture<List<InvoiceDto>> getInvoicesByOrderId(Long orderId) {
        log.info("Fetching invoices for order ID: {}", orderId);
        List<Invoice> invoices = invoiceRepository.findByOrderId(orderId);
        List<InvoiceDto> invoiceDtos = invoices.stream()
            .map(invoiceMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(invoiceDtos);
    }

    /**
     * Resilience4j fallback invoked when order-invoice retrieval fails.
     * Logs the error and returns a completed future with an empty list.
     *
     * <pre>
     * getInvoicesByOrderId() fails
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
    public CompletableFuture<List<InvoiceDto>> getOrderInvoicesFallback(Long orderId, Exception exception) {
        log.error("Fallback triggered for get order invoices: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Retrieves all invoices belonging to a given user ID, maps each entity to a DTO,
     * and returns the collection. Protected by circuit breaker, retry, bulkhead, and time limiter.
     *
     * <pre>
     * Long userId
     *       |
     *       v
     * invoiceRepository.findByUserId(userId)
     *       |
     *       v
     * stream().map(invoiceMapper::toDto).collect()
     *       |
     *       v
     * CompletableFuture.completedFuture(invoiceDtos)
     * </pre>
     *
     * @param userId the user ID whose invoices should be retrieved
     * @return a completed future containing a list of {@link InvoiceDto} (possibly empty)
     */
    @CircuitBreaker(name = "invoice-service", fallbackMethod = "getUserInvoicesFallback")
    @Retry(name = "invoice-service")
    @Bulkhead(name = "invoice-service")
    @TimeLimiter(name = "invoice-service")
    public CompletableFuture<List<InvoiceDto>> getInvoicesByUserId(Long userId) {
        log.info("Fetching invoices for user ID: {}", userId);
        List<Invoice> invoices = invoiceRepository.findByUserId(userId);
        List<InvoiceDto> invoiceDtos = invoices.stream()
            .map(invoiceMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(invoiceDtos);
    }

    /**
     * Resilience4j fallback invoked when user-invoice retrieval fails.
     * Logs the error and returns a completed future with an empty list.
     *
     * <pre>
     * getInvoicesByUserId() fails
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
    public CompletableFuture<List<InvoiceDto>> getUserInvoicesFallback(Long userId, Exception exception) {
        log.error("Fallback triggered for get user invoices: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Transitions an existing invoice to {@link InvoiceStatus#ISSUED}, persists the change,
     * evicts the invoice from cache, publishes an {@code INVOICE_ISSUED} event, and returns the updated DTO.
     * Throws {@link ResourceNotFoundException} when the invoice does not exist.
     *
     * <pre>
     * Long id
     *       |
     *       v
     * invoiceRepository.findById(id)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * invoice.setStatus(ISSUED)
     *       |
     *       v
     * invoiceRepository.save()
     *       |
     *       v
     * @CacheEvict (invoice-cache)
     *       |
     *       v
     * build InvoiceEvent (INVOICE_ISSUED)
     *       |
     *       v
     * invoiceEventProducer.publishInvoiceEvent()
     *       |
     *       v
     * invoiceMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param id the invoice ID to issue
     * @return a completed future containing the issued {@link InvoiceDto}
     */
    @Transactional
    @CacheEvict(value = "invoice-cache", key = "#id")
    @CircuitBreaker(name = "invoice-service", fallbackMethod = "issueInvoiceFallback")
    @Retry(name = "invoice-service")
    @Bulkhead(name = "invoice-service")
    @TimeLimiter(name = "invoice-service")
    public CompletableFuture<InvoiceDto> issueInvoice(Long id) {
        log.info("Issuing invoice with ID: {}", id);
        Invoice invoice = invoiceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Invoice not found with ID: " + id));
        
        invoice.setStatus(InvoiceStatus.ISSUED);
        Invoice issuedInvoice = invoiceRepository.save(invoice);
        
        // Publish invoice issued event
        InvoiceEvent event = InvoiceEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("INVOICE_ISSUED")
            .invoiceId(issuedInvoice.getId())
            .invoiceNumber(issuedInvoice.getInvoiceNumber())
            .orderId(issuedInvoice.getOrderId())
            .userId(issuedInvoice.getUserId())
            .amount(issuedInvoice.getAmount())
            .status(issuedInvoice.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        invoiceEventProducer.publishInvoiceEvent(event);
        
        log.info("Invoice issued successfully");
        return CompletableFuture.completedFuture(invoiceMapper.toDto(issuedInvoice));
    }

    /**
     * Resilience4j fallback invoked when {@link #issueInvoice(Long)} fails.
     * Logs the error and returns a completed future with a {@code null} invoice DTO.
     *
     * <pre>
     * issueInvoice() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the invoice ID that was requested to be issued
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<InvoiceDto> issueInvoiceFallback(Long id, Exception exception) {
        log.error("Fallback triggered for issue invoice: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Marks an existing invoice as {@link InvoiceStatus#PAID}, sets the payment date to now,
     * persists the change, evicts the invoice from cache, publishes an {@code INVOICE_PAID} event,
     * and returns the updated DTO. Throws {@link ResourceNotFoundException} when not found.
     *
     * <pre>
     * Long id
     *       |
     *       v
     * invoiceRepository.findById(id)
     *       |
     *       +.... not found ....> ResourceNotFoundException
     *       |
     *       v
     * invoice.setStatus(PAID)
     *       |
     *       v
     * invoice.setPaymentDate(now)
     *       |
     *       v
     * invoiceRepository.save()
     *       |
     *       v
     * @CacheEvict (invoice-cache)
     *       |
     *       v
     * build InvoiceEvent (INVOICE_PAID)
     *       |
     *       v
     * invoiceEventProducer.publishInvoiceEvent()
     *       |
     *       v
     * invoiceMapper.toDto() .... CompletableFuture.completedFuture()
     * </pre>
     *
     * @param id the invoice ID to mark as paid
     * @return a completed future containing the paid {@link InvoiceDto}
     */
    @Transactional
    @CacheEvict(value = "invoice-cache", key = "#id")
    @CircuitBreaker(name = "invoice-service", fallbackMethod = "markAsPaidFallback")
    @Retry(name = "invoice-service")
    @Bulkhead(name = "invoice-service")
    @TimeLimiter(name = "invoice-service")
    public CompletableFuture<InvoiceDto> markAsPaid(Long id) {
        log.info("Marking invoice as paid with ID: {}", id);
        Invoice invoice = invoiceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Invoice not found with ID: " + id));
        
        invoice.setStatus(InvoiceStatus.PAID);
        invoice.setPaymentDate(LocalDateTime.now());
        Invoice paidInvoice = invoiceRepository.save(invoice);
        
        // Publish invoice paid event
        InvoiceEvent event = InvoiceEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("INVOICE_PAID")
            .invoiceId(paidInvoice.getId())
            .invoiceNumber(paidInvoice.getInvoiceNumber())
            .orderId(paidInvoice.getOrderId())
            .userId(paidInvoice.getUserId())
            .amount(paidInvoice.getAmount())
            .status(paidInvoice.getStatus().name())
            .timestamp(LocalDateTime.now())
            .build();
        invoiceEventProducer.publishInvoiceEvent(event);
        
        log.info("Invoice marked as paid successfully");
        return CompletableFuture.completedFuture(invoiceMapper.toDto(paidInvoice));
    }

    /**
     * Resilience4j fallback invoked when {@link #markAsPaid(Long)} fails.
     * Logs the error and returns a completed future with a {@code null} invoice DTO.
     *
     * <pre>
     * markAsPaid() fails
     *       |
     *       v
     * log.error("Fallback triggered...")
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the invoice ID that was requested to be marked paid
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null}
     */
    public CompletableFuture<InvoiceDto> markAsPaidFallback(Long id, Exception exception) {
        log.error("Fallback triggered for mark as paid: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
