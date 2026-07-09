# InternalApiKeyFilter

> **Package:** `com.key.authservice.filter`  
> **Source:** [`InternalApiKeyFilter.java`](../src/main/java/com/key/authservice/filter/InternalApiKeyFilter.java)  
> **Type:** Servlet filter (`@Component`) — not a `SecurityConfig` bean  
> **Pattern:** Shared across the platform — same filter exists in order-service, payment-service, etc.

---

## Overview

`InternalApiKeyFilter` is a **service-to-service authentication gate** for cluster-internal APIs. It intercepts every request to `/internal/**` paths and requires a valid `X-Internal-Api-Key` header before the request reaches controllers or Spring Security.

| Aspect | Detail |
|--------|--------|
| 🎯 **Scope** | Only `/internal/**` paths |
| 🔑 **Header** | `X-Internal-Api-Key` |
| ⚙️ **Config** | `app.internal-api-key` / `INTERNAL_API_KEY` env |
| 🚫 **On failure** | `403 Forbidden` — `"Invalid internal API key"` |
| 📍 **Order** | `@Order(Ordered.HIGHEST_PRECEDENCE)` — runs before Spring Security |

> 💡 **Defense in depth:** `SecurityConfig` sets `/internal/**` to `permitAll`, but this filter adds a **shared secret** check so callers must prove they are trusted internal services — not just anyone who can reach the port.

---

## How It Works

```mermaid
flowchart TB
    REQ["Incoming HTTP request"]

    REQ --> CHECK{"URI starts with<br/>/internal/ ?"}

    CHECK -->|No| PASS1["✅ Continue filter chain<br/><i>no key check</i>"]
    CHECK -->|Yes| KEY{"X-Internal-Api-Key<br/>matches config?"}

    KEY -->|Yes| PASS2["✅ Continue filter chain<br/>→ SecurityConfig → Controller"]
    KEY -->|No / missing| DENY["❌ 403 Forbidden<br/>Invalid internal API key"]

    style PASS1 fill:#e8f5e9,stroke:#4CAF50
    style PASS2 fill:#e8f5e9,stroke:#4CAF50
    style DENY fill:#ffebee,stroke:#F44336
```

### Source logic

```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InternalApiKeyFilter extends OncePerRequestFilter {

    @Value("${app.internal-api-key:changeme-internal-key}")
    private String internalApiKey;

    @Override
    protected void doFilterInternal(...) {
        if (!request.getRequestURI().startsWith("/internal/")) {
            filterChain.doFilter(request, response);  // skip
            return;
        }

        String providedKey = request.getHeader("X-Internal-Api-Key");
        if (!internalApiKey.equals(providedKey)) {
            response.sendError(403, "Invalid internal API key");
            return;
        }

        filterChain.doFilter(request, response);  // allow
    }
}
```

---

## Request Pipeline Position

Unlike payment-service (which wires the filter inside `SecurityFilterChain`), auth-service registers it as a **standalone servlet filter** via `@Component`. Spring Boot auto-registers it with **highest precedence**, so it runs **before** both security filter chains.

```mermaid
sequenceDiagram
    participant C as Caller (user-service)
    participant F as InternalApiKeyFilter
    participant SC as SecurityConfig (Chain 2)
    participant IC as InternalUserController

    C->>F: POST /internal/users<br/>X-Internal-Api-Key: ***
    alt Invalid or missing key
        F-->>C: 403 Forbidden
    else Valid key
        F->>SC: Forward request
        Note over SC: permitAll on /internal/**
        SC->>IC: Route to controller
        IC-->>C: 201 Created
    end
```

| Layer | Component | `/internal/users` behavior |
|-------|-----------|---------------------------|
| 1️⃣ | `InternalApiKeyFilter` | Requires valid API key |
| 2️⃣ | `defaultSecurityFilterChain` | `permitAll` — no JWT/session |
| 3️⃣ | `InternalUserController` | Creates `AuthUser` in database |

