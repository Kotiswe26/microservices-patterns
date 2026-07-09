package com.key.paymentservice.mapper;

import com.key.paymentservice.dto.CreatePaymentDto;
import com.key.paymentservice.dto.PaymentDto;
import com.key.paymentservice.entity.Payment;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Mapper class for converting between Payment entity and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class PaymentMapper {

    /**
     * Converts Payment entity to PaymentDto.
     * 
     * @param payment the payment entity
     * @return PaymentDto containing payment data
     */
    public PaymentDto toDto(Payment payment) {
        if (payment == null) {
            return null;
        }
        
        return PaymentDto.builder()
            .id(payment.getId())
            .transactionId(payment.getTransactionId())
            .orderId(payment.getOrderId())
            .userId(payment.getUserId())
            .amount(payment.getAmount())
            .paymentMethod(payment.getPaymentMethod())
            .status(payment.getStatus())
            .currency(payment.getCurrency())
            .description(payment.getDescription())
            .build();
    }

    /**
     * Converts CreatePaymentDto to Payment entity.
     * 
     * @param createPaymentDto the create payment DTO
     * @return Payment entity
     */
    public Payment toEntity(CreatePaymentDto createPaymentDto) {
        if (createPaymentDto == null) {
            return null;
        }
        
        return Payment.builder()
            .transactionId(generateTransactionId())
            .orderId(createPaymentDto.getOrderId())
            .userId(createPaymentDto.getUserId())
            .amount(createPaymentDto.getAmount())
            .paymentMethod(createPaymentDto.getPaymentMethod())
            .status(com.key.paymentservice.entity.PaymentStatus.PENDING)
            .currency(createPaymentDto.getCurrency() != null ? createPaymentDto.getCurrency() : "USD")
            .description(createPaymentDto.getDescription())
            .build();
    }

    /**
     * Generates a unique transaction ID.
     * 
     * @return unique transaction ID
     */
    private String generateTransactionId() {
        return "TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
