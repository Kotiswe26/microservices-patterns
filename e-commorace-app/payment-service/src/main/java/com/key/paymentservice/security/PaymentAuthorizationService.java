package com.key.paymentservice.security;

import com.key.paymentservice.client.OrderOwnershipVerifier;
import com.key.paymentservice.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service("paymentAuthorization")
@RequiredArgsConstructor
public class PaymentAuthorizationService {

    private final PaymentRepository paymentRepository;
    private final OrderOwnershipVerifier orderOwnershipVerifier;

    public boolean canAccessPayment(Long paymentId, String userId) {
        return paymentRepository.findById(paymentId)
                .map(payment -> payment.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessPaymentByTransactionId(String transactionId, String userId) {
        return paymentRepository.findByTransactionId(transactionId)
                .map(payment -> payment.getUserId().toString().equals(userId))
                .orElse(false);
    }

    public boolean canAccessPaymentsByOrderId(Long orderId, String userId) {
        return paymentRepository.findByOrderId(orderId).stream()
                .findFirst()
                .map(payment -> payment.getUserId().toString().equals(userId))
                .orElseGet(() -> orderOwnershipVerifier.isOwnedByUser(orderId, userId));
    }
}
