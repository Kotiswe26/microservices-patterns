package com.key.authservice.config;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.oauth2.ResourceOwnerPasswordAuthenticationConverter;
import com.key.authservice.oauth2.ResourceOwnerPasswordAuthenticationProvider;
import com.key.authservice.repository.AuthUserRepository;
import com.key.authservice.service.UserDetailsServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

import java.util.stream.Collectors;

/**
 * HTTP security configuration for auth-service.
 * <p>
 * Defines two ordered {@link SecurityFilterChain} beans:
 * <ol>
 *   <li><strong>Chain 1</strong> — OAuth2 Authorization Server endpoints ({@code /oauth2/token}, JWKS)</li>
 *   <li><strong>Chain 2</strong> — everything else (health, internal API, login form)</li>
 * </ol>
 * Also wires the custom password grant, BCrypt encoder, and JWT claim enrichment.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Secures OAuth2 Authorization Server endpoints (Order 1 — highest priority).
     * <p>
     * Applies SAS default security, enables OIDC, registers the custom password-grant
     * converter and provider, and redirects unauthenticated browser requests to {@code /login}.
     *
     * @param http                   Spring Security HTTP configurer
     * @param authenticationManager  validates username/password during password grant
     * @param authorizationService   stores issued tokens and authorizations
     * @param tokenGenerator         signs JWT access and refresh tokens
     * @return security filter chain for SAS endpoints
     * @throws Exception if the filter chain cannot be built
     */
    @Bean
    @Order(1)
    public SecurityFilterChain authorizationServerSecurityFilterChain(
            HttpSecurity http,
            AuthenticationManager authenticationManager,
            OAuth2AuthorizationService authorizationService,
            OAuth2TokenGenerator<?> tokenGenerator) throws Exception {

        OAuth2AuthorizationServerConfiguration.applyDefaultSecurity(http);
        http.getConfigurer(OAuth2AuthorizationServerConfigurer.class)
                .oidc(oidc -> {})
                .tokenEndpoint(tokenEndpoint -> tokenEndpoint
                        .accessTokenRequestConverters(converters ->
                                converters.add(new ResourceOwnerPasswordAuthenticationConverter()))
                        .authenticationProviders(providers ->
                                providers.add(new ResourceOwnerPasswordAuthenticationProvider(
                                        authenticationManager, authorizationService, tokenGenerator))));
        http.exceptionHandling(ex ->
                ex.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")));
        return http.build();
    }

    /**
     * Secures all non-OAuth2 endpoints (Order 2).
     * <p>
     * Permits {@code /actuator/health} (K8s probes) and {@code /internal/**}
     * (user-service Feign calls) without authentication. All other paths require login.
     *
     * @param http Spring Security HTTP configurer
     * @return default security filter chain
     * @throws Exception if the filter chain cannot be built
     */
    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers("/internal/**", "/api/auth/logout"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/api/auth/logout").permitAll()
                        .anyRequest().authenticated()
                )
                .formLogin(form -> {});
        return http.build();
    }

    /**
     * Creates the central authentication manager used by the password grant provider.
     * <p>
     * Delegates to {@link DaoAuthenticationProvider} which loads users via
     * {@link UserDetailsServiceImpl} and verifies passwords with BCrypt.
     *
     * @param userDetailsService loads {@link com.key.authservice.entity.AuthUser} from DB
     * @param passwordEncoder    BCrypt encoder for password comparison
     * @return authentication manager for username/password login
     */
    @Bean
    public AuthenticationManager authenticationManager(
            UserDetailsServiceImpl userDetailsService,
            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /**
     * BCrypt password encoder (strength 12).
     * <p>
     * Used when saving passwords in {@link com.key.authservice.controller.InternalUserController}
     * and when comparing passwords during login. Must stay consistent with user-service encoding.
     *
     * @return BCrypt {@link PasswordEncoder} bean
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Enriches JWT access tokens with custom claims before signing.
     * <p>
     * Adds:
     * <ul>
     *   <li>{@code roles} — list of authorities, e.g. {@code ["ROLE_CUSTOMER"]}</li>
     *   <li>{@code username} — authenticated login name</li>
     *   <li>{@code jti} — unique token ID (UUID) for future Redis blacklist / logout</li>
     * </ul>
     * Business services read {@code roles} for {@code @PreAuthorize} checks.
     *
     * @return OAuth2 token customizer applied during JWT encoding
     */
    @Bean
    public OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(AuthUserRepository authUserRepository) {
        return context -> {
            if (context.getTokenType().getValue().equals("access_token")) {
                Authentication principal = context.getPrincipal();
                var roles = principal.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(Collectors.toList());
                AuthUser authUser = authUserRepository.findByUsername(principal.getName()).orElse(null);
                String subject = authUser != null && authUser.getExternalUserId() != null
                        ? authUser.getExternalUserId().toString()
                        : principal.getName();
                context.getClaims()
                        .subject(subject)
                        .claim("roles", roles)
                        .claim("username", principal.getName())
                        .claim("userId", authUser != null ? authUser.getExternalUserId() : null)
                        .id(java.util.UUID.randomUUID().toString());
            }
        };
    }
}