---

## Configuration

### auth-service (`application.yml`)

```yaml
app:
  internal-api-key: ${INTERNAL_API_KEY:changeme-internal-key}
```

| Property | Env variable | Default | Purpose |
|----------|--------------|---------|---------|
| `app.internal-api-key` | `INTERNAL_API_KEY` | `changeme-internal-key` | Expected value of `X-Internal-Api-Key` |

### Docker Compose

All services share the same key via environment:

```yaml
INTERNAL_API_KEY: ${INTERNAL_API_KEY:-changeme-internal-key}
```

> 🚨 **Production:** Replace `changeme-internal-key` with a strong random secret stored in a K8s Secret or vault. Every caller and receiver must use the **same value**.

---

## Scenarios

| Scenario | Request | Outcome |
|----------|---------|---------|
| ✅ user-service registers user | `POST /internal/users` + valid key | `201 Created` — credentials saved |
| ✅ Correct key, wrong path | `GET /actuator/health` (no key) | `200 OK` — filter skipped |
| ❌ Missing header | `POST /internal/users` (no `X-Internal-Api-Key`) | `403 Forbidden` |
| ❌ Wrong key | `POST /internal/users` + `X-Internal-Api-Key: wrong` | `403 Forbidden` |
| ❌ External attacker reaches port | `POST /internal/users` without secret | `403 Forbidden` |
| ❌ Duplicate username | Valid key + existing username | `409 Conflict` (controller logic) |

### Path matching rules

| URI | Filter applied? |
|-----|:---------------:|
| `/internal/users` | ✅ |
| `/internal/users/extra` | ✅ |
| `/api/auth/logout` | ❌ |
| `/oauth2/token` | ❌ |
| `/actuator/health` | ❌ |

Matching uses `startsWith("/internal/")` — any sub-path under `/internal/` is protected.

---

## Caller Side — Who Sends the Key?

### user-service → auth-service

When a user registers, user-service syncs credentials to auth-service:

```mermaid
sequenceDiagram
    participant GW as API Gateway
    participant US as user-service
    participant FEIGN as FeignInternalApiConfig
    participant AS as auth-service

    GW->>US: POST /api/users
    US->>US: Save profile in user_service DB
    US->>FEIGN: authServiceClient.createAuthUser(...)
    Note over FEIGN: Adds X-Internal-Api-Key<br/>when URL contains /internal/
    FEIGN->>AS: POST /internal/users
    AS->>AS: InternalApiKeyFilter validates key
    AS-->>US: 201 Created
    US-->>GW: 201 Created
```

### Feign interceptor (user-service)

```java
// FeignInternalApiConfig.java
@Bean
public RequestInterceptor internalApiKeyInterceptor(
        @Value("${app.internal-api-key:changeme-internal-key}") String internalApiKey) {
    return template -> {
        if (template.url().contains("/internal/")) {
            template.header("X-Internal-Api-Key", internalApiKey);
        }
    };
}
```

| Caller | Target endpoint | Auto-attaches key? |
|--------|-----------------|:------------------:|
| `AuthServiceClient` | `POST /internal/users` | ✅ via `FeignInternalApiConfig` |
| Postman / curl (manual) | Any `/internal/**` | ❌ Must set header manually |
| API Gateway | N/A | ❌ `/internal/**` not routed publicly |

---

## Protected Endpoints (auth-service)

| Method | Path | Caller | Purpose |
|--------|------|--------|---------|
| `POST` | `/internal/users` | user-service (Feign) | Create login credentials after profile registration |

> These paths are **not** exposed through the API Gateway — intended for Docker/K8s internal network only.

---

## Comparison — auth-service vs other services

The same pattern is used platform-wide, but registration differs slightly:

