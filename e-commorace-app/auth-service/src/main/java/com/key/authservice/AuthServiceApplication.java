package com.key.authservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the Auth Service — the platform's OAuth2 Authorization Server.
 * <p>
 * This application starts a Spring Boot process that:
 * <ul>
 *   <li>Issues signed JWT access tokens after username/password login</li>
 *   <li>Publishes RSA public keys at {@code /.well-known/jwks.json}</li>
 *   <li>Stores login credentials in the {@code auth_service} MySQL database</li>
 *   <li>Exposes an internal endpoint for user-service to register new credentials</li>
 * </ul>
 * Runs on port {@code 8090} by default. See {@code application.yml} and
 * {@link com.key.authservice.config.AuthorizationServerConfig} for OAuth2 setup.
 *
 * @see com.key.authservice.config.SecurityConfig
 * @see com.key.authservice.config.AuthorizationServerConfig
 */
@SpringBootApplication
public class AuthServiceApplication {

    /**
     * Boots the Spring application context and starts the embedded web server.
     *
     * @param args standard JVM command-line arguments (optional Spring profiles, etc.)
     */
    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
