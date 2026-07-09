# AuthHeaderPropagationFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`AuthHeaderPropagationFilter.java`](../src/main/java/com/key/gateway/filter/AuthHeaderPropagationFilter.java)  
> **Type:** Global gateway filter (`@Component`) — not a `SecurityConfig` bean  
> **Order:** `-90` — runs **after** JWT validation, **before** route proxying

---

## Overview

`AuthHeaderPropagationFilter` extracts identity claims from a **validated JWT** and forwards them as simple HTTP headers to downstream microservices. It gives services a convenient way to read user ID and roles without decoding the token themselves — while the `Authorization: Bearer` header is still forwarded for full JWT validation.

| Aspect | Detail |
|--------|--------|
| 🎯 **Trigger** | Authenticated request with `JwtAuthenticationToken` in security context |
| 📤 **Headers added** | `X-User-Id`, `X-User-Roles` |
| 📥 **JWT sources** | `sub` claim → user ID; `roles` claim → roles list |
| ⏭️ **Public paths** | Pass through unchanged — no headers added |
| 🔒 **Trust model** | Convenience only — services must still validate JWT |

> 💡 **Why it exists:** Downstream services are OAuth2 resource servers and validate the Bearer token anyway. These headers are an **optional shortcut** for logging, ownership checks, or services that prefer reading plain headers over parsing JWTs.

---

## Headers Propagated

| Header | JWT claim | Example value | Set when |
|--------|-----------|---------------|----------|
| `X-User-Id` | `sub` (subject) | `f47ac10b-58cc-4372-a567-0e02b2c3d479` | Always for authenticated JWT |
| `X-User-Roles` | `roles` | `ROLE_CUSTOMER` or `ROLE_ADMIN,ROLE_SUPPORT` | Comma-joined; empty string if claim missing |

### What `sub` actually contains

Set by auth-service `tokenCustomizer` during token issuance:

| User state | `sub` value | `X-User-Id` forwarded |
|------------|-------------|----------------------|
| User linked to user-service profile | `externalUserId` (UUID string) | UUID |
| Edge case — no `externalUserId` | `username` (e.g. `admin`) | Username |

> The class Javadoc mentions "numeric ID" — in practice `sub` is the **external user UUID** from user-service when registration sync succeeded.

### Example JWT → headers

```json
{
  "sub": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "roles": ["ROLE_CUSTOMER"],
  "username": "john",
  "userId": 42,
  "jti": "a1b2c3d4-..."
}
```

Becomes downstream request headers:

```http
Authorization: Bearer eyJhbGciOiJSUzI1NiIs...
X-User-Id: f47ac10b-58cc-4372-a567-0e02b2c3d479
X-User-Roles: ROLE_CUSTOMER
```

> Note: `username`, `userId`, and `jti` are **not** propagated as headers — only `sub` and `roles`.

---

## How It Works

```mermaid
flowchart TB
    REQ["Authenticated request<br/>(JWT already validated)"]

    REQ --> CTX["ReactiveSecurityContextHolder<br/>getContext()"]
    CTX --> CHECK{"Authentication is<br/>JwtAuthenticationToken?"}

    CHECK -->|No| PASS["⏭️ Pass through<br/><i>no headers added</i>"]
    CHECK -->|Yes| EXTRACT["Extract sub + roles from JWT"]
    EXTRACT --> CLEAN["Remove any existing<br/>X-User-Id / X-User-Roles"]
    CLEAN --> ADD["Add gateway-trusted headers"]
    ADD --> FWD["Forward to downstream service"]

    style EXTRACT fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style ADD fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
    style PASS fill:#f5f5f5,stroke:#9E9E9E
```

### Source logic

```java
return ReactiveSecurityContextHolder.getContext()
    .flatMap(ctx -> {
        var auth = ctx.getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            String userId = jwt.getSubject();
            List<String> roles = jwt.getClaimAsStringList("roles");
            String rolesHeader = roles != null ? String.join(",", roles) : "";

            // mutate request: remove old headers, add trusted ones
            r.header("X-User-Id", userId);
            r.header("X-User-Roles", rolesHeader);
            return chain.filter(mutated);
        }
        return chain.filter(exchange);
    })
    .switchIfEmpty(chain.filter(exchange));  // public paths — no security context
```

---

## Position in the Filter Pipeline

