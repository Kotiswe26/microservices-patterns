package com.key.orderservice.saga;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "saga_instances")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SagaInstance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long orderId;

    @Column(nullable = false)
    private String currentStep;

    @Column(nullable = false)
    private String status;

    @Builder.Default
    private boolean paymentCompleted = false;

    @Builder.Default
    private boolean invoiceCompleted = false;

    @Builder.Default
    private boolean deliveryCompleted = false;

    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
