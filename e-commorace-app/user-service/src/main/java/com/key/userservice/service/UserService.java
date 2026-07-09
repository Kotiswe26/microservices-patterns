package com.key.userservice.service;

import com.key.userservice.client.AuthServiceClient;
import com.key.userservice.dto.UserDto;
import com.key.userservice.dto.UserRegistrationDto;
import com.key.userservice.entity.User;
import com.key.userservice.event.UserEvent;
import com.key.userservice.exception.ResourceNotFoundException;
import com.key.userservice.mapper.UserMapper;
import com.key.userservice.producer.UserEventProducer;
import com.key.userservice.repository.UserRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Service class for user operations.
 * Implements business logic for user management with resilience patterns.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final UserEventProducer userEventProducer;
    private final PasswordEncoder passwordEncoder;
    private final AuthServiceClient authServiceClient;

    /**
     * Registers a new user by validating username and email uniqueness, encoding the
     * password, persisting the profile, synchronizing login credentials with the auth
     * service, and publishing a {@code CREATED} user event. Admin role requests are
     * downgraded to {@code ROLE_CUSTOMER} before auth sync.
     *
     * <pre>
     * createUser(registrationDto)
     *       |
     *       v
     * existsByUsername .... throw if duplicate
     *       |
     *       v
     * existsByEmail .... throw if duplicate
     *       |
     *       v
     * Build encodedDto .... passwordEncoder.encode(password)
     *       |
     *       v
     * userMapper.toEntity .... userRepository.save
     *       |
     *       v
     * Normalize roles .... ROLE_ADMIN -> ROLE_CUSTOMER
     *       |
     *       v
     * authServiceClient.createAuthUser .... sync credentials
     *       |
     *       +---- failure? ---- yes ----> throw IllegalStateException
     *       |
     *       v
     * Build & publish UserEvent .... CREATED
     *       |
     *       v
     * return CompletableFuture(UserDto)
     * </pre>
     *
     * @param registrationDto the registration payload with profile and credential data
     * @return a completed future containing the newly created user as a {@link UserDto}
     * @throws IllegalArgumentException if username or email already exists
     * @throws IllegalStateException if auth-service credential sync fails
     */
    @Transactional
    @CircuitBreaker(name = "user-service", fallbackMethod = "createUserFallback")
    @Retry(name = "user-service")
    @Bulkhead(name = "user-service")
    @TimeLimiter(name = "user-service")
    public CompletableFuture<UserDto> createUser(UserRegistrationDto registrationDto) {
        log.info("Creating new user with username: {}", registrationDto.getUsername());
        
        if (userRepository.existsByUsername(registrationDto.getUsername())) {
            throw new IllegalArgumentException("Username already exists");
        }
        
        if (userRepository.existsByEmail(registrationDto.getEmail())) {
            throw new IllegalArgumentException("Email already exists");
        }

        UserRegistrationDto encodedDto = UserRegistrationDto.builder()
                // copy all fields
                .username(registrationDto.getUsername())
                .email(registrationDto.getEmail())
                .password(passwordEncoder.encode(registrationDto.getPassword())) // ENCODE HERE
                .firstName(registrationDto.getFirstName())
                .lastName(registrationDto.getLastName())
                .phoneNumber(registrationDto.getPhoneNumber())
                .address(registrationDto.getAddress())
                .city(registrationDto.getCity())
                .state(registrationDto.getState())
                .postalCode(registrationDto.getPostalCode())
                .country(registrationDto.getCountry())
                .roles(registrationDto.getRoles())
                .build();
        User user = userMapper.toEntity(encodedDto);
        User savedUser = userRepository.save(user);
        String roles = registrationDto.getRoles();
        if (roles != null && roles.contains("ROLE_ADMIN")) {
            roles = "ROLE_CUSTOMER";
        }
        try {
            var response = authServiceClient.createAuthUser(
                    new AuthServiceClient.CreateAuthUserRequest(
                            savedUser.getUsername(),
                            registrationDto.getPassword(),
                            roles != null ? roles : "ROLE_CUSTOMER",
                            savedUser.getId()
                    )
            );
            if (response == null || !response.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("Failed to create login credentials. Please try again.");
            }
        } catch (Exception ex) {
            log.error("Auth user sync failed for username {}: {}", savedUser.getUsername(), ex.getMessage());
            throw new IllegalStateException("Failed to create login credentials. Please try again.", ex);
        }
        
        // Publish user created event
        UserEvent event = UserEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("CREATED")
            .userId(savedUser.getId())
            .username(savedUser.getUsername())
            .email(savedUser.getEmail())
            .timestamp(LocalDateTime.now())
            .build();
        userEventProducer.publishUserEvent(event);
        
        log.info("User created successfully with ID: {}", savedUser.getId());
        return CompletableFuture.completedFuture(userMapper.toDto(savedUser));
    }

    /**
     * Resilience4j fallback invoked when {@link #createUser(UserRegistrationDto)} fails.
     * Logs the error with stack trace and propagates the original exception via a failed
     * future rather than returning a partial user record.
     *
     * <pre>
     * createUser fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception message + stack trace
     *       |
     *       v
     * CompletableFuture.failedFuture(exception)
     * </pre>
     *
     * @param registrationDto the registration payload that failed to process
     * @param exception the exception that caused the primary method to fail
     * @return a failed future wrapping the original exception
     */
    public CompletableFuture<UserDto> createUserFallback(UserRegistrationDto registrationDto, Exception exception) {
        log.error("Fallback triggered for user creation: {}", exception.getMessage(), exception);
        return CompletableFuture.failedFuture(exception);
    }

    /**
     * Loads a single user by primary key from the database and maps the entity to a DTO.
     * Throws {@link ResourceNotFoundException} when no user exists for the given ID.
     *
     * <pre>
     * getUserById(id)
     *       |
     *       v
     * Log fetch request .... id
     *       |
     *       v
     * userRepository.findById(id)
     *       |
     *       +---- empty? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * userMapper.toDto(user)
     *       |
     *       v
     * CompletableFuture.completedFuture(UserDto)
     * </pre>
     *
     * @param id the primary key of the user to retrieve
     * @return a completed future containing the user as a {@link UserDto}
     * @throws ResourceNotFoundException if no user exists with the given ID
     */
    public CompletableFuture<UserDto> getUserById(Long id) {
        log.info("Fetching user by ID: {}", id);
        User user = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
        return CompletableFuture.completedFuture(userMapper.toDto(user));
    }

    /**
     * Resilience4j fallback invoked when {@link #getUserById(Long)} fails. Logs the
     * error and returns a completed future with a {@code null} user payload.
     *
     * <pre>
     * getUserById fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the user ID that was being queried when the failure occurred
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of user data
     */
    public CompletableFuture<UserDto> getUserFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get user: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Loads a single user by unique username from the database and maps the entity to
     * a DTO. Throws {@link ResourceNotFoundException} when no user matches the username.
     *
     * <pre>
     * getUserByUsername(username)
     *       |
     *       v
     * Log fetch request .... username
     *       |
     *       v
     * userRepository.findByUsername(username)
     *       |
     *       +---- empty? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * userMapper.toDto(user)
     *       |
     *       v
     * CompletableFuture.completedFuture(UserDto)
     * </pre>
     *
     * @param username the unique username of the user to retrieve
     * @return a completed future containing the user as a {@link UserDto}
     * @throws ResourceNotFoundException if no user exists with the given username
     */
    public CompletableFuture<UserDto> getUserByUsername(String username) {
        log.info("Fetching user by username: {}", username);
        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new ResourceNotFoundException("User not found with username: " + username));
        return CompletableFuture.completedFuture(userMapper.toDto(user));
    }

    /**
     * Resilience4j fallback invoked when {@link #getUserByUsername(String)} fails. Logs
     * the error and returns a completed future with a {@code null} user payload.
     *
     * <pre>
     * getUserByUsername fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param username the username that was being queried when the failure occurred
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of user data
     */
    public CompletableFuture<UserDto> getUserByUsernameFallback(String username, Exception exception) {
        log.error("Fallback triggered for get user by username: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves every user record from the database, maps each entity to a DTO, and
     * returns the full list wrapped in a completed future.
     *
     * <pre>
     * getAllUsers()
     *       |
     *       v
     * Log fetch-all request
     *       |
     *       v
     * userRepository.findAll()
     *       |
     *       v
     * Stream map .... userMapper.toDto
     *       |
     *       v
     * Collect to List&lt;UserDto&gt;
     *       |
     *       v
     * CompletableFuture.completedFuture(userDtos)
     * </pre>
     *
     * @return a completed future containing all users as a list of {@link UserDto}
     */
    @CircuitBreaker(name = "user-service", fallbackMethod = "getAllUsersFallback")
    @Retry(name = "user-service")
    @Bulkhead(name = "user-service")
    @TimeLimiter(name = "user-service")
    public CompletableFuture<List<UserDto>> getAllUsers() {
        log.info("Fetching all users");
        List<User> users = userRepository.findAll();
        List<UserDto> userDtos = users.stream()
            .map(userMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(userDtos);
    }

    /**
     * Resilience4j fallback invoked when {@link #getAllUsers()} fails. Logs the error
     * and returns a completed future with an empty list instead of partial data.
     *
     * <pre>
     * getAllUsers fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(List.of())
     * </pre>
     *
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing an empty list of users
     */
    public CompletableFuture<List<UserDto>> getAllUsersFallback(Exception exception) {
        log.error("Fallback triggered for get all users: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Updates mutable profile fields on an existing user, persists the changes, evicts
     * the cached user entry, and publishes an {@code UPDATED} user event. Username and
     * email are not modified by this operation.
     *
     * <pre>
     * updateUser(id, userDto)
     *       |
     *       v
     * userRepository.findById(id)
     *       |
     *       +---- empty? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * Apply profile fields .... firstName, lastName, phone, address, etc.
     *       |
     *       v
     * userRepository.save(user)
     *       |
     *       v
     * Build & publish UserEvent .... UPDATED
     *       |
     *       v
     * @CacheEvict .... user-cache key=id
     *       |
     *       v
     * return CompletableFuture(UserDto)
     * </pre>
     *
     * @param id the primary key of the user to update
     * @param userDto the DTO containing updated profile field values
     * @return a completed future containing the updated user as a {@link UserDto}
     * @throws ResourceNotFoundException if no user exists with the given ID
     */
    @Transactional
    @CacheEvict(value = "user-cache", key = "#id")
    @CircuitBreaker(name = "user-service", fallbackMethod = "updateUserFallback")
    @Retry(name = "user-service")
    @Bulkhead(name = "user-service")
    @TimeLimiter(name = "user-service")
    public CompletableFuture<UserDto> updateUser(Long id, UserDto userDto) {
        log.info("Updating user with ID: {}", id);
        User user = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
        
        user.setFirstName(userDto.getFirstName());
        user.setLastName(userDto.getLastName());
        user.setPhoneNumber(userDto.getPhoneNumber());
        user.setAddress(userDto.getAddress());
        user.setCity(userDto.getCity());
        user.setState(userDto.getState());
        user.setPostalCode(userDto.getPostalCode());
        user.setCountry(userDto.getCountry());
        
        User updatedUser = userRepository.save(user);
        
        // Publish user updated event
        UserEvent event = UserEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("UPDATED")
            .userId(updatedUser.getId())
            .username(updatedUser.getUsername())
            .email(updatedUser.getEmail())
            .timestamp(LocalDateTime.now())
            .build();
        userEventProducer.publishUserEvent(event);
        
        log.info("User updated successfully with ID: {}", updatedUser.getId());
        return CompletableFuture.completedFuture(userMapper.toDto(updatedUser));
    }

    /**
     * Resilience4j fallback invoked when {@link #updateUser(Long, UserDto)} fails. Logs
     * the error and returns a completed future with a {@code null} user payload.
     *
     * <pre>
     * updateUser fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the user ID that was being updated
     * @param userDto the profile data that failed to persist
     * @param exception the exception that caused the primary method to fail
     * @return a completed future containing {@code null} instead of user data
     */
    public CompletableFuture<UserDto> updateUserFallback(Long id, UserDto userDto, Exception exception) {
        log.error("Fallback triggered for update user: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Deletes a user by primary key after publishing a {@code DELETED} user event and
     * evicting the cached user entry. The entity is removed from the database only after
     * the event is published.
     *
     * <pre>
     * deleteUser(id)
     *       |
     *       v
     * userRepository.findById(id)
     *       |
     *       +---- empty? ---- yes ----> throw ResourceNotFoundException
     *       |
     *       v
     * Build & publish UserEvent .... DELETED
     *       |
     *       v
     * userRepository.delete(user)
     *       |
     *       v
     * @CacheEvict .... user-cache key=id
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the primary key of the user to delete
     * @return a completed future with no payload indicating successful deletion
     * @throws ResourceNotFoundException if no user exists with the given ID
     */
    @Transactional
    @CacheEvict(value = "user-cache", key = "#id")
    @CircuitBreaker(name = "user-service", fallbackMethod = "deleteUserFallback")
    @Retry(name = "user-service")
    @Bulkhead(name = "user-service")
    @TimeLimiter(name = "user-service")
    public CompletableFuture<Void> deleteUser(Long id) {
        log.info("Deleting user with ID: {}", id);
        User user = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
        
        // Publish user deleted event
        UserEvent event = UserEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("DELETED")
            .userId(user.getId())
            .username(user.getUsername())
            .email(user.getEmail())
            .timestamp(LocalDateTime.now())
            .build();
        userEventProducer.publishUserEvent(event);
        
        userRepository.delete(user);
        log.info("User deleted successfully with ID: {}", id);
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Resilience4j fallback invoked when {@link #deleteUser(Long)} fails. Logs the error
     * and returns a completed void future without performing deletion.
     *
     * <pre>
     * deleteUser fails
     *       |
     *       v
     * Resilience4j triggers fallback
     *       |
     *       v
     * Log error .... exception.getMessage()
     *       |
     *       v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the user ID that failed to delete
     * @param exception the exception that caused the primary method to fail
     * @return a completed void future indicating fallback handled the failure
     */
    public CompletableFuture<Void> deleteUserFallback(Long id, Exception exception) {
        log.error("Fallback triggered for delete user: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