```mermaid
sequenceDiagram
    participant C as Client
    participant STRIP as StripSpoofedHeadersFilter<br/>order: -200
    participant BL as JwtBlacklistFilter<br/>order: -100
    participant SEC as SecurityWebFilterChain<br/>JWT validation
    participant PROP as AuthHeaderPropagationFilter<br/>order: -90
    participant SVC as Downstream service

    C->>STRIP: Request (may include forged X-User-Id)
    STRIP->>STRIP: Strip X-User-Id, X-User-Roles
    STRIP->>BL: Clean request
    BL->>SEC: Check jti blacklist
    SEC->>SEC: Validate JWT → populate security context
    SEC->>PROP: JwtAuthenticationToken available
    PROP->>PROP: sub → X-User-Id, roles → X-User-Roles
    PROP->>SVC: Authorization + X-User-Id + X-User-Roles
```

| Order | Filter | Relationship to this filter |
|:-----:|--------|----------------------------|
| [`StripSpoofedHeadersFilter`](./StripSpoofedHeadersFilter.md) | `-200` | Removes **client-forged** headers **before** JWT validation |
| `-100` | [`JwtBlacklistFilter`](./JwtBlacklistFilter.md) | Rejects logged-out tokens before propagation |
| *(security)* | `securityWebFilterChain` | Validates JWT — **required** for this filter to have claims |
| **`-90`** | **`AuthHeaderPropagationFilter`** | **Adds trusted headers from validated JWT** |
| default | `RequestRateLimiter` | Rate limits after identity is established |

> Lower `order` value = runs earlier. This filter at `-90` runs **after** security populates the reactive context.

---

## Scenarios

| Scenario | Security context | Headers sent downstream |
|----------|------------------|----------------------|
| ✅ `GET /api/orders` with valid JWT | `JwtAuthenticationToken` present | `Authorization` + `X-User-Id` + `X-User-Roles` |
| ✅ `POST /api/carts` with valid JWT | `JwtAuthenticationToken` present | All three headers |
| ⏭️ `POST /api/users` (registration, no JWT) | Empty — `switchIfEmpty` | No `X-User-*` headers |
| ⏭️ `GET /api/inventory/products` (public) | Empty | No `X-User-*` headers |
| ⏭️ `POST /oauth2/token` (login) | Empty | No `X-User-*` headers |
| ❌ Forged `X-User-Id` from client | Stripped at `-200`, re-set at `-90` from JWT | Only gateway-trusted values |
| JWT with no `roles` claim | `JwtAuthenticationToken` present | `X-User-Id` set, `X-User-Roles: ""` |

---

## Defense Against Header Spoofing

Clients must **not** be able to impersonate another user by sending fake identity headers.

```mermaid
flowchart LR
    subgraph ATTACK["❌ Without protection"]
        C1["Client sends<br/>X-User-Id: admin-id"] --> SVC1["Service trusts header"]
    end

    subgraph PROTECTED["✅ With gateway filters"]
        C2["Client sends<br/>X-User-Id: fake"] --> STRIP["StripSpoofedHeadersFilter<br/>removes forged headers"]
        STRIP --> SEC["JWT validated"]
        SEC --> PROP["AuthHeaderPropagationFilter<br/>sets headers from JWT only"]
        PROP --> SVC2["Service receives trusted values"]
    end

    style PROTECTED fill:#e8f5e9,stroke:#4CAF50
    style ATTACK fill:#ffebee,stroke:#F44336
```

| Layer | Protection |
|-------|------------|
| `StripSpoofedHeadersFilter` (-200) | Strips any client-supplied `X-User-Id` / `X-User-Roles` on ingress |
| `AuthHeaderPropagationFilter` (-90) | Removes headers again, then sets from validated JWT only |
| Downstream JWT validation | Services verify `Authorization: Bearer` — headers alone are insufficient |

> 🚨 **Never** trust `X-User-Id` or `X-User-Roles` without JWT validation. Direct service access (bypassing gateway) could forge headers.

---

## Downstream Service Usage

Downstream services in this project are **OAuth2 resource servers** — they validate the Bearer JWT independently. The propagated headers are optional convenience:

| Approach | How | When to use |
|----------|-----|-------------|
| **JWT resource server** *(current)* | `spring.security.oauth2.resourceserver.jwt` | Primary auth — `@PreAuthorize`, `Jwt` principal |
| **Read `X-User-Id` header** | `@RequestHeader("X-User-Id")` | Quick ownership checks, logging |
| **Read `X-User-Roles` header** | Parse comma-separated string | Lightweight role peek (still validate JWT) |