| Service | Filter location | Registration style |
|---------|-----------------|-------------------|
| **auth-service** | `filter/InternalApiKeyFilter.java` | `@Component` + `@Order(HIGHEST_PRECEDENCE)` |
| payment-service | `security/InternalApiKeyFilter.java` | Explicitly added in `SecurityConfig.addFilterBefore(...)` |
| order-service | `security/InternalApiKeyFilter.java` | Explicitly added in `SecurityConfig` |

Both approaches validate the same header against the same config property. Auth-service's `@Component` approach is simpler; other services embed the filter inside the Spring Security chain.

---

## Security Model

```mermaid
flowchart LR
    subgraph LAYERS["Defense layers for /internal/**"]
        direction TB
        L1["🌐 Network isolation<br/><i>K8s / Docker internal DNS</i>"]
        L2["🔑 InternalApiKeyFilter<br/><i>shared secret header</i>"]
        L3["🛡️ SecurityConfig permitAll<br/><i>no JWT required</i>"]
    end

    L1 --> L2 --> L3

    style L1 fill:#e3f2fd,stroke:#2196F3
    style L2 fill:#fff3e0,stroke:#FF9800
    style L3 fill:#e8f5e9,stroke:#4CAF50
```

| Layer | Protects against | Does NOT protect against |
|-------|------------------|--------------------------|
| Network isolation | Internet-facing access | Compromised pod in cluster |
| API key filter | Unauthorized internal callers | Leaked key replay |
| `permitAll` | — | Allows request through once key passes |

### Production recommendations

| Topic | Current (dev) | Production |
|-------|:-------------:|------------|
| Default key `changeme-internal-key` | 🟡 | 🟢 Strong random secret in K8s Secret |
| Key rotation | Manual | Rotate `INTERNAL_API_KEY` on all services together |
| Constant-time compare | `String.equals()` | Consider `MessageDigest.isEqual()` for timing safety |
| Audit logging | None | Log failed key attempts (IP, path) |
| mTLS | Not implemented | Optional additional layer for high-security environments |

---

## Testing Manually

### Valid request (curl)

```bash
curl -X POST http://localhost:8090/internal/users \
  -H "Content-Type: application/json" \
  -H "X-Internal-Api-Key: changeme-internal-key" \
  -d '{"username":"testuser","rawPassword":"secret123","roles":"ROLE_CUSTOMER","userId":1}'
```

### Missing key → 403

```bash
curl -X POST http://localhost:8090/internal/users \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","rawPassword":"secret123","userId":1}'
```

---

## Key Design Decisions

| Decision | Rationale |
|----------|-----------|
| `OncePerRequestFilter` | Guarantees filter runs exactly once per request (no double-processing on forwards) |
| `startsWith("/internal/")` | Simple, fast path check — no regex overhead |
| Skip non-internal paths early | Zero cost for OAuth2, health, login traffic |
| `@Order(HIGHEST_PRECEDENCE)` | Reject bad internal calls before any security/session logic |
| `@Component` not `SecurityConfig` bean | Keeps internal API auth separate from OAuth2 filter chains |
| Exact string match on key | Simple shared-secret model suitable for cluster-internal trust |

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`SecurityConfig.java`](../src/main/java/com/key/authservice/config/SecurityConfig.java) | `permitAll` on `/internal/**` — filter runs before this chain |
| [`InternalUserController.java`](../src/main/java/com/key/authservice/controller/InternalUserController.java) | Protected endpoint — `POST /internal/users` |
| [`application.yml`](../src/main/resources/application.yml) | `app.internal-api-key` property |
| `user-service/FeignInternalApiConfig.java` | Attaches `X-Internal-Api-Key` on outbound Feign calls |
| `user-service/AuthServiceClient.java` | Feign client calling `/internal/users` |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — filter chains and `/internal/**` permit rules
- [`AuthorizationServerConfig.md`](./AuthorizationServerConfig.md) — OAuth2 token infrastructure
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation
- [`MICROSERVICES_PATTERNS.md`](../../MICROSERVICES_PATTERNS.md) — platform-wide internal API pattern

---

*Last updated: July 2026*
