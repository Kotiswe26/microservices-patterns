package com.key.paymentservice.repository;

import com.key.paymentservice.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Payment entity.
 * Provides database operations for payment management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    /**
     * Finds a payment by transaction ID.
     * 
     * @param transactionId the transaction ID to search for
     * @return Optional containing the payment if found
     */
    Optional<Payment> findByTransactionId(String transactionId);

    /**
     * Finds all payments for a specific order.
     * 
     * @param orderId the order ID
     * @return List of payments
     */
    List<Payment> findByOrderId(Long orderId);

    /**
     * Finds all payments for a specific user.
     * 
     * @param userId the user ID
     * @return List of payments
     */
    List<Payment> findByUserId(Long userId);
}
