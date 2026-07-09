# SecurityConfig

> **Package:** `com.key.gateway.config`  
> **Source:** [`SecurityConfig.java`](../src/main/java/com/key/gateway/config/SecurityConfig.java)  
> **Framework:** [Spring Security WebFlux](https://docs.spring.io/spring-security/reference/reactive/index.html) + OAuth2 Resource Server  
> **Bean:** `securityWebFilterChain` — `SecurityWebFilterChain`  
> **Stack:** Reactive (Spring Cloud Gateway — not servlet-based)

---

## Overview

`SecurityConfig` is the **JWT security layer** for the API Gateway. It defines which paths are public, which require a valid Bearer token, and how JWT signatures are verified before requests are proxied to downstream microservices.

| Aspect | Detail |
|--------|--------|
| 🛡️ **Bean** | `securityWebFilterChain` — single reactive security chain |
| 🔑 **Auth model** | OAuth2 Resource Server — validates JWT Bearer tokens |
| 🏷️ **Issuer** | `spring.security.oauth2.resourceserver.jwt.issuer-uri` in `application.yml` |
| 🚫 **Role checks** | **Not done here** — delegated to downstream `@PreAuthorize` |
| 🍪 **CSRF** | Disabled — stateless JWT APIs, no cookie sessions |

> 💡 **Gateway security philosophy:** Validate that the token is **real and not expired** (401 if not). Downstream services decide **what the user may do** (403 via roles).

---

## The Bean — `securityWebFilterChain`

```java
@Bean
public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
    return http
            .csrf(csrf -> csrf.disable())
            .authorizeExchange(exchanges -> exchanges
                    .pathMatchers("/oauth2/**", "/login").permitAll()
                    .pathMatchers("POST", "/api/auth/logout").authenticated()
                    .pathMatchers("POST", "/api/users").permitAll()
                    .pathMatchers("GET", "/api/inventory/products", "/api/inventory/products/**").permitAll()
                    .pathMatchers("/actuator/health").permitAll()
                    .pathMatchers("/fallback/**").permitAll()
                    .anyExchange().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}))
            .build();
}
```

---

## Public vs Authenticated Paths

```mermaid
flowchart TB
    REQ["Incoming request"]

    REQ --> MATCH{"Path + method?"}

    MATCH -->|Public| PUB["🟢 permitAll<br/>No JWT required"]
    MATCH -->|Protected| AUTH["🔴 authenticated<br/>Valid JWT required"]

    PUB --> P1["/oauth2/**"]
    PUB --> P2["/login"]
    PUB --> P3["POST /api/users"]
    PUB --> P4["GET /api/inventory/products/**"]
    PUB --> P5["/actuator/health"]
    PUB --> P6["/fallback/**"]

    AUTH --> A1["POST /api/auth/logout"]
    AUTH --> A2["Everything else<br/>carts, orders, payments, etc."]

    style PUB fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
    style AUTH fill:#ffebee,stroke:#F44336,stroke-width:2px
```

### Complete access matrix

| Path | Method | Auth | Downstream | Why |
|------|--------|:----:|------------|-----|
| `/oauth2/**` | Any | 🟢 Public | auth-service | Login / token issuance |
| `/login` | Any | 🟢 Public | auth-service | OIDC login page (future) |
| `/api/users` | `POST` | 🟢 Public | user-service | User registration — must work without token |
| `/api/inventory/products` | `GET` | 🟢 Public | inventory-service | Product catalog browsing |
| `/api/inventory/products/**` | `GET` | 🟢 Public | inventory-service | Single product detail |
| `/actuator/health` | Any | 🟢 Public | gateway | K8s liveness/readiness probes |
| `/fallback/**` | Any | 🟢 Public | gateway | Circuit breaker fallback responses |
| `/api/auth/logout` | `POST` | 🔴 JWT | auth-service | Logout requires known session/token |
| `/api/users/**` | Other | 🔴 JWT | user-service | Profile read/update |
| `/api/carts/**` | Any | 🔴 JWT | cart-service | Shopping cart |
| `/api/orders/**` | Any | 🔴 JWT | order-service | Orders |
| `/api/payments/**` | Any | 🔴 JWT | payment-service | Payments |
| `/api/invoices/**` | Any | 🔴 JWT | invoice-service | Invoices |
| `/api/delivery/**` | Any | 🔴 JWT | delivery-service | Delivery tracking |
| `/api/inventory/**` | Non-GET | 🔴 JWT | inventory-service | Stock admin operations |

---

## JWT Validation Flow

```mermaid
sequenceDiagram
    participant C as Client
    participant GW as API Gateway
    participant SEC as securityWebFilterChain
    participant JWKS as auth-service JWKS
    participant SVC as Downstream service

    C->>GW: GET /api/orders<br/>Authorization: Bearer eyJ...

    alt Public path
        GW->>SVC: Forward (no JWT check)
    else Protected path — no token
        GW->>SEC: authorizeExchange
        SEC-->>C: 401 Unauthorized
    else Protected path — valid JWT
        SEC->>JWKS: Verify signature (cached public key)
        Note over SEC: Check iss, exp, signature
        SEC-->>GW: ✅ Authenticated JwtAuthenticationToken
        GW->>SVC: Forward + Authorization header
    else Protected path — expired/invalid JWT
        SEC-->>C: 401 Unauthorized
    end
```

### JWT verification config (`application.yml`)

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://auth-service:8090
```

| Step | What happens |
|------|--------------|
| 1 | Gateway reads `iss` claim from JWT |
| 2 | Must match `issuer-uri` exactly |
| 3 | Fetches public key from `{issuer-uri}/.well-known/jwks.json` |
| 4 | Verifies RSA signature, `exp`, and standard claims |
| 5 | Creates `JwtAuthenticationToken` in reactive security context |

> **Env variable:** `AUTH_SERVICE_ISSUER_URI` in K8s ConfigMap — must match auth-service `auth.issuer-uri`.

---

## What the Gateway Does vs Downstream Services

```mermaid
flowchart LR
    subgraph GW["API Gateway (this class)"]
        V["✅ Validate JWT signature"]
        E["✅ Check expiry"]
        R["❌ No role checks"]
    end

    subgraph SVC["Downstream services"]
        V2["✅ Re-validate JWT (resource server)"]
        R2["✅ @PreAuthorize role checks"]
        O["✅ Ownership checks"]
    end

    GW --> SVC

    style GW fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style SVC fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
```

| Check | Gateway | Downstream service |
|-------|:-------:|:------------------:|
| JWT signature valid | ✅ | ✅ (resource server) |
| Token not expired | ✅ | ✅ |
| `ROLE_ADMIN` required | ❌ | ✅ `@PreAuthorize` |
| User owns this order | ❌ | ✅ business logic |
| Return `401 Unauthorized` | ✅ invalid/missing token | ✅ |
| Return `403 Forbidden` | ❌ | ✅ wrong role |

---

## Companion Filters (work with SecurityConfig)

Security rules live in `SecurityConfig`, but three **global gateway filters** extend the auth story:

```mermaid
flowchart TB
    REQ["Request"]

    REQ --> S1["StripSpoofedHeadersFilter<br/>order: -200"]
    S1 --> S2["JwtBlacklistFilter<br/>order: -100"]
    S2 --> S3["SecurityWebFilterChain<br/><i>SecurityConfig</i>"]
    S3 --> S4["AuthHeaderPropagationFilter<br/>order: -90"]
    S4 --> ROUTE["Route to microservice"]

    style S3 fill:#fff3e0,stroke:#FF9800,stroke-width:3px
```

| Filter | Order | Role |
|--------|:-----:|------|
| [`StripSpoofedHeadersFilter`](./StripSpoofedHeadersFilter.md) | `-200` | Strips client-forged `X-User-Id` / `X-User-Roles` **before** security |
| [`JwtBlacklistFilter`](../src/main/java/com/key/gateway/filter/JwtBlacklistFilter.java) | `-100` | Rejects tokens whose `jti` is in Redis blacklist (logout) — see [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) |
| **`securityWebFilterChain`** | *(Spring Security)* | JWT validation + path authorization |
| [`AuthHeaderPropagationFilter`](../src/main/java/com/key/gateway/filter/AuthHeaderPropagationFilter.java) | `-90` | Adds `X-User-Id` + `X-User-Roles` from JWT **after** validation — see [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) |

### Header propagation (after JWT validated)

| Header | JWT source | Example |
|--------|------------|---------|
| `X-User-Id` | `sub` claim | `f47ac10b-58cc-4372-a567-0e02b2c3d479` |
| `X-User-Roles` | `roles` claim | `ROLE_CUSTOMER` or `ROLE_ADMIN,ROLE_SUPPORT` |

> ⚠️ Downstream services still validate the JWT themselves. Headers are a convenience — `StripSpoofedHeadersFilter` prevents clients from forging them.

---

## Scenarios

| Scenario | Gateway behavior |
|----------|------------------|
| ✅ `POST /api/users` (registration, no token) | Allowed — public path |
| ✅ `GET /api/inventory/products` (browse catalog) | Allowed — public path |
| ✅ `POST /oauth2/token` (login) | Allowed — proxied to auth-service |
| ✅ `GET /api/orders` with valid Bearer JWT | Allowed — forwarded to order-service |
| ❌ `GET /api/orders` without token | `401 Unauthorized` |
| ❌ `GET /api/orders` with expired JWT | `401 Unauthorized` |
| ❌ `GET /api/orders` with wrong signature | `401 Unauthorized` |
| ❌ `GET /api/orders` with blacklisted `jti` | `401 Unauthorized` (JwtBlacklistFilter) |
| ✅ `POST /api/auth/logout` with valid JWT | Allowed — needs authenticated user |
| ❌ `POST /api/auth/logout` without token | `401 Unauthorized` |
| ⏭️ Valid JWT but `ROLE_CUSTOMER` calls admin endpoint | Gateway allows → downstream returns `403` |

---

## CSRF Disabled — Why?

```java
.csrf(csrf -> csrf.disable())  // APIs use JWT, not cookies
```

| Factor | Detail |
|--------|--------|
| Auth mechanism | `Authorization: Bearer <JWT>` header |
| Session model | Stateless — no session cookies |
| CSRF risk | CSRF targets cookie-based auth — not applicable here |
| API clients | Angular, mobile, Postman — all use Bearer tokens |

---

## Comparison — Gateway vs Auth-Service SecurityConfig

Both classes are named `SecurityConfig` but serve different roles:

| Aspect | API Gateway `SecurityConfig` | Auth-Service `SecurityConfig` |
|--------|------------------------------|-------------------------------|
| Stack | WebFlux (reactive) | Servlet (MVC) |
| Filter chains | **1** chain | **2** chains (OAuth2 + default) |
| Primary job | Validate JWT on incoming API calls | Issue tokens + protect auth endpoints |
| OAuth2 server | ❌ | ✅ Authorization Server |
| Password grant | ❌ | ✅ Custom provider |
| Role checks | ❌ | N/A (issues roles in JWT) |
| Form login | ❌ | ✅ `/login` |
| Doc | This file | [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) |

---

## Request Pipeline (full picture)

```mermaid
flowchart TB
    REQ["Client request"]

    REQ --> CORS["CorsWebFilter"]
    CORS --> STRIP["StripSpoofedHeadersFilter"]
    STRIP --> BL["JwtBlacklistFilter"]
    BL --> SEC["🛡️ securityWebFilterChain<br/><i>this class</i>"]
    SEC --> PROP["AuthHeaderPropagationFilter"]
    PROP --> RL["RequestRateLimiter"]
    RL --> ROUTE["Gateway route → microservice"]

    style SEC fill:#fff3e0,stroke:#FF9800,stroke-width:3px
```

---

## Configuration Checklist

| Setting | Location | Must match |
|---------|----------|------------|
| `issuer-uri` | `api-gateway/application.yml` | `auth.issuer-uri` on auth-service |
| `AUTH_SERVICE_ISSUER_URI` | K8s ConfigMap | All services' `issuer-uri` |
| JWKS endpoint | Auto-derived | `http://auth-service:8090/.well-known/jwks.json` |
| Public paths | `SecurityConfig.java` | Product access matrix / business rules |

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Issue JWT tokens | auth-service `/oauth2/token` |
| CORS | [`CorsConfig.java`](./CorsConfig.java) |
| Rate limiting | [`GatewayConfig.java`](./GatewayConfig.java) + `RequestRateLimiter` |
| Role-based access control | Downstream `@PreAuthorize` |
| JWT blacklist check | [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) |
| Strip forged identity headers | [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) |
| Forward identity headers | [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) |
| Circuit breaker / retry | `application.yml` per-route filters |
| Route definitions | `application.yml` `spring.cloud.gateway.routes` |

---

## Adding a New Public Path

To expose a new endpoint without JWT:

```java
.pathMatchers("GET", "/api/your/new/public/path").permitAll()
```

| Before adding | Ask |
|---------------|-----|
| Should this be public? | Registration and catalog browsing are exceptions — most paths need auth |
| Method-specific? | Use `pathMatchers("GET", ...)` to only expose read operations |
| Downstream security | Service must also permit or validate appropriately |

---

## Security Considerations

| Topic | Current | Production recommendation |
|-------|---------|---------------------------|
| JWT validation at edge | 🟢 | Keep — fail fast before hitting services |
| No role checks at gateway | 🟢 By design | Services enforce fine-grained access |
| CSRF disabled | 🟢 Correct for JWT APIs | Keep disabled |
| Public product catalog | 🟢 | Keep GET-only public |
| Public registration | 🟢 Required | Keep `POST /api/users` public |
| Issuer URI alignment | 🟢 Configurable | Verify across all environments |
| Header propagation | 🟡 Convenience | Services must not trust headers alone |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `401` on all protected endpoints | Wrong `issuer-uri` or JWKS unreachable | Align `AUTH_SERVICE_ISSUER_URI`; check auth-service health |
| `401` after login | Token `iss` mismatch | Gateway and auth-service issuer must match exactly |
| `401` immediately after logout | Token blacklisted (expected) | Re-login to get new token |
| `401` on `POST /api/users` | Path matcher too broad | Ensure only `POST` is public, not all `/api/users/**` |
| Registration works but login fails | Auth-service issue | Check `/oauth2/token` route — separate from this config |
| `403` from service | Not a gateway issue | Gateway passed JWT — check downstream roles |

### Test public path (no token)

```bash
curl -s -o /dev/null -w "%{http_code}\n" \
  http://localhost:8080/api/inventory/products
# Expected: 200
```

### Test protected path (no token)

```bash
curl -s -o /dev/null -w "%{http_code}\n" \
  http://localhost:8080/api/orders
# Expected: 401
```

### Test protected path (with token)

```bash
curl -s -o /dev/null -w "%{http_code}\n" \
  -H "Authorization: Bearer <your-access-token>" \
  http://localhost:8080/api/orders
# Expected: 200 (or downstream status)
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`application.yml`](../src/main/resources/application.yml) | `issuer-uri`, gateway routes |
| [`CorsConfig.java`](./CorsConfig.java) | CORS — runs before security |
| [`GatewayConfig.java`](./GatewayConfig.java) | Rate limiting — runs after security |
| [`AuthHeaderPropagationFilter.java`](../src/main/java/com/key/gateway/filter/AuthHeaderPropagationFilter.java) | Forwards JWT claims as headers |
| [`JwtBlacklistFilter.java`](../src/main/java/com/key/gateway/filter/JwtBlacklistFilter.java) | Logout token rejection |
| [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) | Anti-spoofing |
| [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) | Token **issuance** security (different service) |
| [`auth-service/docs/AuthorizationServerConfig.md`](../../auth-service/docs/AuthorizationServerConfig.md) | OAuth2 server beans |

---

## See also

- [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) — removes forged identity headers on ingress
- [`SecurityHeadersFilter.md`](./SecurityHeadersFilter.md) — browser security response headers (CSP, X-Frame-Options)
- [`LoggingFilter.md`](./LoggingFilter.md) — gateway request/response access logging
- [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) — Redis-backed token revocation on logout
- [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) — `X-Correlation-Id` for distributed log correlation
- [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) — JWT claims forwarded as `X-User-Id` / `X-User-Roles`
- [`CorsConfig.md`](./CorsConfig.md) — browser cross-origin access
- [`GatewayConfig.md`](./GatewayConfig.md) — IP-based rate limiting
- [`SECURITY_IMPLEMENTATION_PLAN.md`](../../SECURITY_IMPLEMENTATION_PLAN.md) — full security rollout plan
- [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) — auth-service (token issuance side)

---

*Last updated: July 2026*
