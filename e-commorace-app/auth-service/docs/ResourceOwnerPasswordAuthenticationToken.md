# ResourceOwnerPasswordAuthenticationToken

> **Package:** `com.key.authservice.oauth2`  
> **Source:** [`ResourceOwnerPasswordAuthenticationToken.java`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java)  
> **Type:** Immutable data carrier — not a Spring bean  
> **Parent:** `OAuth2AuthorizationGrantAuthenticationToken` (Spring Authorization Server)  
> **Spec:** [RFC 6749 § 4.3 — Resource Owner Password Credentials](https://datatracker.ietf.org/doc/html/rfc6749#section-4.3) *(deprecated in OAuth 2.1)*

---

## Overview

`ResourceOwnerPasswordAuthenticationToken` is the **in-flight data object** of the custom password grant. It carries everything parsed from the token request — client identity, user credentials, and requested scopes — from the converter to the provider inside a single `Authentication` object.

| Aspect | Detail |
|--------|--------|
| 📦 **Role** | DTO / carrier between converter and provider |
| 🏗️ **Created by** | [`ResourceOwnerPasswordAuthenticationConverter`](./ResourceOwnerPasswordAuthenticationConverter.md) |
| 🔐 **Consumed by** | [`ResourceOwnerPasswordAuthenticationProvider`](./ResourceOwnerPasswordAuthenticationProvider.md) |
| ⏱️ **Lifetime** | Exists only for the duration of one `POST /oauth2/token` request |
| 🔒 **Sensitive data** | Holds plain-text `password` in memory — never persisted or logged |

> 💡 **Analogy:** Think of it as a sealed envelope passed from the converter (who reads the HTTP form) to the provider (who opens it, validates credentials, and issues tokens). The envelope itself does no authentication.

---

## Position in the Password Grant Pipeline

```mermaid
flowchart LR
    REQ["POST /oauth2/token"]

    REQ --> CONV["📥 Converter"]
    CONV -->|"new Token(...)"| TOK["📦 Token<br/><i>this class</i>"]
    TOK --> PROV["🔐 Provider"]
    PROV --> OUT["✅ OAuth2AccessTokenAuthenticationToken"]

    style CONV fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style TOK fill:#fff3e0,stroke:#FF9800,stroke-width:3px
    style PROV fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
    style OUT fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
```

| Stage | Class | Interaction with this token |
|-------|-------|----------------------------|
| **Parse** | Converter | `new ResourceOwnerPasswordAuthenticationToken(...)` |
| **Carry** | Token *(this class)* | Holds data in memory during SAS processing |
| **Process** | Provider | Reads `getUsername()`, `getPassword()`, `getScopes()` |
| **Respond** | SAS | Returns `OAuth2AccessTokenAuthenticationToken` — this token is discarded |

---

## Class Hierarchy

```mermaid
flowchart TB
    AUTH["Authentication<br/><i>Spring Security interface</i>"]
    OAGT["OAuth2AuthorizationGrantAuthenticationToken<br/><i>SAS base class</i>"]
    ROP["ResourceOwnerPasswordAuthenticationToken<br/><i>this class</i>"]

    AUTH --> OAGT
    OAGT --> ROP

    style ROP fill:#fff3e0,stroke:#FF9800,stroke-width:2px
```

| Layer | Provides |
|-------|----------|
| `Authentication` | Standard Spring Security authentication contract |
| `OAuth2AuthorizationGrantAuthenticationToken` | `grantType`, `principal` (client), `additionalParameters` |
| **This class** | `username`, `password`, `scopes` — password-grant-specific fields |

---

## Fields & Constructor

### Constructor signature

```java
public ResourceOwnerPasswordAuthenticationToken(
    Authentication clientPrincipal,       // authenticated OAuth2 client
    String username,                        // end-user login name
    String password,                        // end-user plain password
    Set<String> scopes,                     // requested scopes (may be empty)
    @Nullable Map<String, Object> additionalParameters  // extra form fields
)
```

### Field reference

| Field | Type | Source | Used by provider for |
|-------|------|--------|---------------------|
| `clientPrincipal` | `Authentication` | `SecurityContextHolder` (SAS client auth) | Extract `OAuth2ClientAuthenticationToken` → validate client |
| `username` | `String` | `username` form param | `AuthenticationManager.authenticate(...)` |
| `password` | `String` | `password` form param | `AuthenticationManager.authenticate(...)` |
| `scopes` | `Set<String>` | `scope` form param (optional) | `resolveAuthorizedScopes()` |
| `additionalParameters` | `Map<String, Object>` | Any non-standard form fields | Available via parent class; unused currently |
| `grantType` *(inherited)* | `AuthorizationGrantType.PASSWORD` | Hardcoded in `super(...)` | Token context building |

### Immutability

```java
this.scopes = scopes != null ? Set.copyOf(scopes) : Collections.emptySet();
```

| Design choice | Rationale |
|---------------|-----------|
| `Set.copyOf(scopes)` | Defensive copy — caller cannot mutate scopes after construction |
| `Collections.emptySet()` when null | Safe default — provider treats empty as "all client scopes" |
| `final` fields for `username`, `password`, `scopes` | Token state cannot change after creation |

---

## Public API (Getters)

| Method | Returns | Description |
|--------|---------|-------------|
| `getUsername()` | `String` | End-user login name from token request |
| `getPassword()` | `String` | Plain password — **never logged or stored** |
| `getScopes()` | `Set<String>` | Requested OAuth2 scopes; empty if none sent |

### Inherited from parent (`OAuth2AuthorizationGrantAuthenticationToken`)

| Method | Returns | Description |
|--------|---------|-------------|
| `getGrantType()` | `AuthorizationGrantType.PASSWORD` | Always `password` |
| `getPrincipal()` | `Authentication` | Authenticated OAuth2 client |
| `getAdditionalParameters()` | `Map<String, Object>` | Extra form fields from request |

---

## How It's Built — Example

### HTTP request

```http
POST /oauth2/token HTTP/1.1
Authorization: Basic ZWNvbW1lcmNlLWNsaWVudDpzZWNyZXQ=
Content-Type: application/x-www-form-urlencoded

grant_type=password&username=admin&password=admin123&scope=openid%20read%20write
```

### Resulting token object

| Property | Value |
|----------|-------|
| `grantType` | `password` |
| `clientPrincipal` | `OAuth2ClientAuthenticationToken` for `ecommerce-client` (authenticated) |
| `username` | `"admin"` |
| `password` | `"admin123"` |
| `scopes` | `{"openid", "read", "write"}` |
| `additionalParameters` | `{}` |

```mermaid
flowchart LR
    subgraph TOKEN["ResourceOwnerPasswordAuthenticationToken"]
        direction TB
        CP["clientPrincipal<br/><i>ecommerce-client</i>"]
        UN["username: admin"]
        PW["password: admin123"]
        SC["scopes: openid, read, write"]
        AP["additionalParameters: {}"]
    end

    style TOKEN fill:#fff8e1,stroke:#FF9800,stroke-width:2px
```

---

## How the Provider Reads It

```mermaid
sequenceDiagram
    participant CV as Converter
    participant TK as Token (this class)
    participant PR as Provider
    participant AM as AuthenticationManager

    CV->>TK: new ResourceOwnerPasswordAuthenticationToken(...)
    PR->>TK: getPrincipal() → clientPrincipal
    PR->>PR: Validate client + password grant
    PR->>TK: getUsername() + getPassword()
    PR->>AM: UsernamePasswordAuthenticationToken(username, password)
    PR->>TK: getScopes()
    PR->>PR: resolveAuthorizedScopes(scopes)
```

| Provider code | Token method | Purpose |
|---------------|--------------|---------|
| `passwordAuthentication.getPrincipal()` | `getPrincipal()` | Get authenticated OAuth2 client |
| `passwordAuthentication.getUsername()` | `getUsername()` | Pass to `AuthenticationManager` |
| `passwordAuthentication.getPassword()` | `getPassword()` | Pass to `AuthenticationManager` |
| `passwordAuthentication.getScopes()` | `getScopes()` | Resolve authorized scopes |

---

## Scenarios

| Scenario | Token state | Provider behavior |
|----------|-------------|-------------------|
| Full request with scope | `scopes = {openid, read, write}` | Validates each scope against client |
| No scope param | `scopes = {}` (empty set) | Provider grants all client scopes |
| Extra form field `device_id=abc` | `additionalParameters = {device_id: "abc"}` | Stored but not used by provider today |
| Wrong password in token | `password = "wrong"` | Provider gets `invalid_grant` from `AuthenticationManager` |
| Client not authenticated | `clientPrincipal` not authenticated | Provider throws `invalid_client` |

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Parse HTTP parameters | [`ResourceOwnerPasswordAuthenticationConverter`](./ResourceOwnerPasswordAuthenticationConverter.md) |
| Validate parameter format | Converter (before token creation) |
| Authenticate client or user | [`ResourceOwnerPasswordAuthenticationProvider`](./ResourceOwnerPasswordAuthenticationProvider.md) |
| Issue access/refresh tokens | Provider → `OAuth2TokenGenerator` |
| Persist anything | Provider → `OAuth2AuthorizationService` |
| Serialize to JSON response | SAS framework |

This is intentionally a **passive data holder** — no business logic, no side effects.

---

## Security Considerations

| Topic | Status | Detail |
|-------|--------|--------|
| Plain-text password in memory | 🟡 Expected | Required for BCrypt `matches()` — lives only during request |
| Password in logs | 🟢 Safe | Class Javadoc explicitly warns: never logged or stored |
| Scope immutability | 🟢 | `Set.copyOf()` prevents post-construction tampering |
| Client principal trust | 🟢 | Only set after SAS client authentication succeeds |
| Token discarded after request | 🟢 | Garbage collected — no session or cache |

> 🚨 **Never** add `toString()` that includes `password`. The default Lombok `@ToString` is not used here — fields are private with explicit getters only.

---

## Design Pattern — Why a Separate Token Class?

Spring Authorization Server uses the **Authentication object as pipeline message** pattern:

| Grant type | Token class | Provider class |
|------------|-------------|----------------|
| `authorization_code` | `OAuth2AuthorizationCodeAuthenticationToken` | Built-in SAS provider |
| `client_credentials` | `OAuth2ClientCredentialsAuthenticationToken` | Built-in SAS provider |
| `refresh_token` | `OAuth2RefreshTokenAuthenticationToken` | Built-in SAS provider |
| **`password`** | **`ResourceOwnerPasswordAuthenticationToken`** | **`ResourceOwnerPasswordAuthenticationProvider`** |

Benefits of a dedicated token class:

| Benefit | Explanation |
|---------|-------------|
| **Type safety** | Provider's `supports()` matches exactly this class |
| **Clear contract** | Converter and provider agree on available fields |
| **SAS integration** | Extends `OAuth2AuthorizationGrantAuthenticationToken` — fits SAS pipeline |
| **Separation of concerns** | HTTP parsing (converter) decoupled from auth logic (provider) |

---

## Testing Notes

When unit-testing the converter or provider, construct tokens directly:

```java
Authentication clientPrincipal = /* mock OAuth2ClientAuthenticationToken */;

ResourceOwnerPasswordAuthenticationToken token =
    new ResourceOwnerPasswordAuthenticationToken(
        clientPrincipal,
        "admin",
        "admin123",
        Set.of("openid", "read"),
        Map.of()
    );
```

| Test target | Construct token with |
|-------------|---------------------|
| Provider scope logic | Various `scopes` sets |
| Provider auth failure | Wrong `username` / `password` |
| Provider client validation | Unauthenticated `clientPrincipal` |

---

## Related classes (oauth2 package)

| Class | Relationship | Doc |
|-------|--------------|-----|
| `ResourceOwnerPasswordAuthenticationConverter` | Creates this token | [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md) |
| `ResourceOwnerPasswordAuthenticationProvider` | Consumes this token | [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) |
| `OAuth2AuthorizationGrantAuthenticationToken` | Parent class (SAS) | [Spring SAS docs](https://docs.spring.io/spring-authorization-server/reference/) |

---

## Complete oauth2 Package Map

```mermaid
flowchart LR
    subgraph oauth2["com.key.authservice.oauth2"]
        CONV["Converter<br/><i>parse HTTP</i>"]
        TOK["Token<br/><i>carry data</i>"]
        PROV["Provider<br/><i>auth + tokens</i>"]
    end

    CONV -->|"creates"| TOK
    TOK -->|"consumed by"| PROV

    style CONV fill:#e8f4fd,stroke:#2196F3
    style TOK fill:#fff3e0,stroke:#FF9800,stroke-width:3px
    style PROV fill:#e8f5e9,stroke:#4CAF50
```

---

## See also

- [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md) — creates this token from HTTP request
- [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) — reads this token to authenticate and issue tokens
- [`SecurityConfig.md`](./SecurityConfig.md) — registers converter + provider on token endpoint
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation

---

*Last updated: July 2026*
