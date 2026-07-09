# SecurityHeadersFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`SecurityHeadersFilter.java`](../src/main/java/com/key/gateway/filter/SecurityHeadersFilter.java)  
> **Type:** Global gateway filter (`@Component`)  
> **Order:** `Ordered.LOWEST_PRECEDENCE` — headers attached on **response commit**  
> **Scope:** All gateway responses (API JSON, fallbacks, health, OAuth2 proxy)

---

## Overview

`SecurityHeadersFilter` adds **HTTP security response headers** to every response leaving the API Gateway. These headers instruct browsers to apply defensive policies against MIME sniffing, clickjacking, excessive permissions, and some classes of XSS — hardening the edge even when downstream microservices do not set headers themselves.

| Aspect | Detail |
|--------|--------|
| 🛡️ **When** | `response.beforeCommit()` — just before bytes are sent to the client |
| 📤 **Direction** | Response headers only — does not modify requests |
| 🌐 **Scope** | Every route — `/api/**`, `/oauth2/**`, `/fallback/**`, `/actuator/health` |
| ⚙️ **Config** | Hardcoded in Java (no `application.yml` properties) |
| 🔒 **Stack** | WebFlux reactive `GlobalFilter` |

> 💡 **Why at the gateway?** One place to enforce browser security headers for all proxied traffic instead of duplicating policy across eight microservices.

---

## Headers Added

| Header | Value | Protects against |
|--------|-------|------------------|
| `X-Content-Type-Options` | `nosniff` | MIME-type sniffing attacks |
| `X-Frame-Options` | `DENY` | Clickjacking (page embedded in iframe) |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | Leaking full URL in `Referer` on cross-origin navigations |
| `Permissions-Policy` | `geolocation=(), microphone=(), camera=()` | Browser feature abuse (disables geo/mic/camera APIs) |
| `Content-Security-Policy` | See [CSP breakdown](#content-security-policy-csp) below | XSS, unauthorized script/style/load sources |

### Not included (today)

| Header | Status | Typical placement |
|--------|--------|-----------------|
| `Strict-Transport-Security` (HSTS) | ❌ Not in filter | TLS-terminating ingress / load balancer |
| `X-XSS-Protection` | ❌ Deprecated | Modern browsers use CSP instead |
| `Cache-Control` | ❌ | Per-route / per-service concern |

> HSTS is listed in project gap tracking alongside this filter, but **TLS enforcement belongs at ingress** when HTTPS terminates there — not on individual JSON API responses from an internal HTTP gateway.

---

## Content-Security-Policy (CSP)

```
default-src 'self';
img-src 'self' data: https:;
style-src 'self' 'unsafe-inline' https://fonts.googleapis.com;
font-src 'self' https://fonts.gstatic.com;
script-src 'self' 'unsafe-inline'
```

| Directive | Allows | Rationale |
|-----------|--------|-----------|
| `default-src 'self'` | Same-origin only by default | Baseline restrictiveness |
| `img-src` | `self`, `data:`, `https:` | Images from HTTPS CDNs |
| `style-src` | `self`, `unsafe-inline`, Google Fonts CSS | Angular / inline styles in dev tooling |
| `font-src` | `self`, `fonts.gstatic.com` | Google Fonts web fonts |
| `script-src` | `self`, `unsafe-inline` | Permissive — API gateway mostly returns JSON |

> ⚠️ **`unsafe-inline` in CSP** relaxes XSS protection. Acceptable for a gateway that primarily serves JSON to API clients; tighten if the gateway ever serves a browser-hosted SPA directly.

---

## How It Works

```mermaid
flowchart TB
    REQ["Request enters gateway"]
    REQ --> CHAIN["Filter chain + route<br/>→ downstream service"]
    CHAIN --> RESP["Response ready to send"]
    RESP --> COMMIT["beforeCommit callback"]
    COMMIT --> ADD["Add 5 security headers"]
    ADD --> CLIENT["Response to client"]

    style COMMIT fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style ADD fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
```

### Source logic

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    exchange.getResponse().beforeCommit(() -> {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.add("X-Content-Type-Options", "nosniff");
        headers.add("X-Frame-Options", "DENY");
        headers.add("Referrer-Policy", "strict-origin-when-cross-origin");
        headers.add("Permissions-Policy", "geolocation=(), microphone=(), camera=()");
        headers.add("Content-Security-Policy", "default-src 'self'; ...");
        return Mono.empty();
    });
    return chain.filter(exchange);
}
```

| Mechanism | Why `beforeCommit` |
|-----------|-------------------|
| `beforeCommit()` | Runs once, immediately before response is written — status and body already set |
| `headers.add(...)` | Appends to response — does not replace downstream headers |
| Runs on all responses | Includes `401`, `429`, `503` fallback — not only `200` |

---

## Position in the Filter Pipeline

```mermaid
flowchart LR
    REQ["Request"] --> IN["Inbound filters<br/>CORS, blacklist, security, rate limit"]
    IN --> ROUTE["Route → microservice"]
    ROUTE --> OUT["Outbound: SecurityHeadersFilter<br/>+ LoggingFilter"]
    OUT --> CLIENT["Client"]

    style OUT fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