```java
// Example — optional convenience (JWT validation still required)
@GetMapping("/api/orders/mine")
public List<Order> myOrders(@RequestHeader("X-User-Id") String userId) {
    return orderService.findByUserId(userId);
}
```

> Currently no downstream service **requires** these headers — all use JWT resource server config. Headers are ready for services that want them.

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Validate JWT signature / expiry | [`SecurityConfig`](../src/main/java/com/key/gateway/config/SecurityConfig.java) |
| Reject blacklisted tokens | [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) |
| Strip client-forged headers on ingress | [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) |
| Propagate `username`, `userId`, `jti` claims | Not implemented — only `sub` and `roles` |
| Role-based access control | Downstream `@PreAuthorize` |
| Add headers on public paths | By design — `switchIfEmpty` passes through |
| Replace `Authorization` header | Bearer token forwarded as-is by gateway |

---

## Reactive Security Context — Why It Matters

This filter uses `ReactiveSecurityContextHolder` (WebFlux), not `SecurityContextHolder` (servlet):

| API | Stack | Used in |
|-----|-------|---------|
| `ReactiveSecurityContextHolder` | WebFlux / Gateway | **This filter** |
| `SecurityContextHolder` | Servlet / MVC | auth-service, business services |

The security context is populated by `securityWebFilterChain` **before** this global filter reads it. If JWT validation failed, this filter never sees a `JwtAuthenticationToken`.

---

## Filter Order Tuning

```java
@Override
public int getOrder() {
    return -90;  // After security filter, before routing
}
```

| If order is wrong | Problem |
|-------------------|---------|
| Runs **before** security (-200 to ~-100) | Security context empty — headers never added |
| Runs **too late** (positive order) | Headers added after routing decisions that might need them |

Current value `-90` is intentionally just after `JwtBlacklistFilter` (-100) and the security filter chain.

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Headers from validated JWT only | 🟢 | Not from client input |
| Double header removal | 🟢 | Strip on ingress + remove before re-add |
| Services trust headers alone | 🔴 Never | Must validate Bearer JWT |
| Bypass gateway attack | 🟡 | Network policies should block direct service access |
| `roles` claim missing | 🟢 | Empty string — no NPE |
| Public path leakage | 🟢 | No identity headers on unauthenticated requests |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| Downstream missing `X-User-Id` | Public path or no JWT | Expected for `/api/users`, catalog — check if path requires auth |
| `X-User-Id` is username not UUID | User has no `externalUserId` in auth-service | Ensure user-service sync on registration |
| `X-User-Roles` empty | JWT has no `roles` claim | Check auth-service `tokenCustomizer` |
| Client sends `X-User-Id` but downstream sees different value | Working as designed | StripSpoofed + this filter replace with JWT values |
| Headers present but `401` downstream | Service JWT validation failed | Check `issuer-uri` alignment — headers don't replace JWT |

### Verify headers (authenticated request)

```bash
# 1. Get token
TOKEN=$(curl -s -X POST http://localhost:8080/oauth2/token \
  -H "Authorization: Basic $(echo -n 'ecommerce-client:secret' | base64)" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password&username=admin&password=admin123" \
  | jq -r '.access_token')

# 2. Call protected endpoint — check downstream logs for X-User-Id / X-User-Roles
curl -v -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/orders 2>&1 | grep -i x-user
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`SecurityConfig.java`](../src/main/java/com/key/gateway/config/SecurityConfig.java) | Validates JWT — populates context this filter reads |
| [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) | Strips forged headers before security |
| [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) | Blocks logged-out tokens before propagation |
| [`auth-service/SecurityConfig.java`](../../auth-service/src/main/java/com/key/authservice/config/SecurityConfig.java) | `tokenCustomizer` — sets `sub` and `roles` claims |
| [`SecurityConfig.md`](./SecurityConfig.md) | Gateway security overview |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — JWT validation and filter pipeline
- [`GatewayConfig.md`](./GatewayConfig.md) — rate limiting
- [`CorsConfig.md`](./CorsConfig.md) — CORS for browser clients
- [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) — removes forged `X-User-Id` / `X-User-Roles` on ingress
- [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) — where JWT claims originate

---

*Last updated: July 2026*
