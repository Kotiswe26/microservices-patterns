package com.key.invoiceservice.repository;

import com.key.invoiceservice.entity.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Invoice entity.
 * Provides database operations for invoice management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    /**
     * Finds an invoice by invoice number.
     * 
     * @param invoiceNumber the invoice number to search for
     * @return Optional containing the invoice if found
     */
    Optional<Invoice> findByInvoiceNumber(String invoiceNumber);

    /**
     * Finds all invoices for a specific order.
     * 
     * @param orderId the order ID
     * @return List of invoices
     */
    List<Invoice> findByOrderId(Long orderId);

    /**
     * Finds all invoices for a specific user.
     * 
     * @param userId the user ID
     * @return List of invoices
     */
    List<Invoice> findByUserId(Long userId);
}
