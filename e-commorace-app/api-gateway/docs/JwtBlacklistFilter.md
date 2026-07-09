# JwtBlacklistFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`JwtBlacklistFilter.java`](../src/main/java/com/key/gateway/filter/JwtBlacklistFilter.java)  
> **Type:** Global gateway filter (`@Component`)  
> **Order:** `-100` — after correlation ID / header stripping, **before** JWT validation  
> **Redis key:** `blacklist:jti:{jti}`

---

## Overview

`JwtBlacklistFilter` implements **JWT logout / token revocation** at the API Gateway edge. It extracts the `jti` (JWT ID) claim from the Bearer token, checks Redis for a blacklist entry, and returns `401 Unauthorized` if the token was revoked — even if the token has not yet expired and would otherwise pass signature validation.

| Aspect | Detail |
|--------|--------|
| 🎯 **Trigger** | Request with `Authorization: Bearer <JWT>` |
| 🔑 **Lookup key** | `blacklist:jti:{jti}` in Redis |
| 🚫 **On blacklist hit** | `401 Unauthorized` — request stops at gateway |
| ⏭️ **Skip conditions** | No Bearer header, unparseable token, missing `jti` |
| 🗄️ **Redis** | `ReactiveStringRedisTemplate` (WebFlux) |

> 💡 **Why it exists:** JWTs are stateless — once issued, they remain valid until `exp` unless you maintain a revocation list. Logout writes `jti` to Redis; this filter enforces that revocation on every authenticated request.

---

## Logout Flow — End to End

```mermaid
sequenceDiagram
    participant C as Client
    participant GW as API Gateway
    participant BL as JwtBlacklistFilter
    participant AUTH as auth-service
    participant REDIS as Redis

    Note over C,REDIS: Logout
    C->>GW: POST /api/auth/logout<br/>Authorization: Bearer eyJ...
    GW->>AUTH: Proxy to auth-service
    AUTH->>AUTH: Decode JWT → jti + exp
    AUTH->>REDIS: SET blacklist:jti:{jti} EX ttlSeconds
    AUTH-->>C: 204 No Content

    Note over C,REDIS: Subsequent request with same token
    C->>GW: GET /api/orders<br/>Authorization: Bearer eyJ... (same token)
    GW->>BL: extractJti() → jti
    BL->>REDIS: EXISTS blacklist:jti:{jti}
    REDIS-->>BL: true
    BL-->>C: 401 Unauthorized
```

| Step | Component | Action |
|:----:|-----------|--------|
| 1 | Client | `POST /api/auth/logout` with Bearer token |
| 2 | auth-service `AuthController` | Decodes JWT, reads `jti` + `exp` |
| 3 | `TokenBlacklistService` | `SET blacklist:jti:{jti}` with TTL = remaining token lifetime |
| 4 | `JwtBlacklistFilter` | On next request, Redis hit → `401` |

---

## How `filter()` Works

```mermaid
flowchart TB
    REQ["Incoming request"]

    REQ --> AUTH{"Authorization<br/>starts with Bearer?"}
    AUTH -->|No| PASS["✅ Continue chain<br/><i>public / no token</i>"]
    AUTH -->|Yes| JTI["extractJti(token)<br/><i>Base64-decode payload</i>"]

    JTI --> JTI2{"jti found?"}
    JTI2 -->|No| PASS2["✅ Continue chain<br/><i>security filter handles validation</i>"]
    JTI2 -->|Yes| REDIS["Redis EXISTS<br/>blacklist:jti:{jti}"]

    REDIS -->|false| ALLOW["✅ Continue chain"]
    REDIS -->|true| DENY["❌ 401 Unauthorized<br/>Token revoked"]

    style DENY fill:#ffebee,stroke:#F44336
    style ALLOW fill:#e8f5e9,stroke:#4CAF50
    style PASS fill:#f5f5f5,stroke:#9E9E9E
```

### Source logic

```java
private static final String BLACKLIST_PREFIX = "blacklist:jti:";

// 1. Skip if no Bearer token
if (authHeader == null || !authHeader.startsWith("Bearer ")) {
    return chain.filter(exchange);
}

// 2. Parse jti from JWT payload (no signature verification here)
String jti = extractJti(authHeader.substring(7));
if (jti == null) {
    return chain.filter(exchange);
}

// 3. Redis lookup
return redisTemplate.hasKey(BLACKLIST_PREFIX + jti)
    .flatMap(blacklisted -> {
        if (Boolean.TRUE.equals(blacklisted)) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange);
    });
```

### `jti` extraction (manual JWT parse)

