# CorsConfig

> **Package:** `com.key.gateway.config`  
> **Source:** [`CorsConfig.java`](../src/main/java/com/key/gateway/config/CorsConfig.java)  
> **Framework:** [Spring Cloud Gateway](https://docs.spring.io/spring-cloud-gateway/reference/) (WebFlux / reactive)  
> **Bean:** `corsWebFilter` — `CorsWebFilter`

---

## Overview

`CorsConfig` enables **Cross-Origin Resource Sharing (CORS)** on the API Gateway so browser-based clients (Angular frontend, Postman in browser mode, etc.) can call the API from a different origin (e.g. `http://localhost:4200` → `http://localhost:8080`).

| Aspect | Detail |
|--------|--------|
| 🌐 **Scope** | All paths (`/**`) |
| 🔧 **Stack** | Reactive — `CorsWebFilter` (not servlet `CorsFilter`) |
| 🎯 **Purpose** | Allow browser cross-origin requests to the gateway |
| 📍 **Where** | API Gateway only — downstream services do not need their own CORS config for browser traffic |
| ⚙️ **Config style** | Hardcoded in Java (no `application.yml` properties yet) |

> 💡 **Why at the gateway?** All browser traffic enters through port `8080`. Configuring CORS once at the edge avoids duplicating rules across user-service, cart-service, order-service, etc.

---

## The Bean — `corsWebFilter`

```java
@Bean
public CorsWebFilter corsWebFilter() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOriginPatterns(List.of("*"));
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return new CorsWebFilter(source);
}
```

---

## CORS Settings Reference

| Setting | Value | Meaning |
|---------|-------|---------|
| `allowedOriginPatterns` | `*` | Any origin allowed (reflects actual origin in response) |
| `allowedMethods` | `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`, `PATCH` | HTTP verbs browsers may use |
| `allowedHeaders` | `*` | Any request header allowed (includes `Authorization`, `Content-Type`) |
| `allowCredentials` | `true` | Browser may send cookies / `Authorization` header cross-origin |
| Path pattern | `/**` | Applies to every gateway route |

---

## How CORS Works — Browser Flow

```mermaid
sequenceDiagram
    participant FE as Browser (Angular)<br/>localhost:4200
    participant GW as API Gateway<br/>localhost:8080
    participant SVC as Downstream service

    Note over FE,GW: Simple GET (no preflight)
    FE->>GW: GET /api/inventory/products<br/>Origin: http://localhost:4200
    GW->>GW: CorsWebFilter adds CORS headers
    GW->>SVC: Proxy request
    SVC-->>GW: 200 OK
    GW-->>FE: 200 + Access-Control-Allow-Origin

    Note over FE,GW: POST with Authorization (preflight)
    FE->>GW: OPTIONS /api/orders<br/>Access-Control-Request-Method: POST
    GW-->>FE: 204 + CORS preflight headers
    FE->>GW: POST /api/orders<br/>Authorization: Bearer eyJ...
    GW->>SVC: Proxy with JWT
    SVC-->>GW: 201 Created
    GW-->>FE: 201 + CORS headers
```

### Simple vs preflight requests

| Request type | Example | CORS behavior |
|--------------|---------|---------------|
| **Simple** | `GET /api/inventory/products` | Gateway adds CORS headers on response |
| **Preflight** | `POST` with `Authorization: Bearer ...` | Browser sends `OPTIONS` first; gateway responds with allowed methods/headers |
| **Non-browser** | curl, Feign, Postman desktop | CORS not applied — no `Origin` header enforcement |

---

## Gateway Request Pipeline

```mermaid
flowchart TB
    REQ["Browser request<br/>with Origin header"]

    REQ --> CORS["🌐 CorsWebFilter<br/><i>CorsConfig</i>"]
    CORS --> SEC["🛡️ SecurityWebFilterChain<br/><i>SecurityConfig — JWT</i>"]
    SEC --> FILTERS["Other global filters<br/><i>CorrelationId, Logging, etc.</i>"]
    FILTERS --> ROUTE["Spring Cloud Gateway<br/>route to microservice"]

    CORS -->|"OPTIONS preflight"| PREFLIGHT["Return CORS headers<br/><i>may not reach downstream</i>"]

    style CORS fill:#e8f4fd,stroke:#2196F3,stroke-width:3px
    style SEC fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style ROUTE fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
```

| Layer | Class | CORS role |
|-------|-------|-----------|
| 1️⃣ | `CorsWebFilter` | Handles `Origin`, preflight `OPTIONS`, adds response headers |
| 2️⃣ | `SecurityWebFilterChain` | JWT validation — separate from CORS |
| 3️⃣ | Gateway routes | Proxy to user-service, cart-service, auth-service, etc. |

> CORS and JWT security are **orthogonal**. CORS tells the browser what's allowed; JWT tells the gateway whether the user is authenticated.

---

## Response Headers Added

When a browser sends an `Origin` header, `CorsWebFilter` adds headers like:

| Header | Example value | Purpose |
|--------|---------------|---------|
| `Access-Control-Allow-Origin` | `http://localhost:4200` | Reflects requesting origin (not literal `*` when credentials enabled) |
| `Access-Control-Allow-Methods` | `GET,POST,PUT,DELETE,OPTIONS,PATCH` | Permitted HTTP methods |
| `Access-Control-Allow-Headers` | `*` | Permitted request headers |
| `Access-Control-Allow-Credentials` | `true` | Browser may include credentials |
| `Access-Control-Max-Age` | *(Spring default)* | How long preflight result is cached |

---

## Scenarios

| Scenario | Outcome |
|----------|---------|
| ✅ Angular app at `localhost:4200` calls `GET /api/inventory/products` | CORS headers added — browser allows response |
| ✅ Frontend sends `POST /api/orders` with `Authorization: Bearer ...` | Preflight `OPTIONS` succeeds → actual `POST` proceeds |
| ✅ User registers via `POST /api/users` from browser | Public path + CORS headers — registration works |
| ✅ Token request via `POST /oauth2/token` from browser | Proxied to auth-service with CORS headers |
| ⏭️ curl / Postman desktop / Feign client | No `Origin` header — CORS filter passes through unchanged |
| ⏭️ Angular dev server with `proxy.conf.json` | Requests appear same-origin — CORS not triggered |
| ❌ Browser blocks response (if CORS removed) | `Access-Control-Allow-Origin` missing → browser console CORS error |

---

## Frontend Integration

### Production — direct gateway calls

The Angular app calls the gateway URL directly (e.g. `http://localhost:8080`). `CorsConfig` is **required** for cross-origin browser access.

```
Browser (localhost:4200)  →  API Gateway (localhost:8080)  →  microservices
         ↑ CORS required here
```

### Local dev — proxy bypass

During `ng serve`, `proxy.conf.json` forwards `/api` and `/oauth2` to the gateway as **same-origin** requests:

```json
{
  "/api":    { "target": "http://localhost:8080", "secure": false, "changeOrigin": true },
  "/oauth2": { "target": "http://localhost:8080", "secure": false, "changeOrigin": true }
}
```

| Mode | CORS needed? |
|------|:------------:|
| `ng serve` + proxy | ❌ No — same origin (`localhost:4200`) |
| Production / direct gateway URL | ✅ Yes — different origin |

---

## Routes Covered

Because CORS is registered on `/**`, it applies to **all** gateway routes:

| Route prefix | Downstream | Browser use case |
|--------------|------------|------------------|
| `/api/users/**` | user-service | Registration, profile |
| `/api/carts/**` | cart-service | Shopping cart |
| `/api/orders/**` | order-service | Checkout |
| `/api/payments/**` | payment-service | Payments |
| `/api/inventory/**` | inventory-service | Product catalog |
| `/oauth2/**` | auth-service | Login / token |
| `/api/auth/**` | auth-service | Logout |
| `/actuator/health` | gateway itself | Health (typically not browser-facing) |

---

## `allowedOriginPatterns("*")` + `allowCredentials(true)`

| Combination | Valid? | Behavior |
|-------------|:------:|----------|
| `allowedOrigins("*")` + `allowCredentials(true)` | ❌ | Spec violation — Spring rejects or misbehaves |
| `allowedOriginPatterns("*")` + `allowCredentials(true)` | ✅ | Spring reflects the actual `Origin` header value |

Spring 5.3+ introduced `allowedOriginPatterns` specifically to support credential-bearing cross-origin requests without hardcoding every frontend URL during development.

---

## Security Considerations

| Topic | Current (dev) | Production recommendation |
|-------|:-------------:|---------------------------|
| Origin `*` pattern | 🟡 Permissive | 🟢 Restrict to known domains: `https://app.yourdomain.com` |
| `allowCredentials(true)` | 🟢 Needed for JWT | Keep — frontend sends `Authorization` header |
| Hardcoded config | 🟡 | 🟢 Externalize to `application.yml` or env vars |
| CORS vs auth | 🟢 Separate | CORS does not replace JWT — it only controls browser access |
| Downstream CORS | 🟢 Not needed | Gateway handles all browser CORS at the edge |

### Production example (restrict origins)

```java
config.setAllowedOriginPatterns(List.of(
    "https://app.yourdomain.com",
    "https://staging.yourdomain.com"
));
```

Or via YAML (future enhancement):

```yaml
app:
  cors:
    allowed-origins:
      - https://app.yourdomain.com
```

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| JWT validation | [`SecurityConfig.md`](./SecurityConfig.md) |
| Security headers (`X-Frame-Options`, CSP) | [`SecurityHeadersFilter.md`](./SecurityHeadersFilter.md) |
| Rate limiting | `RequestRateLimiter` in `application.yml` |
| Route proxying | Spring Cloud Gateway routes in `application.yml` |
| Strip spoofed headers | [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) |
| CORS on downstream services | Not needed for browser traffic through gateway |

---

## Troubleshooting

| Browser console error | Likely cause | Fix |
|-----------------------|--------------|-----|
| `No 'Access-Control-Allow-Origin' header` | CORS filter missing or gateway not reached | Verify `CorsConfig` bean loads; check gateway URL |
| `Credential flag is true, but origin is '*'` | Using `allowedOrigins("*")` with credentials | Use `allowedOriginPatterns("*")` (already done) |
| CORS error only in production | Frontend origin not in allowed list | Add production domain to `allowedOriginPatterns` |
| Works in dev, fails in prod | Dev uses `proxy.conf.json` (no CORS) | Configure CORS for production origin |
| `401` on authenticated endpoint | JWT issue, not CORS | CORS succeeded — check token / `SecurityConfig` paths |

### Verify CORS with curl (preflight)

```bash
curl -X OPTIONS http://localhost:8080/api/orders \
  -H "Origin: http://localhost:4200" \
  -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: Authorization,Content-Type" \
  -v
```

Look for `Access-Control-Allow-Origin` and `Access-Control-Allow-Methods` in the response.

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`SecurityConfig.md`](./SecurityConfig.md) | JWT auth — runs after CORS in filter chain |
| [`SecurityHeadersFilter.md`](./SecurityHeadersFilter.md) | Adds hardening headers on all responses |
| [`application.yml`](../src/main/resources/application.yml) | Gateway routes, JWT issuer, rate limiting |
| [`GatewayConfig.java`](../src/main/java/com/key/gateway/config/GatewayConfig.java) | Rate-limit key resolver — see [`GatewayConfig.md`](./GatewayConfig.md) |
| `frontend/proxy.conf.json` | Dev proxy — bypasses CORS locally |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — JWT validation and public path rules
- [`GatewayConfig.md`](./GatewayConfig.md) — IP-based rate limiting key resolver
- [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) — `X-Correlation-Id` on every request
- [`SecurityHeadersFilter.md`](./SecurityHeadersFilter.md) — CSP and browser hardening headers on responses
- [`SecurityConfig.md`](./SecurityConfig.md) — gateway JWT security and path rules
- [`frontend/FRONTEND_ARCHITECTURE_GUIDE.md`](../../frontend/FRONTEND_ARCHITECTURE_GUIDE.md) — Angular proxy and API base URL
- [`SECURITY_IMPLEMENTATION_PLAN.md`](../../SECURITY_IMPLEMENTATION_PLAN.md) — gateway security checklist
- [`auth-service/docs/SecurityConfig.md`](../../auth-service/docs/SecurityConfig.md) — auth-service security (separate from gateway CORS)

---

*Last updated: July 2026*
