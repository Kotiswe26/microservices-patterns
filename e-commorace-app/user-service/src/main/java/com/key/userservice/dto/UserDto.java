package com.key.userservice.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data Transfer Object for User operations.
 * Used for transferring user data between layers and external systems.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserDto {

    /**
     * Unique identifier for the user.
     */
    private Long id;

    /**
     * Unique username for the user.
     */
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
    private String username;

    /**
     * User's email address.
     */
    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    private String email;

    /**
     * User's first name.
     */
    @NotBlank(message = "First name is required")
    @Size(min = 2, max = 50, message = "First name must be between 2 and 50 characters")
    private String firstName;

    /**
     * User's last name.
     */
    @NotBlank(message = "Last name is required")
    @Size(min = 2, max = 50, message = "Last name must be between 2 and 50 characters")
    private String lastName;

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
    private Boolean active;

    /**
     * Roles assigned to the user. Example: "ROLE_CUSTOMER".
     * Returned in GET /api/users/{id} for admin use.
     * Not required for PUT (update) — roles are not changed via this DTO.
     */
    private String roles;
}
