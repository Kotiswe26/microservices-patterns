package com.key.authservice.config;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2RefreshTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationConsentService;

import org.springframework.util.StringUtils;

import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

/**
 * Core Spring Authorization Server (SAS) configuration.
 * <p>
 * Registers three essential OAuth2 building blocks:
 * <ol>
 *   <li>OAuth2 client(s) allowed to request tokens</li>
 *   <li>RSA key pair used to sign JWTs and publish JWKS</li>
 *   <li>Issuer URI ({@code iss} claim) that all resource servers must trust</li>
 * </ol>
 */
@Configuration
public class AuthorizationServerConfig {

    /**
     * Defines the OAuth2 client applications (e.g. Postman, API Gateway) that may
     * call {@code POST /oauth2/token}.
     * <p>
     * Registers {@code ecommerce-client} with password, client_credentials, and
     * refresh_token grants. Stored in memory — clients are lost on restart
     * (acceptable for dev; use {@code JdbcRegisteredClientRepository} in production).
     *
     * @return in-memory repository containing the ecommerce OAuth2 client
     */
    @Bean
    public RegisteredClientRepository registeredClientRepository(
            @Value("${auth.oauth.client-id:ecommerce-client}") String clientId,
            @Value("${auth.oauth.client-secret:secret}") String clientSecret,
            PasswordEncoder passwordEncoder) {
        RegisteredClient ecommerceClient = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(clientId)
                .clientSecret(passwordEncoder.encode(clientSecret))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.PASSWORD)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .scope(OidcScopes.OPENID)
                .scope("read")
                .scope("write")
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofHours(1))
                        .refreshTokenTimeToLive(Duration.ofDays(7))
                        .build())
                .build();

        return new InMemoryRegisteredClientRepository(ecommerceClient);
    }

    /**
     * Provides the RSA-2048 key pair for signing JWT access tokens.
     * <p>
     * The public key is exposed at {@code /.well-known/jwks.json} so the API Gateway
     * and business services can verify token signatures without calling auth-service
     * on every request. A new key pair is generated on each startup in dev —
     * existing tokens become invalid after restart.
     *
     * @return JWK source containing the RSA public/private key
     * @throws Exception if the JVM cannot generate an RSA key pair
     */
    @Bean
    public JWKSource<SecurityContext> jwkSource(
            @Value("${auth.jwt.private-key-pem:}") String privateKeyPem,
            @Value("${auth.jwt.public-key-pem:}") String publicKeyPem) throws Exception {

        RSAKey rsaKey;
        if (StringUtils.hasText(privateKeyPem) && StringUtils.hasText(publicKeyPem)) {
            RSAPrivateKey privateKey = loadPrivateKey(privateKeyPem);
            RSAPublicKey publicKey = loadPublicKey(publicKeyPem);
            rsaKey = new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyID("persistent-key")
                    .build();
        } else {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            var keyPair = gen.generateKeyPair();
            rsaKey = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .privateKey((RSAPrivateKey) keyPair.getPrivate())
                    .keyID(UUID.randomUUID().toString())
                    .build();
        }

        return new ImmutableJWKSet<>(new JWKSet(rsaKey));
    }

    private RSAPrivateKey loadPrivateKey(String pem) throws Exception {
        byte[] decoded = decodePem(pem);
        return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(decoded));
    }

    private RSAPublicKey loadPublicKey(String pem) throws Exception {
        byte[] decoded = decodePem(pem);
        return (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(decoded));
    }

    private byte[] decodePem(String pem) {
        String normalized = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(normalized);
    }

    /**
     * Sets the OAuth2 issuer identifier embedded in every JWT as the {@code iss} claim.
     * <p>
     * Must exactly match {@code spring.security.oauth2.resourceserver.jwt.issuer-uri}
     * configured on the API Gateway and all business services, or token validation fails.
     *
     * @param issuerUri value from {@code auth.issuer-uri} / {@code AUTH_SERVICE_ISSUER_URI}
     * @return authorization server settings with the configured issuer
     */
    @Bean
    public AuthorizationServerSettings authorizationServerSettings(
            @Value("${auth.issuer-uri:http://auth-service:8090}") String issuerUri) {
        return AuthorizationServerSettings.builder()
                .issuer(issuerUri)
                .build();
    }

    @Bean
    public OAuth2AuthorizationService authorizationService() {
        return new InMemoryOAuth2AuthorizationService();
    }

    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService() {
        return new InMemoryOAuth2AuthorizationConsentService();
    }

    @Bean
    public JwtEncoder jwtEncoder(JWKSource<SecurityContext> jwkSource) {
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public OAuth2TokenGenerator<?> tokenGenerator(
            JwtEncoder jwtEncoder,
            OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer) {
        JwtGenerator jwtGenerator = new JwtGenerator(jwtEncoder);
        jwtGenerator.setJwtCustomizer(tokenCustomizer);
        OAuth2AccessTokenGenerator accessTokenGenerator = new OAuth2AccessTokenGenerator();
        OAuth2RefreshTokenGenerator refreshTokenGenerator = new OAuth2RefreshTokenGenerator();
        return new DelegatingOAuth2TokenGenerator(jwtGenerator, accessTokenGenerator, refreshTokenGenerator);
    }
}
