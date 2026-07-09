# StripSpoofedHeadersFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`StripSpoofedHeadersFilter.java`](../src/main/java/com/key/gateway/filter/StripSpoofedHeadersFilter.java)  
> **Type:** Global gateway filter (`@Component`)  
> **Order:** `-200` — early in chain, **before** JWT validation and header propagation  
> **Headers stripped:** `X-User-Id`, `X-User-Roles`

---

## Overview

`StripSpoofedHeadersFilter` is the **anti-spoofing gate** for identity headers at the API Gateway. It removes any client-supplied `X-User-Id` and `X-User-Roles` headers from incoming requests so attackers cannot impersonate another user before [`AuthHeaderPropagationFilter`](./AuthHeaderPropagationFilter.md) re-adds those headers from a validated JWT.

| Aspect | Detail |
|--------|--------|
| 🎯 **Threat** | Client forges identity headers to bypass gateway trust |
| 🧹 **Action** | `headers.remove("X-User-Id")` and `headers.remove("X-User-Roles")` |
| 📍 **Scope** | Every request — all routes and methods |
| ⏭️ **Does not strip** | `Authorization`, `X-Correlation-Id`, or other headers |
| 🔗 **Pair with** | `AuthHeaderPropagationFilter` (-90) — strip first, trust second |

> 💡 **One-line summary:** *Never trust client identity headers — delete them on ingress; only the gateway may set them after JWT validation.*

---

## The Attack It Prevents

Without this filter, a malicious client could call the gateway (or a misconfigured downstream service) with forged headers:

```http
GET /api/orders/mine HTTP/1.1
Authorization: Bearer <valid-customer-token>
X-User-Id: 99999
X-User-Roles: ROLE_ADMIN
```

A naive service that trusts `X-User-Id` over JWT claims could return another user's data or grant admin behavior.

```mermaid
flowchart TB
    subgraph BAD["❌ Without StripSpoofedHeadersFilter"]
        C1["Attacker sends<br/>X-User-Id: admin-id"] --> SVC1["Misconfigured service<br/>trusts header"]
        SVC1 --> LEAK["Data leak / privilege escalation"]
    end

    subgraph GOOD["✅ With StripSpoofedHeadersFilter"]
        C2["Client sends forged headers"] --> STRIP["StripSpoofedHeadersFilter<br/>removes X-User-*"]
        STRIP --> SEC["JWT validated"]
        SEC --> PROP["AuthHeaderPropagationFilter<br/>sets headers from JWT only"]
        PROP --> SVC2["Service gets trusted identity"]
    end

    style BAD fill:#ffebee,stroke:#F44336
    style GOOD fill:#e8f5e9,stroke:#4CAF50
    style STRIP fill:#fff3e0,stroke:#FF9800,stroke-width:3px
```

---

## How It Works

```mermaid
flowchart LR
    REQ["Incoming request<br/>(may include forged X-User-*)"]
    REQ --> STRIP["StripSpoofedHeadersFilter<br/>order: -200"]
    STRIP --> CLEAN["Request without<br/>X-User-Id / X-User-Roles"]
    CLEAN --> REST["Rest of filter chain"]

    style STRIP fill:#fff3e0,stroke:#FF9800,stroke-width:3px
```

### Source logic

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    ServerWebExchange mutated = exchange.mutate()
        .request(r -> r.headers(h -> {
            h.remove("X-User-Id");
            h.remove("X-User-Roles");
        }))
        .build();
    return chain.filter(mutated);
}

@Override
public int getOrder() {
    return -200;
}
```

| Behavior | Detail |
|----------|--------|
| **Always runs** | No conditional — every request is sanitized |
| **Mutates request** | Creates new `ServerWebExchange` with cleaned headers |
| **Idempotent** | Safe if headers already absent — no-op remove |
| **No response changes** | Request-only filter |

---

## Position in the Filter Pipeline

```mermaid
sequenceDiagram
    participant C as Client
    participant CID as CorrelationIdFilter
    participant STRIP as StripSpoofedHeadersFilter
    participant BL as JwtBlacklistFilter
    participant SEC as SecurityWebFilterChain
    participant PROP as AuthHeaderPropagationFilter
    participant SVC as Downstream service

    C->>CID: Request + forged X-User-Id
    CID->>STRIP: X-Correlation-Id set
    STRIP->>STRIP: Remove X-User-Id, X-User-Roles
    STRIP->>BL: Clean request
    BL->>SEC: JWT check
    SEC->>PROP: Valid JwtAuthenticationToken
    PROP->>PROP: Set X-User-Id/Roles from JWT
    PROP->>SVC: Trusted headers only