```

| Phase | Filter | Security headers |
|-------|--------|------------------|
| Inbound | `CorrelationIdFilter`, `JwtBlacklistFilter`, `SecurityConfig`, etc. | Not added yet |
| Route | Proxy to service | Downstream may add its own headers |
| **Pre-commit** | **`SecurityHeadersFilter`** | **Gateway security headers appended** |

Shares `LOWEST_PRECEDENCE` with [`LoggingFilter`](./LoggingFilter.md) — both run late in the global filter chain; header injection happens on response commit independently of log timing.

---

## Scenarios

| Scenario | Security headers on response? |
|----------|:------------------------------:|
| ✅ `GET /api/inventory/products` → `200 JSON` | Yes — all 5 headers |
| ✅ `POST /api/orders` → `201 JSON` | Yes |
| ❌ `GET /api/orders` no JWT → `401` | Yes — even error responses |
| ❌ Rate limited → `429` | Yes |
| ❌ Circuit breaker → `503` `/fallback/**` | Yes |
| `GET /actuator/health` | Yes |
| `POST /oauth2/token` → token JSON | Yes |
| curl / Postman / Feign | Headers present — browsers enforce; CLI ignores |

> API clients (curl, Feign) receive the headers but are unaffected. **Browsers** enforce CSP, frame options, etc. when rendering or embedding content.

---

## Relationship to CORS

| Concern | Component | Layer |
|---------|-----------|-------|
| Cross-origin **requests** allowed? | [`CorsConfig`](./CorsConfig.md) | Request/response CORS headers (`Access-Control-Allow-*`) |
| Browser **security policy** on responses? | **`SecurityHeadersFilter`** | `CSP`, `X-Frame-Options`, etc. |

Both can apply to the same browser response — they solve different problems and are complementary.

```mermaid
flowchart TB
    BROWSER["Browser client"]

    BROWSER --> CORS["CorsWebFilter<br/><i>Can I call this API?</i>"]
    CORS --> API["Gateway + downstream"]
    API --> SEC["SecurityHeadersFilter<br/><i>How should I treat this response?</i>"]
    SEC --> BROWSER

    style CORS fill:#e8f4fd,stroke:#2196F3
    style SEC fill:#fff3e0,stroke:#FF9800
```

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| CORS (`Access-Control-Allow-Origin`) | [`CorsConfig.md`](./CorsConfig.md) |
| JWT validation | [`SecurityConfig.md`](./SecurityConfig.md) |
| HTTPS / TLS | Ingress / load balancer |
| HSTS (`Strict-Transport-Security`) | Not implemented — use ingress |
| Strip spoofed request headers | [`StripSpoofedHeadersFilter.md`](./StripSpoofedHeadersFilter.md) |
| Per-service security headers | Optional downstream — gateway provides baseline |
| Remove unsafe downstream headers | Only **adds** headers — does not strip |

---

## Production Recommendations

| Topic | Current (dev) | Production |
|-------|:-------------:|------------|
| CSP `unsafe-inline` | 🟡 Permissive | 🟢 Tighten if gateway serves SPA HTML |
| HSTS | ❌ Not in filter | 🟢 Add at ingress: `Strict-Transport-Security: max-age=31536000` |
| Centralized config | 🟡 Hardcoded Java | 🟢 Externalize to YAML for env-specific CSP |
| API-only JSON responses | 🟢 Headers harmless | Keep — protects error pages and fallbacks |
| Duplicate headers | 🟡 Uses `add()` | Monitor — switch to `set()` if duplicates appear |

### Example ingress HSTS (nginx)

```nginx
add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
```

---

## Verify Headers

```bash
curl -sI http://localhost:8080/api/inventory/products | grep -iE \
  "x-content-type-options|x-frame-options|referrer-policy|permissions-policy|content-security-policy"
```

Expected output (values abbreviated):

```http
X-Content-Type-Options: nosniff
X-Frame-Options: DENY
Referrer-Policy: strict-origin-when-cross-origin
Permissions-Policy: geolocation=(), microphone=(), camera=()
Content-Security-Policy: default-src 'self'; img-src ...
```

---

## Security Considerations

| Attack / risk | Mitigation from this filter |
|---------------|----------------------------|
| Clickjacking | `X-Frame-Options: DENY` |
| MIME confusion | `X-Content-Type-Options: nosniff` |
| XSS (browser context) | CSP limits script/style sources |
| Referrer leakage | `Referrer-Policy` |
| Unwanted device APIs | `Permissions-Policy` |
| API JSON theft via browser | **Not primary defense** — use JWT + CORS |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| Headers missing | Filter bean not loaded | Verify `@Component` scan on `com.key.gateway` |
| Duplicate CSP headers | Downstream also sets CSP | Consolidate policy or use `set()` instead of `add()` |
| Angular app CSP violations | Strict CSP on API responses | API JSON rarely triggers CSP; check if HTML is served via gateway |
| HSTS missing | Not in this filter | Configure at ingress — see above |

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`CorsConfig.md`](./CorsConfig.md) | Cross-origin request policy (complementary) |
| [`SecurityConfig.md`](./SecurityConfig.md) | Authentication — separate from response hardening |
| [`LoggingFilter.md`](./LoggingFilter.md) | Same filter order tier (`LOWEST_PRECEDENCE`) |
| [`PENDING_GAPS_MASTER.md`](../../PENDING_GAPS_MASTER.md) | Gap 2.5 marked done for security headers |

---

## See also

- [`CorsConfig.md`](./CorsConfig.md) — CORS for browser API calls
- [`SecurityConfig.md`](./SecurityConfig.md) — JWT security at the gateway
- [`SECURITY_IMPLEMENTATION_PLAN.md`](../../SECURITY_IMPLEMENTATION_PLAN.md) — full security rollout
- [`docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md`](../../docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md) — XSS / CSP in CI context

---

*Last updated: July 2026*