```java
// Split JWT: header.payload.signature
String payload = new String(Base64.getUrlDecoder().decode(parts[1]));
JsonNode jti = objectMapper.readTree(payload).get("jti");
```

| Step | Detail |
|------|--------|
| Parse | Base64url-decode **payload** only — no signature check in this filter |
| Claim | Read `jti` field from JSON |
| Failure | Returns `null` → filter passes through (downstream security rejects invalid tokens) |

> ⚠️ **Design note:** Blacklist check happens **before** full JWT validation. A revoked but structurally valid token is rejected early without hitting downstream services.

---

## Where `jti` Comes From

Set at token issuance by auth-service `tokenCustomizer`:

```java
// auth-service SecurityConfig.tokenCustomizer
context.getClaims()
    // ...
    .id(java.util.UUID.randomUUID().toString());  // → jti claim
```

| Claim | Set by | Example |
|-------|--------|---------|
| `jti` | `tokenCustomizer` on access token | `a1b2c3d4-e5f6-7890-abcd-ef1234567890` |
| `exp` | `TokenSettings` (1 hour) | Used to compute Redis TTL on logout |

---

## Redis Blacklist Schema

| Key | Value | TTL |
|-----|-------|-----|
| `blacklist:jti:{jti}` | `"revoked"` | Remaining seconds until JWT `exp` |

Written by auth-service:

```java
// TokenBlacklistService.blacklistToken()
redisTemplate.opsForValue().set(
    "blacklist:jti:" + jti,
    "revoked",
    Duration.ofSeconds(ttlSeconds));
```

| Property | Why |
|----------|-----|
| **Shared prefix** | `blacklist:jti:` — same across gateway + all microservices |
| **TTL = time-to-expiry** | Key auto-expires when token would naturally expire anyway |
| **Value `"revoked"`** | Presence of key is what matters — value is unused |

---

## Position in the Filter Pipeline

```mermaid
flowchart LR
    REQ["Request"] --> CID["CorrelationIdFilter<br/>HIGHEST_PRECEDENCE"]
    CID --> STRIP["StripSpoofedHeadersFilter<br/>-200"]
    STRIP --> BL["JwtBlacklistFilter<br/>-100<br/><i>this class</i>"]
    BL --> SEC["SecurityWebFilterChain<br/>JWT signature validation"]
    SEC --> PROP["AuthHeaderPropagationFilter<br/>-90"]
    PROP --> SVC["Downstream service"]

    style BL fill:#ffebee,stroke:#F44336,stroke-width:3px
```

| Order | Filter | Role |
|:-----:|--------|------|
| FIRST | `CorrelationIdFilter` | Correlation ID |
| `-200` | [`StripSpoofedHeadersFilter`](./StripSpoofedHeadersFilter.md) | Strip forged identity headers |
| **`-100`** | **`JwtBlacklistFilter`** | **Reject revoked tokens** |
| security | `SecurityConfig` | Validate signature + expiry |
| `-90` | `AuthHeaderPropagationFilter` | Forward user headers |

---

## Two-Layer Blacklist Enforcement

The same Redis key is checked at **gateway** and **each microservice**:

```mermaid
flowchart TB
    subgraph EDGE["Edge — api-gateway"]
        BL1["JwtBlacklistFilter<br/><i>ReactiveStringRedisTemplate</i>"]
    end

    subgraph SVC["Each microservice"]
        BL2["JwtBlacklistServletFilter<br/><i>StringRedisTemplate</i>"]
    end

    REDIS["Redis<br/>blacklist:jti:*"]

    BL1 --> REDIS
    BL2 --> REDIS

    style BL1 fill:#e8f4fd,stroke:#2196F3
    style BL2 fill:#e8f5e9,stroke:#4CAF50
```

| Layer | Class | Stack | Purpose |
|-------|-------|-------|---------|
| **Gateway** | `JwtBlacklistFilter` | WebFlux / reactive | Fail fast — don't proxy revoked tokens |
| **Service** | `JwtBlacklistServletFilter` | Servlet / MVC | Defense if client bypasses gateway |

Services with `JwtBlacklistServletFilter`: user-service, cart-service, order-service, payment-service, invoice-service, inventory-service, delivery-service.

---

## Scenarios

