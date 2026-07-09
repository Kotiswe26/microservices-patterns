package com.key.invoiceservice.mapper;

import com.key.invoiceservice.dto.CreateInvoiceDto;
import com.key.invoiceservice.dto.InvoiceDto;
import com.key.invoiceservice.entity.Invoice;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Mapper class for converting between Invoice entity and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class InvoiceMapper {

    /**
     * Converts Invoice entity to InvoiceDto.
     * 
     * @param invoice the invoice entity
     * @return InvoiceDto containing invoice data
     */
    public InvoiceDto toDto(Invoice invoice) {
        if (invoice == null) {
            return null;
        }
        
        return InvoiceDto.builder()
            .id(invoice.getId())
            .invoiceNumber(invoice.getInvoiceNumber())
            .orderId(invoice.getOrderId())
            .userId(invoice.getUserId())
            .amount(invoice.getAmount())
            .taxAmount(invoice.getTaxAmount())
            .totalAmount(invoice.getTotalAmount())
            .status(invoice.getStatus())
            .billingAddress(invoice.getBillingAddress())
            .billingCity(invoice.getBillingCity())
            .billingState(invoice.getBillingState())
            .billingPostalCode(invoice.getBillingPostalCode())
            .billingCountry(invoice.getBillingCountry())
            .dueDate(invoice.getDueDate())
            .paymentDate(invoice.getPaymentDate())
            .build();
    }

    /**
     * Converts CreateInvoiceDto to Invoice entity.
     * 
     * @param createInvoiceDto the create invoice DTO
     * @return Invoice entity
     */
    public Invoice toEntity(CreateInvoiceDto createInvoiceDto) {
        if (createInvoiceDto == null) {
            return null;
        }
        
        double taxAmount = createInvoiceDto.getTaxAmount() != null ? createInvoiceDto.getTaxAmount() : 0.0;
        double totalAmount = createInvoiceDto.getAmount() + taxAmount;
        
        return Invoice.builder()
            .invoiceNumber(generateInvoiceNumber())
            .orderId(createInvoiceDto.getOrderId())
            .userId(createInvoiceDto.getUserId())
            .amount(createInvoiceDto.getAmount())
            .taxAmount(taxAmount)
            .totalAmount(totalAmount)
            .status(com.key.invoiceservice.entity.InvoiceStatus.DRAFT)
            .billingAddress(createInvoiceDto.getBillingAddress())
            .billingCity(createInvoiceDto.getBillingCity())
            .billingState(createInvoiceDto.getBillingState())
            .billingPostalCode(createInvoiceDto.getBillingPostalCode())
            .billingCountry(createInvoiceDto.getBillingCountry())
            .dueDate(createInvoiceDto.getDueDate())
            .build();
    }

    /**
     * Generates a unique invoice number.
     * 
     * @return unique invoice number
     */
    private String generateInvoiceNumber() {
        return "INV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
