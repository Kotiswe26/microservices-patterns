package com.key.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /**
     * Gateway security filter chain.
     *
     * PUBLIC paths (no token needed):
     *  - /oauth2/**           → token endpoint on auth-service (proxied through gateway)
     *  - /login               → authorization code flow login page (future)
     *  - /api/users (POST)    → user registration — must be public or new users can never register
     *  - /api/inventory/products (GET) → product catalog browsing (public per access matrix)
     *  - /actuator/health     → K8s probes
     *  - /fallback/**         → circuit breaker fallback responses
     *
     * AUTHENTICATED paths: everything else requires a valid, non-expired JWT.
     *
     * The gateway does NOT check roles — that is done inside each downstream service
     * using @PreAuthorize. The gateway's job is:
     *  1. Reject tokens that are expired or have wrong signature (401).
     *  2. Pass valid tokens to downstream via the Authorization header.
     *
     * The gateway also adds X-User-Id and X-User-Roles headers so services
     * can read them without decoding the JWT themselves (optional, documented below).
     */
    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(csrf -> csrf.disable())  // APIs use JWT, not cookies — CSRF not applicable
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/oauth2/**", "/login").permitAll()
                        .pathMatchers("POST", "/api/auth/logout").authenticated()
                        .pathMatchers("POST", "/api/users").permitAll()   // registration
                        .pathMatchers("GET", "/api/inventory/products", "/api/inventory/products/**").permitAll()
                        .pathMatchers("/actuator/health").permitAll()
                        .pathMatchers("/fallback/**").permitAll()
                        .anyExchange().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> {})  // issuer-uri is configured in application.yml above
                )
                .build();
    }
}
