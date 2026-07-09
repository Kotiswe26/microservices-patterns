# ResourceOwnerPasswordAuthenticationConverter

> **Package:** `com.key.authservice.oauth2`  
> **Source:** [`ResourceOwnerPasswordAuthenticationConverter.java`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationConverter.java)  
> **Type:** Plain class — instantiated in `SecurityConfig`, not a Spring `@Bean`  
> **Spec:** [RFC 6749 § 4.3 — Resource Owner Password Credentials](https://datatracker.ietf.org/doc/html/rfc6749#section-4.3) *(deprecated in OAuth 2.1)*

---

## Overview

`ResourceOwnerPasswordAuthenticationConverter` is the **first step** of the custom password grant pipeline. It reads an incoming `POST /oauth2/token` request and, when `grant_type=password`, converts it into a [`ResourceOwnerPasswordAuthenticationToken`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java) for the provider to authenticate.

| Aspect | Detail |
|--------|--------|
| 🎯 **Endpoint** | `POST /oauth2/token` |
| 🔀 **Grant type** | `password` only |
| 📥 **Input** | Form parameters: `username`, `password`, optional `scope` |
| 📤 **Output** | [`ResourceOwnerPasswordAuthenticationToken`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationToken.java) — or `null` to defer to other converters |
| ⚡ **Role** | Parse & validate — does **not** authenticate or issue tokens |

> 💡 **Why it exists:** Spring Authorization Server does **not** include the password grant (removed/deprecated in OAuth 2.1). This converter re-adds it alongside SAS built-in converters for `authorization_code`, `client_credentials`, and `refresh_token`.

---

## Position in the Password Grant Pipeline

The `oauth2/` package uses a classic **Converter → Token → Provider** trio:

```mermaid
flowchart LR
    REQ["POST /oauth2/token<br/>grant_type=password"]

    REQ --> CONV["📥 Converter<br/><i>parse HTTP request</i>"]
    CONV --> TOK["📦 Token<br/><i>hold credentials</i>"]
    TOK --> PROV["🔐 Provider<br/><i>authenticate + issue tokens</i>"]

    CONV -.->|"this class"| CONV
    TOK -.-> ResourceOwnerPasswordAuthenticationToken
    PROV -.-> ResourceOwnerPasswordAuthenticationProvider

    style CONV fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style TOK fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style PROV fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
```

| Class | Responsibility |
|-------|----------------|
| **Converter** *(this class)* | Parse form body → build authentication token |
| **Token** | Carry `username`, `password`, scopes, client principal |
| **Provider** | Validate client + user, generate JWT, save authorization |

---

## Registration — Where It's Wired

The converter is **not** a Spring bean. It is registered manually on the SAS token endpoint in `SecurityConfig`:

```java
// SecurityConfig.java — authorizationServerSecurityFilterChain
.tokenEndpoint(tokenEndpoint -> tokenEndpoint
    .accessTokenRequestConverters(converters ->
        converters.add(new ResourceOwnerPasswordAuthenticationConverter()))
    .authenticationProviders(providers ->
        providers.add(new ResourceOwnerPasswordAuthenticationProvider(
            authenticationManager, authorizationService, tokenGenerator))));
```

```mermaid
sequenceDiagram
    participant C as Client
    participant SAS as SAS Token Endpoint
    participant CA as Client Auth Filter
    participant CV as Converter (this class)
    participant PR as Provider

    C->>SAS: POST /oauth2/token
    SAS->>CA: Authenticate client (Basic auth)
    CA-->>SAS: OAuth2ClientAuthenticationToken in SecurityContext
    SAS->>CV: convert(request)
    CV-->>SAS: ResourceOwnerPasswordAuthenticationToken
    SAS->>PR: authenticate(token)
    PR-->>C: access_token + refresh_token
```

---

## How `convert()` Works

### Decision flow

```mermaid
flowchart TB
    START["convert(HttpServletRequest)"]

    START --> GT{"grant_type<br/>== password?"}
    GT -->|No| NULL["return null<br/><i>other converters handle it</i>"]
    GT -->|Yes| CP["Read clientPrincipal<br/>from SecurityContextHolder"]

    CP --> UN{"username present<br/>exactly once?"}
    UN -->|No| ERR1["throw invalid_request"]
    UN -->|Yes| PW{"password present<br/>exactly once?"}
    PW -->|No| ERR2["throw invalid_request"]
    PW -->|Yes| SC["Parse optional scope<br/>(space-delimited)"]

    SC --> AP["Collect additionalParameters<br/>(unknown form fields)"]
    AP --> BUILD["Build ResourceOwnerPasswordAuthenticationToken"]
    BUILD --> RETURN["return token"]

    style NULL fill:#f5f5f5,stroke:#9E9E9E
    style RETURN fill:#e8f5e9,stroke:#4CAF50
    style ERR1 fill:#ffebee,stroke:#F44336
    style ERR2 fill:#ffebee,stroke:#F44336
```

### Step-by-step

| Step | Code action | Purpose |
|:----:|-------------|---------|
| 1 | Check `grant_type` parameter | Skip non-password requests (`return null`) |
| 2 | Read `SecurityContextHolder.getContext().getAuthentication()` | Attach already-authenticated OAuth2 client |
| 3 | Normalize parameters via `getParameters()` | Build `MultiValueMap` for duplicate detection |
| 4 | Validate `username` | Must be non-empty, exactly **one** value |
| 5 | Validate `password` | Must be non-empty, exactly **one** value |
| 6 | Parse `scope` (optional) | Split on spaces → `Set<String>` |
| 7 | Collect `additionalParameters` | Any extra form fields not in standard OAuth2 params |
| 8 | Construct token | `new ResourceOwnerPasswordAuthenticationToken(...)` |

### Source logic (simplified)

```java
public Authentication convert(HttpServletRequest request) {
    String grantType = request.getParameter(OAuth2ParameterNames.GRANT_TYPE);
    if (!AuthorizationGrantType.PASSWORD.getValue().equals(grantType)) {
        return null;  // chain of responsibility — let other converters try
    }

    Authentication clientPrincipal = SecurityContextHolder.getContext().getAuthentication();
    // validate username (exactly once), password (exactly once)
    // parse scope, collect additional parameters

    return new ResourceOwnerPasswordAuthenticationToken(
        clientPrincipal, username, password, requestedScopes, additionalParameters);
}
```

---

## Request Parameters

### Required (for password grant)

| Parameter | OAuth2 name | Validation | On failure |
|-----------|-------------|------------|------------|
| `grant_type` | `grant_type` | Must equal `password` | `null` returned — not this converter's job |
| `username` | `username` | Non-empty, exactly 1 value | `invalid_request` |
| `password` | `password` | Non-empty, exactly 1 value | `invalid_request` |

### Optional

| Parameter | OAuth2 name | Behavior |
|-----------|-------------|----------|
| `scope` | `scope` | Space-delimited list, e.g. `openid read write`. Empty → provider uses all client scopes |
| Any other field | — | Stored in `additionalParameters` map |

### Client authentication (handled before converter)

| Method | Example |
|--------|---------|
| HTTP Basic | `Authorization: Basic <base64(client_id:client_secret)>` |
| Form POST | `client_id` + `client_secret` in body |

The converter **does not** validate the client — SAS client authentication runs first and places `OAuth2ClientAuthenticationToken` in the security context.

---

## Example Request

### curl

```bash
curl -X POST http://localhost:8090/oauth2/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -H "Authorization: Basic $(echo -n 'ecommerce-client:secret' | base64)" \
  -d "grant_type=password&username=admin&password=admin123&scope=openid%20read%20write"
```

### Parsed into token

| Field | Value |
|-------|-------|
| `clientPrincipal` | `OAuth2ClientAuthenticationToken` for `ecommerce-client` |
| `username` | `admin` |
| `password` | `admin123` |
| `scopes` | `{openid, read, write}` |
| `additionalParameters` | `{}` (empty — no extra fields) |

---

## Scenarios

| Scenario | Converter behavior | Next step |
|----------|-------------------|-----------|
| ✅ Valid password grant request | Returns `ResourceOwnerPasswordAuthenticationToken` | Provider authenticates user |
| ⏭️ `grant_type=client_credentials` | Returns `null` | Built-in SAS converter handles it |
| ⏭️ `grant_type=refresh_token` | Returns `null` | Built-in SAS converter handles it |
| ❌ `grant_type=password`, missing `username` | Throws `invalid_request` | Request fails immediately |
| ❌ `grant_type=password`, duplicate `username` params | Throws `invalid_request` | Prevents parameter injection |
| ❌ `grant_type=password`, empty `password` | Throws `invalid_request` | Request fails immediately |
| ✅ No `scope` parameter | Returns token with empty scopes | Provider defaults to all client scopes |

### Error codes from this class only

| OAuth2 error | When |
|--------------|------|
| `invalid_request` | Missing, empty, or duplicate `username` / `password` |

> Other errors (`invalid_client`, `invalid_grant`, `invalid_scope`, `unauthorized_client`) are thrown by [`ResourceOwnerPasswordAuthenticationProvider`](./ResourceOwnerPasswordAuthenticationProvider.md).

---

## Chain of Responsibility Pattern

SAS token endpoint runs **multiple** `AuthenticationConverter` instances in order. Each converter either handles the request or returns `null`.

```mermaid
flowchart LR
    REQ["Token request"]

    REQ --> C1["Password converter<br/><i>this class</i>"]
    C1 -->|"grant_type != password"| C2["SAS: client_credentials"]
    C1 -->|"grant_type == password"| DONE["ResourceOwnerPasswordAuthenticationToken"]
    C2 --> C3["SAS: refresh_token"]
    C3 --> C4["SAS: authorization_code"]
    C4 --> FAIL["No converter matched → error"]

    style C1 fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style DONE fill:#e8f5e9,stroke:#4CAF50
```

Returning `null` is **intentional** — it is not an error. It signals *"not my grant type, try the next converter."*

---

## `getParameters()` Helper

Private utility that normalizes the servlet `parameterMap` into a Spring `MultiValueMap<String, String>`.

| Why it's needed | Detail |
|-----------------|--------|
| Duplicate detection | `parameters.get(USERNAME).size() != 1` catches repeated form fields |
| Consistent access | `getFirst()` for single-value params, `get()` for count checks |
| Servlet quirk handling | `Map<String, String[]>` → flat multi-value structure |

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Validate OAuth2 client credentials | SAS client authentication filter (before converter) |
| Check username/password against DB | `ResourceOwnerPasswordAuthenticationProvider` → `AuthenticationManager` |
| Issue access / refresh tokens | `ResourceOwnerPasswordAuthenticationProvider` → `tokenGenerator` |
| Add custom JWT claims (`roles`, `userId`) | `SecurityConfig.tokenCustomizer` |
| Persist authorization | `ResourceOwnerPasswordAuthenticationProvider` → `authorizationService` |
| Validate requested scopes against client | Provider's `resolveAuthorizedScopes()` |

Keeping parsing separate from authentication follows SAS's built-in pattern and makes each class testable in isolation.

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Password in request body | 🟡 | Sent as form field — always use HTTPS in production |
| Password grant deprecation | 🟡 | OAuth 2.1 removed it; acceptable for trusted first-party apps |
| Duplicate param validation | 🟢 | Prevents ambiguous parameter injection |
| Password logging | 🟢 | Never logged — only passed to provider in memory |
| Client auth before user auth | 🟢 | Client must authenticate before converter runs |

### Migration path (future)

| Current | OAuth 2.1 recommended |
|---------|----------------------|
| `grant_type=password` | Authorization Code + PKCE for browser/mobile apps |
| This converter | Remove when password grant is retired |

---

## Testing Checklist

| Test case | Expected result |
|-----------|-----------------|
| `grant_type=password` + valid params | `ResourceOwnerPasswordAuthenticationToken` returned |
| `grant_type=client_credentials` | `null` |
| Missing `username` | `OAuth2AuthenticationException` / `invalid_request` |
| Two `username` form fields | `invalid_request` |
| `scope=openid read` | Token with scopes `{openid, read}` |
| Extra param `device_id=abc` | `additionalParameters` contains `device_id → abc` |

---

## Related classes (oauth2 package)

| Class | Role | Doc |
|-------|------|-----|
| `ResourceOwnerPasswordAuthenticationToken` | Holds parsed credentials between converter and provider | [`ResourceOwnerPasswordAuthenticationToken.md`](./ResourceOwnerPasswordAuthenticationToken.md) |
| `ResourceOwnerPasswordAuthenticationProvider` | Authenticates user, issues tokens | [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) |
| `SecurityConfig` | Registers converter on token endpoint | [`SecurityConfig.md`](./SecurityConfig.md) |
| `AuthorizationServerConfig` | Client registration, token generator | [`AuthorizationServerConfig.md`](./AuthorizationServerConfig.md) |

---

## See also

- [`ResourceOwnerPasswordAuthenticationToken.md`](./ResourceOwnerPasswordAuthenticationToken.md) — in-flight data carrier between converter and provider
- [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) — authenticates user and issues tokens (next step)
- [`SecurityConfig.md`](./SecurityConfig.md) — where this converter is registered on the token endpoint
- [`AuthorizationServerConfig.md`](./AuthorizationServerConfig.md) — OAuth2 client & token infrastructure
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation
- [`AUTH_SERVICE_FLOW_DIAGRAMS.md`](../AUTH_SERVICE_FLOW_DIAGRAMS.md) — login sequence diagrams

---

*Last updated: July 2026*
