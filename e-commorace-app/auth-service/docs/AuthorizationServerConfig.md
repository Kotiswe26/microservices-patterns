# AuthorizationServerConfig

> **Package:** `com.key.authservice.config`  
> **Source:** [`AuthorizationServerConfig.java`](../src/main/java/com/key/authservice/config/AuthorizationServerConfig.java)  
> **Framework:** [Spring Authorization Server (SAS)](https://docs.spring.io/spring-authorization-server/reference/)

---

## Overview

`AuthorizationServerConfig` is the **core OAuth2 / OIDC wiring** for auth-service. It registers seven Spring beans that Spring Security auto-discovers and injects into token endpoints, JWKS publishing, and the security filter chain.

| Building block | Bean | Purpose |
|:---:|---|---|
| 🔐 | `registeredClientRepository` | Which apps may call `/oauth2/token` |
| 🔑 | `jwkSource` | RSA key pair for signing & JWKS |
| 🏷️ | `authorizationServerSettings` | Issuer (`iss`) claim for all JWTs |
| 💾 | `authorizationService` | Persist issued tokens & authorizations |
| ✅ | `authorizationConsentService` | User scope consent (auth-code flows) |
| ✍️ | `jwtEncoder` | Low-level JWT signing engine |
| 🎫 | `tokenGenerator` | Orchestrates access + refresh token creation |

---

## Architecture

```mermaid
flowchart TB
    subgraph CONFIG["AuthorizationServerConfig"]
        direction TB
        RC["🔐 registeredClientRepository"]
        JWK["🔑 jwkSource"]
        ASS["🏷️ authorizationServerSettings"]
        OAS["💾 authorizationService"]
        OACS["✅ authorizationConsentService"]
        JE["✍️ jwtEncoder"]
        TG["🎫 tokenGenerator"]
    end

    subgraph CONSUMERS["Consumed by"]
        SEC["SecurityConfig<br/><i>filter chain</i>"]
        JWT["JwtDecoderConfig<br/><i>local decode</i>"]
        ROP["ResourceOwnerPasswordAuthenticationProvider"]
        JWKS["/.well-known/jwks.json"]
        RS["API Gateway & business services"]
    end

    RC --> SEC
    JWK --> JE
    JWK --> JWT
    JWK --> JWKS
    ASS --> SEC
    OAS --> SEC
    OAS --> ROP
    JE --> TG
    TG --> SEC
    TG --> ROP
    JWT --> RS
    JWKS --> RS

    style CONFIG fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style CONSUMERS fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
```

---

## Bean Reference

---

### 1. `registeredClientRepository`

```java
@Bean
public RegisteredClientRepository registeredClientRepository(...)
```

#### What it does

Stores which **OAuth2 clients** (applications) are permitted to request tokens from `POST /oauth2/token`.

#### Registered client: `ecommerce-client`

| Setting | Value | Description |
|---------|-------|-------------|
| **Auth methods** | `CLIENT_SECRET_BASIC`, `CLIENT_SECRET_POST` | Client proves identity via HTTP Basic header or form fields |
| **Grant types** | `password`, `client_credentials`, `refresh_token` | User login, machine-to-machine, token renewal |
| **Scopes** | `openid`, `read`, `write` | Permissions the client may request |
| **Access token TTL** | 1 hour | From `TokenSettings` |
| **Refresh token TTL** | 7 days | From `TokenSettings` |

#### Configuration properties

| Property | Default | Env override |
|----------|---------|--------------|
| `auth.oauth.client-id` | `ecommerce-client` | — |
| `auth.oauth.client-secret` | `secret` | — |

> ⚠️ **Dev note:** Uses `InMemoryRegisteredClientRepository` — client config is recreated on every restart (acceptable for dev).

#### Scenarios

| Scenario | Outcome |
|----------|---------|
| Postman / frontend calls `/oauth2/token` with valid `client_id` + `client_secret` | ✅ Client authenticated; flow continues |
| Wrong `client_id` or `client_secret` | ❌ `invalid_client` — rejected before user auth |
| Client requests a grant type it doesn't have | ❌ `unauthorized_client` |
| Service restarts | 🔄 In-memory client recreated from config (no data loss for client itself) |

#### When to use / change

| Environment | Recommendation |
|-------------|----------------|
| **Local dev** | Keep `InMemoryRegisteredClientRepository` |
| **Production** | Switch to `JdbcRegisteredClientRepository` — survives restarts, supports dynamic client management |
| **New clients** (mobile app, admin portal) | Add additional `RegisteredClient` entries with tailored grants & scopes |

#### Where it's used

Injected implicitly by Spring Authorization Server inside `SecurityConfig.authorizationServerSecurityFilterChain()` when validating every token request.

---

### 2. `jwkSource`

```java
@Bean
public JWKSource<SecurityContext> jwkSource(...)
```

#### What it does

Holds the **RSA-2048 key pair** used to sign JWT access tokens. The **public key** is published at `/.well-known/jwks.json` so resource servers can verify signatures without calling auth-service on every request.

#### Two operating modes

| Mode | Condition | Key ID | Tokens after restart |
|------|-----------|--------|---------------------|
| 🟢 **Persistent** | `auth.jwt.private-key-pem` **and** `auth.jwt.public-key-pem` are set | `persistent-key` | ✅ Still valid |
| 🟡 **Ephemeral** | PEM env vars empty (default dev) | Random UUID | ❌ Invalidated |

#### Configuration properties

| Property | Default | Purpose |
|----------|---------|---------|
| `auth.jwt.private-key-pem` | *(empty)* | PKCS#8 PEM for signing |
| `auth.jwt.public-key-pem` | *(empty)* | X.509 PEM for JWKS |

#### Scenarios

| Scenario | Behavior |
|----------|----------|
| Issue access token | Private key signs JWT |
| Resource server validates token | Fetches public key from JWKS endpoint |
| Auth-service validates its own JWT | `JwtDecoderConfig` reuses same `jwkSource` |
| Deploy without persistent PEM | All previously issued tokens become invalid |

#### When to use / change

| Use case | Action |
|----------|--------|
| **Local dev** | Leave PEM empty — auto-generated key is fine |
| **Production / K8s** | Mount PEM from Secret; set both env vars |
| **Key rotation** | Update PEM + coordinate JWKS cache TTL on consumers |

#### Where it's used

- → `jwtEncoder` (signing)
- → `JwtDecoderConfig.jwtDecoder()` (local validation)
- → SAS auto-exposes `/.well-known/jwks.json`

---

### 3. `authorizationServerSettings`

```java
@Bean
public AuthorizationServerSettings authorizationServerSettings(...)
```

#### What it does

Sets the **issuer identifier** embedded in every JWT as the `iss` claim and used in OIDC discovery metadata.

#### Configuration properties

| Property | Default | Env variable |
|----------|---------|--------------|
| `auth.issuer-uri` | `http://auth-service:8090` | `AUTH_SERVICE_ISSUER_URI` |

#### Issuer per environment

| Environment | Recommended issuer |
|-------------|-------------------|
| Docker Compose / K8s (internal) | `http://auth-service:8090` |
| Local dev (host machine) | `http://localhost:8090` |
| Behind API Gateway | Must match what resource servers expect |

> 🚨 **Critical:** `auth.issuer-uri` must **exactly match** `spring.security.oauth2.resourceserver.jwt.issuer-uri` on the API Gateway and every business service. A mismatch causes **all** JWT validation to fail.

#### Scenarios

| Scenario | What happens |
|----------|--------------|
| Token issued | `iss` claim set to configured issuer |
| Resource server validates JWT | Compares `iss` against its `issuer-uri` config |
| OIDC discovery | `/.well-known/openid-configuration` advertises this issuer |

#### When to use / change

Update whenever you change hostname, deploy to a new environment, or place auth-service behind a reverse proxy. Update **all** services simultaneously.

#### Where it's used

- Embedded in every JWT `iss` claim
- OIDC discovery endpoint (`/.well-known/openid-configuration`)

---

### 4. `authorizationService`

```java
@Bean
public OAuth2AuthorizationService authorizationService()
```

#### What it does

Persists **active OAuth2 authorizations** — the binding between a client, principal, scopes, and issued access/refresh tokens.

#### What gets stored

| Field | Example |
|-------|---------|
| Client | `ecommerce-client` |
| Principal | Authenticated user or service |
| Access token | JWT value + metadata |
| Refresh token | Opaque value + expiry |
| Scopes | `openid read write` |
| Grant type | `password`, `client_credentials`, etc. |

> ⚠️ **Dev note:** Uses `InMemoryOAuth2AuthorizationService` — all authorizations are **lost on restart**. Refresh tokens issued before restart become unusable.

#### Scenarios

| Scenario | `authorizationService` role |
|----------|------------------------------|
| Password grant login | Creates new `OAuth2Authorization` with tokens |
| Refresh token grant | Looks up existing authorization, issues new tokens |
| Client credentials | Stores service-account authorization (no end-user) |
| Future token revocation | Lookup by token value to invalidate |

#### When to use / change

| Environment | Recommendation |
|-------------|----------------|
| **Dev** | In-memory is fine |
| **Production** | `JdbcOAuth2AuthorizationService` or Redis-backed implementation |
| **Logout / blacklist** | Required for refresh token rotation & revocation |

#### Where it's used

- `SecurityConfig.authorizationServerSecurityFilterChain()` — injected into SAS
- `ResourceOwnerPasswordAuthenticationProvider` — calls `authorizationService.save()` after issuing tokens

---

### 5. `authorizationConsentService`

```java
@Bean
public OAuth2AuthorizationConsentService authorizationConsentService()
```

#### What it does

Stores **end-user consent** for requested scopes during interactive OAuth flows (the *"Allow App X to access your profile?"* screen).

#### Scenarios

| Flow | Uses this bean? |
|------|:---------------:|
| `grant_type=password` | ❌ No — user already trusts client by providing credentials |
| `grant_type=client_credentials` | ❌ No — no end-user |
| `grant_type=refresh_token` | ❌ No |
| Authorization code + PKCE (browser login) | ✅ Yes |
| OIDC consent page | ✅ Yes |

> 💡 **Current status:** Bean is **required by SAS** but largely **idle** in this project because password grant is used instead of browser-based auth-code flow.

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Now** | Keep as-is (SAS requires the bean) |
| **Add browser OAuth login** | Wire consent page; upgrade to `JdbcOAuth2AuthorizationConsentService` |
| **Production consent** | Persist to database |

#### Where it's used

Spring Authorization Server auto-wires it for authorization-code and OIDC consent flows.

---

### 6. `jwtEncoder`

```java
@Bean
public JwtEncoder jwtEncoder(JWKSource<SecurityContext> jwkSource)
```

#### What it does

Low-level component that **cryptographically signs JWTs** using the RSA private key from `jwkSource` (Nimbus JOSE library under the hood).

#### Scenarios

| Scenario | Role of `jwtEncoder` |
|----------|---------------------|
| Access token is a JWT | `JwtGenerator` delegates signing here |
| Custom claims added | `tokenCustomizer` (in `SecurityConfig`) enriches payload first, then `jwtEncoder` signs |
| Opaque access tokens | Not used — project uses JWT access tokens |

#### When to use / change

You rarely interact with this bean directly. Replace only for custom signing algorithms or HSM integration.

#### Dependency chain

```
jwkSource → jwtEncoder → JwtGenerator (inside tokenGenerator)
```

---

### 7. `tokenGenerator`

```java
@Bean
public OAuth2TokenGenerator<?> tokenGenerator(
        JwtEncoder jwtEncoder,
        OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer)
```

#### What it does

**Orchestrates token creation** by delegating to three sub-generators via `DelegatingOAuth2TokenGenerator`:

| Sub-generator | Produces | Format |
|---------------|----------|--------|
| `JwtGenerator` | Access token (JWT mode) | Signed JWT with custom claims |
| `OAuth2AccessTokenGenerator` | Access token (opaque fallback) | Random opaque string |
| `OAuth2RefreshTokenGenerator` | Refresh token | Opaque random string |

`DelegatingOAuth2TokenGenerator` selects the correct generator based on token type, client settings, and format.

#### Custom claims (via `SecurityConfig.tokenCustomizer`)

| Claim | Source | Used for |
|-------|--------|----------|
| `sub` | `externalUserId` or username | Subject identity |
| `roles` | User authorities | `@PreAuthorize("hasRole('ADMIN')")` |
| `username` | Login name | Logging / headers |
| `userId` | `AuthUser.externalUserId` | Cross-service user reference |
| `jti` | Random UUID | Future Redis blacklist / logout |

#### Scenarios by grant type

| Grant type | Tokens produced |
|------------|-----------------|
| `password` | JWT access token + refresh token |
| `client_credentials` | JWT access token only (no user login) |
| `refresh_token` | New access token (+ optionally new refresh token) |

#### When to use / change

Injected wherever tokens must be minted. You don't call it from controllers — SAS and `ResourceOwnerPasswordAuthenticationProvider` handle that.

#### Where it's used

- `SecurityConfig.authorizationServerSecurityFilterChain()` — standard SAS token endpoint
- `ResourceOwnerPasswordAuthenticationProvider` — custom password grant handler

---

## End-to-End Flow

### Password grant (`POST /oauth2/token`)

```mermaid
sequenceDiagram
    participant C as Client (Postman / Gateway)
    participant SAS as Authorization Server
    participant RC as registeredClientRepository
    participant AM as AuthenticationManager
    participant TG as tokenGenerator
    participant AS as authorizationService

    C->>SAS: POST /oauth2/token<br/>grant_type=password
    SAS->>RC: Validate client_id + secret
    RC-->>SAS: ✅ ecommerce-client
    SAS->>AM: Validate username + password
    AM-->>SAS: ✅ Authenticated principal
    SAS->>TG: Generate access + refresh tokens
    Note over TG: jwtEncoder signs JWT<br/>tokenCustomizer adds claims
    TG-->>SAS: Tokens
    SAS->>AS: Save OAuth2Authorization
    SAS-->>C: access_token + refresh_token
```

| Step | Bean / component | Action |
|:----:|------------------|--------|
| 1 | `registeredClientRepository` | Validate `ecommerce-client` + secret |
| 2 | `AuthenticationManager` | Validate username/password (outside this class) |
| 3 | `tokenGenerator` | Build JWT via `jwtEncoder` + `jwkSource`, enrich via `tokenCustomizer` |
| 4 | `authorizationServerSettings` | `iss` claim set on JWT |
| 5 | `authorizationService` | Persist authorization record |
| 6 | `jwkSource` | Public key available at JWKS for downstream validation |

### Client credentials grant

Same flow, but **no end-user principal** — `tokenCustomizer` runs with a service identity; user-specific claims (`roles`, `userId`) depend on your customizer logic.

---

## Production vs Development

| Bean | Current (dev) | Production recommendation |
|------|:-------------:|---------------------------|
| `registeredClientRepository` | 🟡 In-memory | 🟢 `JdbcRegisteredClientRepository` |
| `jwkSource` | 🟡 Ephemeral RSA | 🟢 PEM from K8s Secret |
| `authorizationServerSettings` | 🟢 Configurable via env | 🟢 Match per-environment issuer |
| `authorizationService` | 🟡 In-memory | 🟢 JDBC or Redis |
| `authorizationConsentService` | 🟡 In-memory | 🟢 JDBC (when auth-code flow added) |
| `jwtEncoder` | 🟢 Keep as-is | 🟢 Keep as-is |
| `tokenGenerator` | 🟢 Keep as-is | 🟢 Customize via `tokenCustomizer` only |

---

## Related configuration (outside this class)

| Bean / config | Location | Relationship |
|---------------|----------|--------------|
| `OAuth2TokenCustomizer<JwtEncodingContext>` | `SecurityConfig.java` | Injected into `tokenGenerator` — adds `roles`, `username`, `userId`, `jti` |
| `JwtDecoder` | `JwtDecoderConfig.java` | Shares `jwkSource` for local JWT validation |
| `SecurityFilterChain` (Order 1) | `SecurityConfig.java` | Consumes `authorizationService`, `tokenGenerator` |
| `ResourceOwnerPasswordAuthenticationProvider` | `oauth2/` package | Custom password grant using `authorizationService` + `tokenGenerator` |

---

## Quick reference — environment variables

| Variable | Maps to | Used by |
|----------|---------|---------|
| `AUTH_SERVICE_ISSUER_URI` | `auth.issuer-uri` | `authorizationServerSettings` |
| `auth.jwt.private-key-pem` | PEM string | `jwkSource` |
| `auth.jwt.public-key-pem` | PEM string | `jwkSource` |
| `auth.oauth.client-id` | Client ID | `registeredClientRepository` |
| `auth.oauth.client-secret` | Client secret | `registeredClientRepository` |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — HTTP security filter chains, password grant, JWT claim customizer
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation
- [`AUTH_SERVICE_FLOW_DIAGRAMS.md`](../AUTH_SERVICE_FLOW_DIAGRAMS.md) — visual flow diagrams
- [`SecurityConfig.java`](../src/main/java/com/key/authservice/config/SecurityConfig.java) — source code
- [`JwtDecoderConfig.java`](../src/main/java/com/key/authservice/config/JwtDecoderConfig.java) — local JWT decoder

---

*Last updated: July 2026*