| Scenario | Filter behavior |
|----------|-----------------|
| ✅ Valid token, not blacklisted | Pass through → JWT validation → downstream |
| ❌ Logged-out token (`jti` in Redis) | `401` at gateway — never reaches order-service |
| ⏭️ Public path, no `Authorization` header | Skip — pass through |
| ⏭️ `POST /oauth2/token` (login) | No Bearer on request — skip |
| ⏭️ Malformed JWT (not 3 parts) | `jti` null — pass through; security filter returns `401` |
| ⏭️ Valid JWT but no `jti` claim | Skip blacklist — token still validated by security |
| ❌ Direct call to order-service with revoked token | Gateway may be bypassed — `JwtBlacklistServletFilter` catches it |
| ♻️ After Redis TTL expires | Key deleted — token naturally expired anyway |

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Write to blacklist (logout) | auth-service `AuthController` + `TokenBlacklistService` |
| Validate JWT signature | [`SecurityConfig`](../src/main/java/com/key/gateway/config/SecurityConfig.java) |
| Validate JWT expiry | `SecurityConfig` OAuth2 resource server |
| Blacklist refresh tokens | Only access token `jti` from logout request is blacklisted |
| Revoke all user sessions | Single-token logout only — no "logout everywhere" yet |
| Parse `jti` from Redis JWT decoder | Manual Base64 payload parse (lightweight, no JWKS call) |

---

## Logout API Reference

| Method | Path | Auth | Response |
|--------|------|------|----------|
| `POST` | `/api/auth/logout` | Bearer JWT required | `204 No Content` |

Gateway route: `auth-api` → `http://auth-service:8090` (`/api/auth/**`)

```bash
curl -X POST http://localhost:8080/api/auth/logout \
  -H "Authorization: Bearer <access-token>"
# Expected: 204

# Same token immediately after:
curl -H "Authorization: Bearer <access-token>" http://localhost:8080/api/orders
# Expected: 401
```

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Revocation before expiry | 🟢 | Core logout feature |
| TTL matches token lifetime | 🟢 | No unbounded Redis growth |
| Shared Redis across services | 🟢 Required | Gateway + auth-service + microservices same Redis |
| No signature check in filter | 🟡 By design | Invalid tokens still fail at security filter |
| Stolen token after logout | 🟢 Blocked | Until TTL expires |
| Stolen token before logout | 🔴 Still valid | Must call logout or wait for `exp` |
| Redis unavailable | 🟡 | `hasKey` may fail — monitor Redis HA |

---

## Redis Dependency

```gradle
// api-gateway/build.gradle
implementation 'org.springframework.boot:spring-boot-starter-data-redis-reactive'
```

```yaml
# application.yml
spring:
  redis:
    host: ${SPRING_DATA_REDIS_HOST:localhost}
    port: ${SPRING_DATA_REDIS_PORT:6379}
```

| Component | Redis client |
|-----------|--------------|
| api-gateway `JwtBlacklistFilter` | `ReactiveStringRedisTemplate` |
| auth-service `TokenBlacklistService` | `StringRedisTemplate` |
| microservices `JwtBlacklistServletFilter` | `StringRedisTemplate` |

All connect to the **same Redis instance** and share the `blacklist:jti:` key namespace.

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| Token works after logout | Redis not shared / logout failed | Check auth-service logs for `Token blacklisted`; verify Redis host |
| `401` on valid token | Stale blacklist entry | Wait for TTL or check Redis `KEYS blacklist:jti:*` |
| Logout returns `204` but token still works at gateway | Gateway Redis misconfigured | Align `SPRING_DATA_REDIS_HOST` across services |
| Blacklist never triggers | Token has no `jti` | Verify `tokenCustomizer` sets `.id(...)` |
| Works via gateway, fails direct to service | Expected — both should block | Ensure service has `JwtBlacklistServletFilter` |

### Inspect Redis blacklist

```bash
redis-cli KEYS "blacklist:jti:*"
redis-cli TTL "blacklist:jti:your-jti-uuid-here"
redis-cli GET "blacklist:jti:your-jti-uuid-here"
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`AuthController.java`](../../auth-service/src/main/java/com/key/authservice/controller/AuthController.java) | `POST /api/auth/logout` — writes blacklist |
| [`TokenBlacklistService.java`](../../auth-service/src/main/java/com/key/authservice/service/TokenBlacklistService.java) | Redis write + shared `BLACKLIST_PREFIX` |
| [`SecurityConfig.java`](../src/main/java/com/key/gateway/config/SecurityConfig.java) | JWT validation runs **after** this filter |
| [`SecurityConfig.md`](./SecurityConfig.md) | Gateway security overview |
| `*/security/JwtBlacklistServletFilter.java` | Per-service servlet blacklist check |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — JWT validation and `POST /api/auth/logout` path rule
- [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) — runs after blacklist check
- [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) — runs before blacklist check
- [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) — where `jti` is set in tokens

---

*Last updated: July 2026*
