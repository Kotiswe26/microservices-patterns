package com.key.authservice.config;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.repository.AuthUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seeds a default admin account on first application startup.
 * <p>
 * Runs once after the Spring context is ready. If no user with the configured
 * admin username exists in {@code auth_users}, creates one with {@code ROLE_ADMIN}.
 * Credentials are overridable via {@code auth.admin.username} and
 * {@code auth.admin.password} (or K8s {@code auth-secret}).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AdminUserInitializer implements ApplicationRunner {

    private final AuthUserRepository authUserRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${auth.admin.username:admin}")
    private String adminUsername;

    @Value("${auth.admin.password:admin123}")
    private String adminPassword;

    /**
     * Checks for an existing admin user and inserts one if absent.
     * <p>
     * Idempotent — safe on every restart; skips insert when admin already exists.
     *
     * @param args Spring Boot application arguments (unused)
     */
    @Override
    public void run(ApplicationArguments args) {
        if (authUserRepository.findByUsername(adminUsername).isPresent()) {
            return;
        }

        AuthUser admin = AuthUser.builder()
                .username(adminUsername)
                .externalUserId(1L)
                .password(passwordEncoder.encode(adminPassword))
                .roles("ROLE_ADMIN")
                .enabled(true)
                .build();
        authUserRepository.save(admin);
        log.info("Seeded default admin user '{}'", adminUsername);
    }
}
