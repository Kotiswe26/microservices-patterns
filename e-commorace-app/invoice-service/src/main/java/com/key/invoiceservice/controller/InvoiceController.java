package com.key.invoiceservice.controller;

import com.key.invoiceservice.dto.CreateInvoiceDto;
import com.key.invoiceservice.dto.InvoiceDto;
import com.key.invoiceservice.service.InvoiceService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * REST controller for invoice operations.
 * Provides endpoints for invoice management with rate limiting.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/invoices")
@RequiredArgsConstructor
public class InvoiceController {

    private final InvoiceService invoiceService;

    /**
     * Handles {@code POST /api/invoices} to create a new invoice. Validates the request body,
     * enforces role-based authorization, applies rate limiting, delegates to {@link InvoiceService#createInvoice},
     * and wraps the result in an HTTP 201 Created response.
     *
     * <pre>
     * POST /api/invoices
     *       |
     *       v
     * @Valid CreateInvoiceDto
     *       |
     *       v
     * @PreAuthorize (CUSTOMER/ADMIN check)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.createInvoice()
     *       |
     *       v
     * thenApply .... ResponseEntity.status(CREATED).body(invoice)
     * </pre>
     *
     * @param createInvoiceDto the validated invoice creation payload
     * @return a future that resolves to HTTP 201 with the created {@link InvoiceDto}
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN') and (hasRole('ADMIN') or #createInvoiceDto.userId.toString() == authentication.name)")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<InvoiceDto>> createInvoice(@Valid @RequestBody CreateInvoiceDto createInvoiceDto) {
        log.info("REST request to create invoice for order ID: {}", createInvoiceDto.getOrderId());
        return invoiceService.createInvoice(createInvoiceDto)
            .thenApply(invoice -> ResponseEntity.status(HttpStatus.CREATED).body(invoice));
    }

    /**
     * Handles {@code GET /api/invoices/{id}} to retrieve a single invoice by primary key.
     * Enforces authorization, applies rate limiting, delegates to the service layer,
     * and returns HTTP 200 OK with the invoice body.
     *
     * <pre>
     * GET /api/invoices/{id}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.getInvoiceById(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoice)
     * </pre>
     *
     * @param id the invoice primary key from the path
     * @return a future that resolves to HTTP 200 with the {@link InvoiceDto}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @invoiceAuthorization.canAccessInvoice(#id, authentication.name)")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<InvoiceDto>> getInvoiceById(@PathVariable Long id) {
        log.info("REST request to get invoice by ID: {}", id);
        return invoiceService.getInvoiceById(id)
            .thenApply(invoice -> ResponseEntity.ok(invoice));
    }

    /**
     * Handles {@code GET /api/invoices/number/{invoiceNumber}} to retrieve an invoice
     * by its human-readable invoice number. Enforces authorization, applies rate limiting,
     * delegates to the service layer, and returns HTTP 200 OK.
     *
     * <pre>
     * GET /api/invoices/number/{invoiceNumber}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.getInvoiceByInvoiceNumber(invoiceNumber)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoice)
     * </pre>
     *
     * @param invoiceNumber the invoice number from the path
     * @return a future that resolves to HTTP 200 with the {@link InvoiceDto}
     */
    @GetMapping("/number/{invoiceNumber}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @invoiceAuthorization.canAccessInvoiceByNumber(#invoiceNumber, authentication.name)")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<InvoiceDto>> getInvoiceByInvoiceNumber(@PathVariable String invoiceNumber) {
        log.info("REST request to get invoice by number: {}", invoiceNumber);
        return invoiceService.getInvoiceByInvoiceNumber(invoiceNumber)
            .thenApply(invoice -> ResponseEntity.ok(invoice));
    }

    /**
     * Handles {@code GET /api/invoices/order/{orderId}} to list all invoices for an order.
     * Enforces authorization, applies rate limiting, delegates to the service layer,
     * and returns HTTP 200 OK with the invoice list.
     *
     * <pre>
     * GET /api/invoices/order/{orderId}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or order owner)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.getInvoicesByOrderId(orderId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoices)
     * </pre>
     *
     * @param orderId the order ID from the path
     * @return a future that resolves to HTTP 200 with a list of {@link InvoiceDto}
     */
    @GetMapping("/order/{orderId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or @invoiceAuthorization.canAccessInvoicesByOrderId(#orderId, authentication.name)")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<List<InvoiceDto>>> getInvoicesByOrderId(@PathVariable Long orderId) {
        log.info("REST request to get invoices for order ID: {}", orderId);
        return invoiceService.getInvoicesByOrderId(orderId)
            .thenApply(invoices -> ResponseEntity.ok(invoices));
    }

    /**
     * Handles {@code GET /api/invoices/user/{userId}} to list all invoices for a user.
     * Enforces authorization (ADMIN, SUPPORT, or the user themselves), applies rate limiting,
     * delegates to the service layer, and returns HTTP 200 OK.
     *
     * <pre>
     * GET /api/invoices/user/{userId}
     *       |
     *       v
     * @PreAuthorize (ADMIN/SUPPORT or self)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.getInvoicesByUserId(userId)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoices)
     * </pre>
     *
     * @param userId the user ID from the path
     * @return a future that resolves to HTTP 200 with a list of {@link InvoiceDto}
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<List<InvoiceDto>>> getInvoicesByUserId(@PathVariable Long userId) {
        log.info("REST request to get invoices for user ID: {}", userId);
        return invoiceService.getInvoicesByUserId(userId)
            .thenApply(invoices -> ResponseEntity.ok(invoices));
    }

    /**
     * Handles {@code POST /api/invoices/{id}/issue} to transition an invoice to issued status.
     * Restricted to ADMIN role, rate-limited, delegates to {@link InvoiceService#issueInvoice},
     * and returns HTTP 200 OK with the updated invoice.
     *
     * <pre>
     * POST /api/invoices/{id}/issue
     *       |
     *       v
     * @PreAuthorize (ADMIN only)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.issueInvoice(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoice)
     * </pre>
     *
     * @param id the invoice ID from the path
     * @return a future that resolves to HTTP 200 with the issued {@link InvoiceDto}
     */
    @PostMapping("/{id}/issue")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<InvoiceDto>> issueInvoice(@PathVariable Long id) {
        log.info("REST request to issue invoice with ID: {}", id);
        return invoiceService.issueInvoice(id)
            .thenApply(invoice -> ResponseEntity.ok(invoice));
    }

    /**
     * Handles {@code POST /api/invoices/{id}/pay} to mark an invoice as paid.
     * Restricted to ADMIN role, rate-limited, delegates to {@link InvoiceService#markAsPaid},
     * and returns HTTP 200 OK with the updated invoice.
     *
     * <pre>
     * POST /api/invoices/{id}/pay
     *       |
     *       v
     * @PreAuthorize (ADMIN only)
     *       |
     *       v
     * @RateLimiter
     *       |
     *       v
     * invoiceService.markAsPaid(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(invoice)
     * </pre>
     *
     * @param id the invoice ID from the path
     * @return a future that resolves to HTTP 200 with the paid {@link InvoiceDto}
     */
    @PostMapping("/{id}/pay")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "invoice-service")
    public CompletableFuture<ResponseEntity<InvoiceDto>> markAsPaid(@PathVariable Long id) {
        log.info("REST request to mark invoice as paid with ID: {}", id);
        return invoiceService.markAsPaid(id)
            .thenApply(invoice -> ResponseEntity.ok(invoice));
    }

}
