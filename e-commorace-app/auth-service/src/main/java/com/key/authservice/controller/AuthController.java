package com.key.authservice.controller;

import com.key.authservice.service.TokenBlacklistService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final TokenBlacklistService tokenBlacklistService;
    private final JwtDecoder jwtDecoder;

    /**
     * Handles {@code POST /api/auth/logout} by revoking the caller's JWT so it cannot be
     * reused until natural expiry. Extracts the Bearer token from the Authorization header,
     * decodes it to obtain the JWT ID ({@code jti}) and expiration, stores the {@code jti} in
     * the Redis blacklist for the remaining token lifetime, and returns 204 No Content on
     * success. Returns 400 when the header is missing or malformed, and 401 when decoding fails.
     *
     * <pre>
     * HTTP POST /api/auth/logout (rate-limited)
     *     |
     *     v
     * Authorization header present and starts with "Bearer "?
     *     |
     *     v
     * no....return 400 Bad Request
     *     |
     *     v
     * jwtDecoder.decode(token after "Bearer ")
     *     |
     *     v
     * decode failed?....return 401 Unauthorized
     *     |
     *     v
     * jti and expiresAt both non-null?
     *     |
     *     v
     * yes....blacklistToken(jti, ttlSeconds until expiry)
     *     |
     *     v
     * return 204 No Content
     * </pre>
     *
     * @param authHeader the {@code Authorization} header value, expected as {@code Bearer &lt;token&gt;}
     * @return {@code 204 No Content} on successful logout, {@code 400} for invalid header,
     *         or {@code 401} when the token cannot be decoded
     */
    @PostMapping("/logout")
    @RateLimiter(name = "auth-service")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.badRequest().build();
        }

        try {
            Jwt jwt = jwtDecoder.decode(authHeader.substring(7));
            String jti = jwt.getId();
            Instant expiresAt = jwt.getExpiresAt();
            if (jti != null && expiresAt != null) {
                long ttlSeconds = Duration.between(Instant.now(), expiresAt).getSeconds();
                tokenBlacklistService.blacklistToken(jti, ttlSeconds);
            }
            return ResponseEntity.noContent().build();
        } catch (Exception ex) {
            return ResponseEntity.status(401).build();
        }
    }
}
