package com.key.authservice.controller;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.repository.AuthUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

/**
 * Internal REST controller for synchronizing login credentials from user-service.
 * <p>
 * Not exposed through the API Gateway — intended for cluster-internal calls only
 * (e.g. {@code http://auth-service:8090/internal/users} from user-service Feign client).
 * Called after {@code POST /api/users} succeeds so credentials exist in both
 * {@code user_service} (profile) and {@code auth_service} (login).
 */
@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final AuthUserRepository authUserRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * Handles {@code POST /internal/users} to create login credentials in auth-service after
     * user-service registers a new profile. Checks username uniqueness, BCrypt-encodes the
     * raw password (never double-hash), assigns default {@code ROLE_CUSTOMER} when roles are
     * omitted, persists an enabled {@link AuthUser}, and returns 201 Created or 409 Conflict
     * if the username already exists.
     *
     * <pre>
     * HTTP POST /internal/users (cluster-internal)
     *     |
     *     v
     * CreateAuthUserRequest (username, rawPassword, roles, userId)
     *     |
     *     v
     * authUserRepository.findByUsername(username)....present?
     *     |
     *     v
     * yes....return 409 Conflict
     *     |
     *     v
     * AuthUser.builder()
     *     ....username....externalUserId(userId)
     *     ....password(passwordEncoder.encode(rawPassword))
     *     ....roles (request or "ROLE_CUSTOMER")....enabled(true)
     *     |
     *     v
     * authUserRepository.save(user)
     *     |
     *     v
     * return 201 Created
     * </pre>
     *
     * @param request JSON body with username, rawPassword, and optional roles
     * @return {@code 201 Created} on success, {@code 409 Conflict} if username already exists
     */
    @PostMapping
    public ResponseEntity<Void> createAuthUser(@RequestBody CreateAuthUserRequest request) {
        if (authUserRepository.findByUsername(request.username()).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        AuthUser user = AuthUser.builder()
                .username(request.username())
                .externalUserId(request.userId())
                .password(passwordEncoder.encode(request.rawPassword()))
                .roles(request.roles() != null ? request.roles() : "ROLE_CUSTOMER")
                .enabled(true)
                .build();
        authUserRepository.save(user);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /**
     * Request DTO for internal user credential creation. Carries the username, plain-text
     * password, optional comma-separated roles, and the external user-service profile ID so
     * auth credentials can be linked back to the profile record.
     *
     * <pre>
     * user-service POST /internal/users
     *     |
     *     v
     * JSON deserialized into CreateAuthUserRequest
     *     |
     *     v
     * username....rawPassword....roles (optional)....userId
     *     |
     *     v
     * passed to createAuthUser(request)
     * </pre>
     *
     * @param username    unique login name (must match user-service)
     * @param rawPassword plain-text password; BCrypt-encoded before save
     * @param roles       comma-separated roles, e.g. {@code ROLE_CUSTOMER}; defaults if null
     * @param userId      external profile ID from user-service
     */
    public record CreateAuthUserRequest(String username, String rawPassword, String roles, Long userId) {}
}
