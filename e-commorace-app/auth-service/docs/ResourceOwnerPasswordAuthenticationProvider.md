# ResourceOwnerPasswordAuthenticationProvider

> **Package:** `com.key.authservice.oauth2`  
> **Source:** [`ResourceOwnerPasswordAuthenticationProvider.java`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationProvider.java)  
> **Type:** Plain class — instantiated in `SecurityConfig`, not a Spring `@Bean`  
> **Spec:** [RFC 6749 § 4.3 — Resource Owner Password Credentials](https://datatracker.ietf.org/doc/html/rfc6749#section-4.3) *(deprecated in OAuth 2.1)*

---

## Overview

`ResourceOwnerPasswordAuthenticationProvider` is the **core authentication engine** of the custom password grant. It receives a [`ResourceOwnerPasswordAuthenticationToken`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java) from the converter, validates the OAuth2 client and end-user, generates signed tokens, persists the authorization, and returns tokens to the caller.

| Aspect | Detail |
|--------|--------|
| 🎯 **Input** | `ResourceOwnerPasswordAuthenticationToken` (from converter) |
| 📤 **Output** | `OAuth2AccessTokenAuthenticationToken` (access + optional refresh token) |
| 🔐 **User auth** | Delegates to `AuthenticationManager` → BCrypt check against `auth_users` |
| 🎫 **Token minting** | Delegates to `OAuth2TokenGenerator` → JWT + refresh token |
| 💾 **Persistence** | Saves `OAuth2Authorization` via `OAuth2AuthorizationService` |
| ⚡ **Role** | Authenticate + authorize + issue tokens |

> 💡 **Pipeline position:** Converter parses the HTTP request → **Provider does the real work** → SAS returns JSON token response to the client.

---

## Position in the Password Grant Pipeline

```mermaid
flowchart LR
    REQ["POST /oauth2/token<br/>grant_type=password"]

    REQ --> CONV["📥 Converter<br/><i>parse request</i>"]
    CONV --> TOK["📦 Token<br/><i>hold credentials</i>"]
    TOK --> PROV["🔐 Provider<br/><i>this class</i>"]
    PROV --> RESP["✅ OAuth2AccessTokenAuthenticationToken<br/><i>access + refresh</i>"]

    style CONV fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style TOK fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style PROV fill:#e8f5e9,stroke:#4CAF50,stroke-width:3px
    style RESP fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
```

| Class | Responsibility |
|-------|----------------|
| [`ResourceOwnerPasswordAuthenticationConverter`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationConverter.java) | Parse form body → build token |
| [`ResourceOwnerPasswordAuthenticationToken`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java) | Carry credentials between converter and provider |
| **Provider** *(this class)* | Validate, authenticate, issue tokens, persist |

---

## Dependencies

The provider is constructed with three collaborators injected from `SecurityConfig`:

```java
new ResourceOwnerPasswordAuthenticationProvider(
    authenticationManager,   // from SecurityConfig
    authorizationService,    // from AuthorizationServerConfig
    tokenGenerator)          // from AuthorizationServerConfig
```

```mermaid
flowchart TB
    PROV["ResourceOwnerPasswordAuthenticationProvider"]

    PROV --> AM["🔓 AuthenticationManager<br/><i>SecurityConfig</i>"]
    PROV --> AS["💾 OAuth2AuthorizationService<br/><i>AuthorizationServerConfig</i>"]
    PROV --> TG["🎫 OAuth2TokenGenerator<br/><i>AuthorizationServerConfig</i>"]

    AM --> UDS["UserDetailsServiceImpl"]
    AM --> PE["PasswordEncoder (BCrypt)"]
    TG --> JE["JwtEncoder + tokenCustomizer"]
    TG --> RT["RefreshTokenGenerator"]

    style PROV fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
    style AM fill:#fff3e0,stroke:#FF9800
    style AS fill:#e8f4fd,stroke:#2196F3
    style TG fill:#f3e5f5,stroke:#9C27B0
```

| Dependency | Source | Used for |
|------------|--------|----------|
| `AuthenticationManager` | `SecurityConfig.authenticationManager()` | Validate `username` + `password` against DB |
| `OAuth2AuthorizationService` | `AuthorizationServerConfig.authorizationService()` | Persist issued tokens & authorization record |
| `OAuth2TokenGenerator` | `AuthorizationServerConfig.tokenGenerator()` | Sign JWT access token + generate refresh token |

---

## Registration — Where It's Wired

```java
// SecurityConfig.java — authorizationServerSecurityFilterChain
.tokenEndpoint(tokenEndpoint -> tokenEndpoint
    .accessTokenRequestConverters(converters ->
        converters.add(new ResourceOwnerPasswordAuthenticationConverter()))
    .authenticationProviders(providers ->
        providers.add(new ResourceOwnerPasswordAuthenticationProvider(
            authenticationManager, authorizationService, tokenGenerator))));
```

SAS invokes `supports()` to find a matching provider, then calls `authenticate()` on this class when the token type is `ResourceOwnerPasswordAuthenticationToken`.

---

## `authenticate()` — Five-Step Flow

```mermaid
flowchart TB
    START["authenticate(ResourceOwnerPasswordAuthenticationToken)"]

    START --> S1["① Validate OAuth2 client<br/><i>authenticated + password grant allowed</i>"]
    S1 --> S2["② Authenticate end-user<br/><i>AuthenticationManager + BCrypt</i>"]
    S2 --> S3["③ Resolve authorized scopes<br/><i>requested vs client scopes</i>"]
    S3 --> S4["④ Generate tokens<br/><i>JWT access + optional refresh</i>"]
    S4 --> S5["⑤ Save OAuth2Authorization<br/><i>authorizationService.save()</i>"]
    S5 --> DONE["Return OAuth2AccessTokenAuthenticationToken"]

    S1 -->|fail| E1["invalid_client / unauthorized_client"]
    S2 -->|fail| E2["invalid_grant"]
    S3 -->|fail| E3["invalid_scope"]
    S4 -->|fail| E4["server_error"]

    style S1 fill:#e3f2fd,stroke:#2196F3
    style S2 fill:#fff3e0,stroke:#FF9800
    style S3 fill:#f3e5f5,stroke:#9C27B0
    style S4 fill:#e8f5e9,stroke:#4CAF50
    style S5 fill:#e8f4fd,stroke:#2196F3
    style DONE fill:#c8e6c9,stroke:#2E7D32
    style E1 fill:#ffebee,stroke:#F44336
    style E2 fill:#ffebee,stroke:#F44336
    style E3 fill:#ffebee,stroke:#F44336
    style E4 fill:#ffebee,stroke:#F44336
```

### Step-by-step detail

| Step | Method / code | What happens |
|:----:|---------------|--------------|
| **①** | `getAuthenticatedClientElseThrowInvalidClient()` | Extracts `OAuth2ClientAuthenticationToken` from token principal; ensures client is authenticated |
| **①b** | `registeredClient.getAuthorizationGrantTypes()` | Verifies client is registered for `password` grant → else `unauthorized_client` |
| **②** | `authenticationManager.authenticate(UsernamePasswordAuthenticationToken)` | Loads user from `auth_users`, BCrypt password check; any failure → `invalid_grant` |
| **③** | `resolveAuthorizedScopes()` | Empty scopes → all client scopes; otherwise validate each requested scope |
| **④a** | `tokenGenerator.generate(accessTokenContext)` | Builds signed JWT (via `JwtGenerator` + `tokenCustomizer`) |
| **④b** | `tokenGenerator.generate(refreshTokenContext)` | Generates opaque refresh token if client supports `refresh_token` grant |
| **⑤** | `authorizationService.save(authorizationBuilder.build())` | Persists access token, refresh token, principal, scopes |
| **Return** | `new OAuth2AccessTokenAuthenticationToken(...)` | SAS serializes this into the JSON token response |

---

## Full Sequence Diagram

```mermaid
sequenceDiagram
    participant SAS as SAS Token Endpoint
    participant PR as Provider (this class)
    participant AM as AuthenticationManager
    participant DB as auth_users
    participant TG as tokenGenerator
    participant TC as tokenCustomizer
    participant AS as authorizationService

    SAS->>PR: authenticate(passwordToken)
    PR->>PR: ① Validate client + password grant
    PR->>AM: ② authenticate(username, password)
    AM->>DB: Load AuthUser
    DB-->>AM: BCrypt hash + roles
    AM-->>PR: ✅ Authenticated principal
    PR->>PR: ③ resolveAuthorizedScopes()
    PR->>TG: ④ generate(ACCESS_TOKEN context)
    TG->>TC: Add roles, userId, jti claims
    TC-->>TG: Enriched JWT
    TG-->>PR: Signed access token
    PR->>TG: ④ generate(REFRESH_TOKEN context)
    TG-->>PR: Opaque refresh token
    PR->>AS: ⑤ save(OAuth2Authorization)
    PR-->>SAS: OAuth2AccessTokenAuthenticationToken
    SAS-->>SAS: JSON response to client
```

---

## Scope Resolution — `resolveAuthorizedScopes()`

| Requested scopes | Client scopes (`ecommerce-client`) | Result |
|------------------|-----------------------------------|--------|
| *(none / empty)* | `openid`, `read`, `write` | All client scopes granted |
| `openid read` | `openid`, `read`, `write` | `{openid, read}` |
| `admin` | `openid`, `read`, `write` | ❌ `invalid_scope` |
| `openid admin` | `openid`, `read`, `write` | ❌ `invalid_scope` (partial invalid) |

```java
// Empty scopes → default to all client scopes
if (CollectionUtils.isEmpty(requestedScopes)) {
    authorizedScopes.addAll(registeredClient.getScopes());
    return authorizedScopes;
}

// Each requested scope must exist on the client
for (String scope : requestedScopes) {
    if (!registeredClient.getScopes().contains(scope)) {
        throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_SCOPE);
    }
    authorizedScopes.add(scope);
}
```

---

## Token Generation

### Access token (JWT)

Built via `DefaultOAuth2TokenContext` with:

| Context field | Value |
|---------------|-------|
| `registeredClient` | `ecommerce-client` config |
| `principal` | Authenticated user (`Authentication` with roles) |
| `tokenType` | `ACCESS_TOKEN` |
| `authorizationGrantType` | `PASSWORD` |
| `authorizedScopes` | Resolved scope set |

The `tokenGenerator` delegates to `JwtGenerator`, which applies `SecurityConfig.tokenCustomizer` to add `roles`, `username`, `userId`, and `jti` before signing.

### Refresh token (opaque)

| Condition | Behavior |
|-----------|----------|
| Client has `refresh_token` grant | Generates opaque refresh token (7-day TTL from `TokenSettings`) |
| Client lacks `refresh_token` grant | `refreshToken` stays `null` in response |

### Token TTL (from `AuthorizationServerConfig`)

| Token | TTL |
|-------|-----|
| Access token (JWT) | 1 hour |
| Refresh token | 7 days |

---

## Authorization Persistence

After token generation, the provider builds and saves an `OAuth2Authorization`:

| Field | Value |
|-------|-------|
| `registeredClient` | OAuth2 client that requested the token |
| `principalName` | Authenticated username |
| `authorizationGrantType` | `password` |
| `authorizedScopes` | Resolved scopes |
| `accessToken` | JWT value + claims metadata |
| `refreshToken` | Opaque value (if generated) |
| `attribute(Principal)` | Full `Authentication` object for later use |

> ⚠️ **Dev note:** `InMemoryOAuth2AuthorizationService` — authorizations are lost on restart. Refresh tokens issued before restart become invalid.

---

## Error Codes

| OAuth2 error | Thrown when | Step |
|--------------|-------------|:----:|
| `invalid_client` | Client principal missing or not authenticated | ① |
| `unauthorized_client` | Client not registered for `password` grant | ① |
| `invalid_grant` | Wrong username/password, disabled account, or user not found | ② |
| `invalid_scope` | Requested scope not allowed for client | ③ |
| `server_error` | `tokenGenerator` returned `null` for access token | ④ |

> Converter-level `invalid_request` errors (missing `username`/`password`) are thrown **before** this provider runs. See [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md).

---

## Scenarios

| Scenario | Provider outcome |
|----------|------------------|
| ✅ Valid client + valid user credentials | `200 OK` with `access_token` + `refresh_token` |
| ✅ Valid client + user, no scope requested | All client scopes (`openid`, `read`, `write`) in token |
| ✅ Valid client + `scope=openid read` | Only `openid` and `read` in token |
| ❌ Valid client + wrong password | `invalid_grant` |
| ❌ Valid client + unknown username | `invalid_grant` |
| ❌ Unauthenticated client | `invalid_client` |
| ❌ Client without password grant registered | `unauthorized_client` |
| ❌ `scope=admin` (not on client) | `invalid_scope` |
| ❌ Token generator failure | `server_error` |

---

## `supports()` Method

```java
@Override
public boolean supports(Class<?> authentication) {
    return ResourceOwnerPasswordAuthenticationToken.class.isAssignableFrom(authentication);
}
```

SAS calls this to select the right `AuthenticationProvider`. This provider **only** handles `ResourceOwnerPasswordAuthenticationToken` — all other grant types use built-in SAS providers.

---

## Private Helpers

### `getAuthenticatedClientElseThrowInvalidClient()`

| Check | On failure |
|-------|------------|
| Principal is `OAuth2ClientAuthenticationToken` | `invalid_client` |
| Client token `isAuthenticated()` == true | `invalid_client` |

The client is authenticated by SAS **before** the converter runs (HTTP Basic or form `client_id`/`client_secret`).

### `resolveAuthorizedScopes()`

| Input | Output |
|-------|--------|
| Empty `requestedScopes` | All scopes registered on the client |
| Non-empty `requestedScopes` | Intersection validated against client — each must exist |

---

## Successful Response Shape

After `authenticate()` returns, SAS serializes the token response:

```json
{
  "access_token": "eyJhbGciOiJSUzI1NiIs...",
  "token_type": "Bearer",
  "expires_in": 3600,
  "refresh_token": "bG8xYzJkM2U0ZjU...",
  "scope": "openid read write"
}
```

### Decoded access token claims (via `tokenCustomizer`)

```json
{
  "sub": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "iss": "http://auth-service:8090",
  "roles": ["ROLE_CUSTOMER"],
  "username": "john",
  "userId": 42,
  "jti": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
  "scope": ["openid", "read", "write"]
}
```

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Parse HTTP form parameters | [`ResourceOwnerPasswordAuthenticationConverter`](./ResourceOwnerPasswordAuthenticationConverter.md) |
| Authenticate OAuth2 client | SAS client authentication filter (before converter) |
| Load user from database | `UserDetailsServiceImpl` (via `AuthenticationManager`) |
| Sign JWT / RSA keys | `AuthorizationServerConfig.jwkSource()` + `jwtEncoder` |
| Add custom JWT claims | `SecurityConfig.tokenCustomizer` |
| Register OAuth2 clients | `AuthorizationServerConfig.registeredClientRepository()` |

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Password never stored/logged | 🟢 | Used only in-memory for BCrypt `matches()` |
| Generic `invalid_grant` on auth failure | 🟢 | Does not reveal whether username exists |
| Client validated before user | 🟢 | Prevents user enumeration without valid client |
| Password grant in OAuth 2.1 | 🟡 | Deprecated — acceptable for trusted first-party apps |
| In-memory authorization store | 🟡 | Refresh tokens lost on restart (dev) |
| Scope validation | 🟢 | Prevents clients from requesting unauthorized scopes |

---

## Testing Checklist

| Test case | Expected OAuth2 error / result |
|-----------|-------------------------------|
| Valid `ecommerce-client` + valid user | `200 OK` + tokens |
| Valid client + wrong password | `invalid_grant` |
| No client credentials | `invalid_client` |
| Client without password grant | `unauthorized_client` |
| `scope=invalid_scope` | `invalid_scope` |
| No scope param | Token contains all client scopes |
| Disabled user account | `invalid_grant` |

### Example curl

```bash
curl -X POST http://localhost:8090/oauth2/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -H "Authorization: Basic $(echo -n 'ecommerce-client:secret' | base64)" \
  -d "grant_type=password&username=admin&password=admin123&scope=openid%20read%20write"
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`ResourceOwnerPasswordAuthenticationConverter`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationConverter.java) | Produces the token this provider consumes |
| [`ResourceOwnerPasswordAuthenticationToken`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java) | Input DTO for `authenticate()` — see [`ResourceOwnerPasswordAuthenticationToken.md`](./ResourceOwnerPasswordAuthenticationToken.md) |
| [`SecurityConfig.java`](../src/main/java/com/key/authservice/config/SecurityConfig.java) | Registers provider + supplies `authenticationManager` |
| [`AuthorizationServerConfig.java`](../src/main/java/com/key/authservice/config/AuthorizationServerConfig.java) | Supplies `authorizationService` + `tokenGenerator` |
| [`UserDetailsServiceImpl`](../src/main/java/com/key/authservice/service/UserDetailsServiceImpl.java) | Loads `AuthUser` for password check |

---

## See also

- [`ResourceOwnerPasswordAuthenticationToken.md`](./ResourceOwnerPasswordAuthenticationToken.md) — in-flight data carrier (input to this provider)
- [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md) — request parsing (step before this provider)
- [`SecurityConfig.md`](./SecurityConfig.md) — filter chains and bean wiring
- [`AuthorizationServerConfig.md`](./AuthorizationServerConfig.md) — token generator, client registration, JWKS
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation
- [`AUTH_SERVICE_FLOW_DIAGRAMS.md`](../AUTH_SERVICE_FLOW_DIAGRAMS.md) — login sequence diagrams

---

*Last updated: July 2026*
