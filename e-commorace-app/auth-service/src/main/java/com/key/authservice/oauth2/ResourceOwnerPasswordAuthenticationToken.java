package com.key.authservice.oauth2;

import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationGrantAuthenticationToken;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Authentication token representing an OAuth2 Resource Owner Password Credentials grant.
 * <p>
 * Carries the client's identity ({@code clientPrincipal}), the end-user's
 * {@code username} and {@code password}, and optional requested {@code scopes}.
 * Created by {@link ResourceOwnerPasswordAuthenticationConverter} and processed
 * by {@link ResourceOwnerPasswordAuthenticationProvider}.
 *
 * @see ResourceOwnerPasswordAuthenticationConverter
 * @see ResourceOwnerPasswordAuthenticationProvider
 */
public class ResourceOwnerPasswordAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    private final String username;
    private final String password;
    private final Set<String> scopes;

    /**
     * Builds a password-grant authentication token from the token endpoint request.
     *
     * @param clientPrincipal      authenticated OAuth2 client (from HTTP Basic header)
     * @param username             end-user login name from request parameter
     * @param password             end-user plain password from request parameter
     * @param scopes               requested OAuth2 scopes; empty set if none requested
     * @param additionalParameters any extra form parameters from the token request
     */
    public ResourceOwnerPasswordAuthenticationToken(
            Authentication clientPrincipal,
            String username,
            String password,
            Set<String> scopes,
            @Nullable Map<String, Object> additionalParameters) {
        super(AuthorizationGrantType.PASSWORD, clientPrincipal, additionalParameters);
        this.username = username;
        this.password = password;
        this.scopes = scopes != null ? Set.copyOf(scopes) : Collections.emptySet();
    }

    /**
     * @return the end-user login name submitted in the token request
     */
    public String getUsername() {
        return username;
    }

    /**
     * @return the end-user plain password submitted in the token request (never logged or stored)
     */
    public String getPassword() {
        return password;
    }

    /**
     * @return OAuth2 scopes requested by the client; may be empty (defaults to all client scopes)
     */
    public Set<String> getScopes() {
        return scopes;
    }
}
