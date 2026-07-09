package com.key.userservice.controller;

import com.key.userservice.dto.UserDto;
import com.key.userservice.dto.UserRegistrationDto;
import com.key.userservice.service.UserService;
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
 * REST controller for user operations.
 * Provides endpoints for user management with rate limiting.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * Handles {@code POST /api/users} to register a new user account. Validates the
     * request body, delegates to {@link UserService#createUser(UserRegistrationDto)},
     * and returns HTTP 201 with the created user profile.
     *
     * <pre>
     * POST /api/users
     *       |
     *       v
     * @Valid @RequestBody UserRegistrationDto .... validate payload
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request .... username
     *       |
     *       v
     * userService.createUser(registrationDto)
     *       |
     *       v
     * thenApply .... ResponseEntity.status(CREATED).body(userDto)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param registrationDto the validated request body with registration details
     * @return a future that completes with HTTP 201 and the created {@link UserDto}
     */
    @PostMapping
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<UserDto>> createUser(@Valid @RequestBody UserRegistrationDto registrationDto) {
        log.info("REST request to create user: {}", registrationDto.getUsername());
        return userService.createUser(registrationDto)
            .thenApply(userDto -> ResponseEntity.status(HttpStatus.CREATED).body(userDto));
    }

    /**
     * Handles {@code GET /api/users/{id}} to retrieve a single user by primary key.
     * Delegates to {@link UserService#getUserById(Long)} and returns HTTP 200. Access is
     * restricted to admins, support staff, or the user whose ID matches the principal.
     *
     * <pre>
     * GET /api/users/{id}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | SUPPORT | owner
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request .... id
     *       |
     *       v
     * userService.getUserById(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(userDto)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param id the path variable identifying the user to retrieve
     * @return a future that completes with HTTP 200 and the requested {@link UserDto}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #id.toString() == authentication.name")
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<UserDto>> getUserById(@PathVariable Long id) {
        log.info("REST request to get user by ID: {}", id);
        return userService.getUserById(id)
            .thenApply(userDto -> ResponseEntity.ok(userDto));
    }

    /**
     * Handles {@code GET /api/users/username/{username}} to retrieve a user by unique
     * username. Delegates to {@link UserService#getUserByUsername(String)} and returns
     * HTTP 200. Access is restricted to admins, support staff, or the authenticated user
     * whose username matches the path variable.
     *
     * <pre>
     * GET /api/users/username/{username}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | SUPPORT | matching username
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request .... username
     *       |
     *       v
     * userService.getUserByUsername(username)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(userDto)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param username the path variable identifying the user by username
     * @return a future that completes with HTTP 200 and the requested {@link UserDto}
     */
    @GetMapping("/username/{username}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #username == authentication.principal.claims['username']")
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<UserDto>> getUserByUsername(@PathVariable String username) {
        log.info("REST request to get user by username: {}", username);
        return userService.getUserByUsername(username)
            .thenApply(userDto -> ResponseEntity.ok(userDto));
    }

    /**
     * Handles {@code GET /api/users} to list all registered users. Delegates to
     * {@link UserService#getAllUsers()} and returns HTTP 200 with the full user list.
     * Access is restricted to admin and support roles.
     *
     * <pre>
     * GET /api/users
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | SUPPORT
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request
     *       |
     *       v
     * userService.getAllUsers()
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(users)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @return a future that completes with HTTP 200 and a list of {@link UserDto}
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<List<UserDto>>> getAllUsers() {
        log.info("REST request to get all users");
        return userService.getAllUsers()
            .thenApply(users -> ResponseEntity.ok(users));
    }

    /**
     * Handles {@code PUT /api/users/{id}} to update an existing user's profile fields.
     * Validates the request body, delegates to {@link UserService#updateUser(Long, UserDto)},
     * and returns HTTP 200 with the updated user. Access is restricted to admins or the
     * user whose ID matches the path variable.
     *
     * <pre>
     * PUT /api/users/{id}
     *       |
     *       v
     * @Valid @RequestBody UserDto .... validate payload
     *       |
     *       v
     * @PreAuthorize check .... ADMIN | owner
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request .... id
     *       |
     *       v
     * userService.updateUser(id, userDto)
     *       |
     *       v
     * thenApply .... ResponseEntity.ok(updatedUser)
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param id the path variable identifying the user to update
     * @param userDto the validated request body with updated profile fields
     * @return a future that completes with HTTP 200 and the updated {@link UserDto}
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or #id.toString() == authentication.name")
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<UserDto>> updateUser(@PathVariable Long id, @Valid @RequestBody UserDto userDto) {
        log.info("REST request to update user with ID: {}", id);
        return userService.updateUser(id, userDto)
            .thenApply(updatedUser -> ResponseEntity.ok(updatedUser));
    }

    /**
     * Handles {@code DELETE /api/users/{id}} to permanently remove a user account.
     * Delegates to {@link UserService#deleteUser(Long)} and returns HTTP 204 with no
     * response body. Access is restricted to admin role only.
     *
     * <pre>
     * DELETE /api/users/{id}
     *       |
     *       v
     * @PreAuthorize check .... ADMIN only
     *       |
     *       v
     * @RateLimiter .... user-service
     *       |
     *       v
     * Log REST request .... id
     *       |
     *       v
     * userService.deleteUser(id)
     *       |
     *       v
     * thenApply .... ResponseEntity.noContent().build()
     *       |
     *       v
     * return CompletableFuture(ResponseEntity)
     * </pre>
     *
     * @param id the path variable identifying the user to delete
     * @return a future that completes with HTTP 204 and an empty response body
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "user-service")
    public CompletableFuture<ResponseEntity<Void>> deleteUser(@PathVariable Long id) {
        log.info("REST request to delete user with ID: {}", id);
        return userService.deleteUser(id)
            .thenApply(voidResult -> ResponseEntity.noContent().build());
    }
}