```

| Order | Filter | Identity headers |
|:-----:|--------|------------------|
| FIRST | `CorrelationIdFilter` | Untouched — `X-Correlation-Id` allowed from client |
| **`-200`** | **`StripSpoofedHeadersFilter`** | **`X-User-Id` / `X-User-Roles` removed** |
| `-100` | `JwtBlacklistFilter` | — |
| security | `SecurityConfig` | Validates `Authorization` Bearer token |
| `-90` | `AuthHeaderPropagationFilter` | Re-adds `X-User-*` from JWT claims |

---

## Headers: Strip vs Preserve vs Re-add

| Header | Client may send? | This filter | Later in chain |
|--------|:----------------:|:-----------:|----------------|
| `X-User-Id` | ❌ Ignored if sent | **Removed** | Re-added by `AuthHeaderPropagationFilter` from JWT `sub` |
| `X-User-Roles` | ❌ Ignored if sent | **Removed** | Re-added from JWT `roles` |
| `Authorization` | ✅ Required for auth | Preserved | Forwarded to downstream |
| `X-Correlation-Id` | ✅ Optional | Preserved | Set by `CorrelationIdFilter` if missing |
| `X-Internal-Api-Key` | N/A at gateway | Preserved | Internal routes not on public gateway |

---

## Two-Layer Defense (with AuthHeaderPropagationFilter)

[`AuthHeaderPropagationFilter`](./AuthHeaderPropagationFilter.md) also removes `X-User-*` before re-adding them from the JWT:

```java
// AuthHeaderPropagationFilter — defense in depth
r.headers(h -> {
    h.remove("X-User-Id");
    h.remove("X-User-Roles");
});
r.header("X-User-Id", userId);
r.header("X-User-Roles", rolesHeader);
```

| Layer | When | Why both? |
|-------|------|-----------|
| **StripSpoofedHeadersFilter** (-200) | Before security | Ensures forged headers never influence early filters or logs |
| **AuthHeaderPropagationFilter** (-90) | After JWT validation | Clears any edge-case remnants; sets trusted values |

> Belt-and-suspenders: even if a future filter accidentally reintroduced client headers, propagation still sanitizes before setting JWT-derived values.

---

## Scenarios

| Scenario | Incoming client headers | After this filter | After AuthHeaderPropagationFilter |
|----------|------------------------|-------------------|-----------------------------------|
| Normal authenticated request | None | None | `X-User-Id` + `X-User-Roles` from JWT |
| Attacker forges admin headers | `X-User-Id: 1`, `X-User-Roles: ROLE_ADMIN` | **Removed** | Values from JWT only (`ROLE_CUSTOMER`) |
| Public path, no JWT | Forged headers | **Removed** | None (no JWT context) |
| Valid JWT + forged headers | Both Bearer + fake `X-User-Id` | Fake ID **removed** | Real `sub` from token |
| Direct microservice access (bypass gateway) | Forged headers | **Not stripped** | Services must validate JWT only |

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Validate JWT | [`SecurityConfig.md`](./SecurityConfig.md) |
| Add trusted identity headers | [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) |
| Strip `Authorization` header | Never — needed for auth |
| Strip `X-Correlation-Id` | [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) manages that header |
| Block direct service access | Network policies / internal-only ports |
| Strip `X-Internal-Api-Key` | Internal APIs not exposed on public gateway routes |

---

## Downstream Service Responsibility

Even with this filter, microservices **must not trust headers alone**:

| Access path | Strip filter applies? | Service must |
|-------------|:---------------------:|--------------|
| Through API Gateway (`:8080`) | ✅ Yes | Validate JWT + optionally read headers |
| Direct to service (`:8081`, etc.) | ❌ No | Validate JWT; ignore or distrust `X-User-*` |

```java
// Safe pattern — JWT is source of truth
@PreAuthorize("hasRole('CUSTOMER')")
public Order getOrder(@AuthenticationPrincipal Jwt jwt) {
    String userId = jwt.getSubject();
    // ...
}
```

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Header spoofing at gateway | 🟢 Mitigated | Core purpose of this filter |
| Bypass via direct service URL | 🟡 | Requires network isolation |
| Case sensitivity of header names | 🟢 | Spring `HttpHeaders.remove` uses canonical names |
| Multiple values for same header | 🟢 | `remove()` clears all values |
| Performance | 🟢 | Two header removals — negligible cost |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| Downstream sees client `X-User-Id` without JWT match | Request bypassed gateway | Route traffic only through gateway |
| Headers always empty on downstream | No JWT / public path | Expected — propagation only runs when authenticated |
| Admin spoof attempt in logs | Strip working | Verify downstream uses JWT not headers for auth |
| Filter not running | Bean not scanned | Confirm `@Component` in `com.key.gateway.filter` |

### Verify strip behavior

```bash
# Send forged headers through gateway
curl -v http://localhost:8080/api/orders \
  -H "Authorization: Bearer <valid-token>" \
  -H "X-User-Id: fake-admin-id" \
  -H "X-User-Roles: ROLE_ADMIN"
```

Downstream should receive `X-User-Id` matching JWT `sub`, **not** `fake-admin-id`. Check service logs or a test endpoint that echoes headers.

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) | Re-adds trusted headers after JWT validation |
| [`SecurityConfig.md`](./SecurityConfig.md) | JWT validation in pipeline |
| [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) | Runs immediately after this filter |
| [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) | Runs before this filter |
| [`PENDING_GAPS_MASTER.md`](../../PENDING_GAPS_MASTER.md) | Gap 1.10 marked done |

---

## See also

- [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) — trusted identity header propagation
- [`SecurityConfig.md`](./SecurityConfig.md) — full gateway security pipeline
- [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) — next filter in chain (-100)
- [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) — where JWT `sub` and `roles` originate

---

*Last updated: July 2026*
