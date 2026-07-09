package com.key.userservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Entity representing a user in the system.
 * Stores user information including personal details and authentication data.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Entity
@Table(name = "users")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    /**
     * Primary key for the user entity.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique username for the user.
     */
    @Column(unique = true, nullable = false)
    private String username;

    /**
     * User's email address (must be unique).
     */
    @Column(unique = true, nullable = false)
    private String email;

    /**
     * User's password (encrypted).
     */
    @Column(nullable = false)
    private String password;

    /**
     * User's first name.
     */
    @Column(nullable = false)
    private String firstName;

    /**
     * User's last name.
     */
    @Column(nullable = false)
    private String lastName;

    /**
     * Comma-separated roles for this user.
     * Example: "ROLE_CUSTOMER" or "ROLE_ADMIN"
     * Used when creating the auth-service credentials entry.
     * Default is ROLE_CUSTOMER for all new registrations.
     */
    @Column(nullable = false)
    @Builder.Default
    private String roles = "ROLE_CUSTOMER";

    /**
     * User's phone number.
     */
    private String phoneNumber;

    /**
     * User's address.
     */
    private String address;

    /**
     * User's city.
     */
    private String city;

    /**
     * User's state/region.
     */
    private String state;

    /**
     * User's postal code.
     */
    private String postalCode;

    /**
     * User's country.
     */
    private String country;

    /**
     * Flag indicating if the user account is active.
     */
    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    /**
     * Timestamp when the user was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the user was last updated.
     */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * JPA lifecycle callback to set creation timestamp before persist.
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    /**
     * JPA lifecycle callback to update timestamp before update.
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
