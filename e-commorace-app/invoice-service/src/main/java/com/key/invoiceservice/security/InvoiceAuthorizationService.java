package com.key.invoiceservice.security;

import com.key.invoiceservice.client.OrderOwnershipVerifier;
import com.key.invoiceservice.repository.InvoiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service("invoiceAuthorization")
@RequiredArgsConstructor
public class InvoiceAuthorizationService {

    private final InvoiceRepository invoiceRepository;
    private final OrderOwnershipVerifier orderOwnershipVerifier;

    public boolean canAccessInvoice(Long invoiceId, String userId) {
        return invoiceRepository.findById(invoiceId)
                .map(invoice -> invoice.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessInvoiceByNumber(String invoiceNumber, String userId) {
        return invoiceRepository.findByInvoiceNumber(invoiceNumber)
                .map(invoice -> invoice.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessInvoicesByOrderId(Long orderId, String userId) {
        return invoiceRepository.findByOrderId(orderId).stream()
                .findFirst()
                .map(invoice -> invoice.getUserId().toString().equals(userId))
                .orElseGet(() -> orderOwnershipVerifier.isOwnedByUser(orderId, userId));
    }
}
