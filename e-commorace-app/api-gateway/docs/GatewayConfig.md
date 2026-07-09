# GatewayConfig

> **Package:** `com.key.gateway.config`  
> **Source:** [`GatewayConfig.java`](../src/main/java/com/key/gateway/config/GatewayConfig.java)  
> **Framework:** [Spring Cloud Gateway](https://docs.spring.io/spring-cloud-gateway/reference/) — `RequestRateLimiter` + Redis  
> **Bean:** `userKeyResolver` — `KeyResolver`

---

## Overview

`GatewayConfig` provides the **rate-limiting key resolver** for the API Gateway. It defines how Spring Cloud Gateway identifies *who* is making a request so the Redis-backed `RequestRateLimiter` can enforce per-client quotas.

| Aspect | Detail |
|--------|--------|
| 🎯 **Bean** | `userKeyResolver` — resolves rate-limit key per request |
| 🔑 **Key strategy** | Client IP address (`RemoteAddress`) |
| 📊 **Limiter** | `RequestRateLimiter` in `application.yml` `default-filters` |
| 🗄️ **Backend** | Redis (reactive) — shared across gateway replicas |
| 🌐 **Scope** | All routes — applied as a default filter |

> 💡 **One-line summary:** Each client IP gets its own token bucket — 10 requests/second sustained, burst up to 20.

---

## The Bean — `userKeyResolver`

```java
@Bean
public KeyResolver userKeyResolver() {
    return exchange -> Mono.just(
        exchange.getRequest().getRemoteAddress() != null
            ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
            : "anonymous"
    );
}
```

| Return value | When |
|--------------|------|
| `"192.168.1.42"` | Normal request with known remote address |
| `"anonymous"` | `getRemoteAddress()` is `null` (edge case — missing socket info) |

---

## How It Connects to Rate Limiting

```mermaid
flowchart TB
    REQ["Incoming request"]

    REQ --> KR["🔑 userKeyResolver<br/><i>extract IP address</i>"]
    KR --> RL["📊 RequestRateLimiter<br/><i>default-filters</i>"]
    RL --> REDIS["🗄️ Redis<br/><i>token bucket per IP</i>"]

    REDIS -->|"tokens available"| ALLOW["✅ Forward to route"]
    REDIS -->|"bucket empty"| DENY["❌ 429 Too Many Requests"]

    style KR fill:#fff3e0,stroke:#FF9800,stroke-width:3px
    style RL fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style REDIS fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
    style ALLOW fill:#e8f5e9,stroke:#4CAF50
    style DENY fill:#ffebee,stroke:#F44336
```

### Wiring in `application.yml`

```yaml
spring:
  cloud:
    gateway:
      default-filters:
        - name: RequestRateLimiter
          args:
            key-resolver: "#{@userKeyResolver}"
            redis-rate-limiter.replenishRate: 10
            redis-rate-limiter.burstCapacity: 20
```

| Property | Value | Meaning |
|----------|-------|---------|
| `key-resolver` | `#{@userKeyResolver}` | SpEL reference to the bean in this class |
| `replenishRate` | `10` | 10 tokens added per second (sustained rate) |
| `burstCapacity` | `20` | Maximum tokens in bucket (allows short bursts) |

> **Default filter** = every route (`/api/users`, `/api/orders`, `/oauth2/token`, etc.) gets rate limited automatically.

---

## Token Bucket Behavior

```mermaid
sequenceDiagram
    participant C as Client (IP: 10.0.0.5)
    participant GW as API Gateway
    participant KR as userKeyResolver
    participant R as Redis

    C->>GW: Request #1
    GW->>KR: Resolve key
    KR-->>GW: "10.0.0.5"
    GW->>R: Consume 1 token for "10.0.0.5"
    R-->>GW: ✅ Allowed (19 tokens left)
    GW-->>C: 200 OK

    Note over C,R: ... 20 rapid requests ...

    C->>GW: Request #21 (within 1 second)
    GW->>R: Consume 1 token
    R-->>GW: ❌ Bucket empty
    GW-->>C: 429 Too Many Requests
```

| Metric | Value | Effect |
|--------|-------|--------|
| Sustained rate | 10 req/s per IP | Steady-state throughput per client |
| Burst | 20 tokens | Client can send up to 20 requests instantly, then throttled |
| Replenish | 10 tokens/sec | Bucket refills continuously |
| Shared state | Redis | Multiple gateway pods share the same counters |

### Example timeline (single IP)

| Time | Requests sent | Tokens remaining | Result |
|------|:-------------:|:----------------:|--------|
| T+0ms | 15 rapid | 5 | All 15 succeed (burst) |
| T+100ms | 5 more | 0 | 5 succeed, then bucket empty |
| T+200ms | 1 more | 0 | ❌ `429 Too Many Requests` |
| T+1000ms | 1 | ~10 | ✅ Replenished — request succeeds |

---

## Request Pipeline Position

```mermaid
flowchart LR
    REQ["Request"] --> CORS["CorsWebFilter"]
    CORS --> SEC["SecurityConfig<br/>JWT validation"]
    SEC --> RL["RequestRateLimiter<br/><i>uses userKeyResolver</i>"]
    RL --> CB["CircuitBreaker / Retry<br/><i>per route</i>"]
    CB --> SVC["Downstream microservice"]

    style RL fill:#fff3e0,stroke:#FF9800,stroke-width:3px
```

| Order | Component | Role |
|:-----:|-----------|------|
| 1 | `CorsWebFilter` | CORS headers |
| 2 | `SecurityWebFilterChain` | JWT validation |
| 3 | `RequestRateLimiter` | **Uses `userKeyResolver`** — throttle before proxying |
| 4 | Route filters | Circuit breaker, retry per service |

---

## Scenarios

| Scenario | Resolved key | Rate limit bucket |
|----------|--------------|-------------------|
| Browser at `192.168.1.10` calls `GET /api/inventory/products` | `192.168.1.10` | Independent bucket for that IP |
| Same IP calls `POST /api/orders` | `192.168.1.10` | Same bucket — all routes share per-IP limit |
| Different IP `10.0.0.2` | `10.0.0.2` | Separate bucket |
| `getRemoteAddress()` is null | `anonymous` | All such requests share one `"anonymous"` bucket |
| Gateway replica 1 and replica 2 | Same client IP | **Same Redis bucket** — limits are global |

### HTTP 429 response

When the bucket is empty, Spring Cloud Gateway returns:

```http
HTTP/1.1 429 Too Many Requests
```

No request is forwarded to downstream services — the gateway rejects it immediately.

---

## IP Resolution — Important Caveats

| Environment | What IP is resolved | Implication |
|-------------|--------------------|----|
| **Direct client → gateway** | Real client IP | ✅ Works as intended |
| **Behind reverse proxy / ingress** | Proxy pod IP (not client) | ⚠️ All users may share one bucket |
| **Docker Compose local** | Docker bridge IP | Usually one IP per host — acceptable for dev |
| **K8s without `X-Forwarded-For` handling** | Ingress controller IP | ⚠️ Rate limit applies per ingress, not per user |

> 🚨 **Production note:** This resolver uses `getRemoteAddress()` only — it does **not** read `X-Forwarded-For` or `X-Real-IP`. Behind an ingress/nginx, consider a custom `KeyResolver` that extracts the client IP from trusted forwarded headers.

### Future improvement — user-based limiting

```java
// Alternative: rate limit by authenticated user instead of IP
@Bean
public KeyResolver userIdKeyResolver() {
    return exchange -> exchange.getPrincipal()
        .map(p -> p.getName())
        .defaultIfEmpty(
            exchange.getRequest().getRemoteAddress() != null
                ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
                : "anonymous"
        );
}
```

---

## Redis Dependency

Rate limiting requires **reactive Redis**:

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

| Requirement | Why |
|-------------|-----|
| Redis running | `RequestRateLimiter` stores token bucket state in Redis |
| Reactive starter | Gateway is WebFlux — needs non-blocking Redis client |
| Shared Redis across gateway pods | Ensures consistent limits with horizontal scaling |

> If Redis is unavailable, gateway startup or rate-limiter filter may fail — Redis is a **hard dependency** for rate limiting.

---

## Two Layers of Rate Limiting

This project applies rate limiting at two levels:

```mermaid
flowchart TB
    REQ["Client request"]

    REQ --> L1["Layer 1: Gateway<br/>RequestRateLimiter + userKeyResolver<br/><i>10/s, burst 20 per IP</i>"]
    L1 --> L2["Layer 2: Service<br/>Resilience4j RateLimiter<br/><i>10/s per service instance</i>"]
    L2 --> SVC["Business logic"]

    style L1 fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style L2 fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
```

| Layer | Config location | Key | Limit |
|-------|-----------------|-----|-------|
| **Gateway** | `application.yml` + `GatewayConfig` | Client IP | 10/s, burst 20 |
| **Service** | `application.yml` Resilience4j | Per service instance | 10/s |

Both layers protect against overload — gateway stops floods at the edge; services have a second safety net.

---

## SpEL Bean Reference — `#{@userKeyResolver}`

| Syntax | Meaning |
|--------|---------|
| `#{...}` | Spring Expression Language (SpEL) |
| `@userKeyResolver` | Reference to the `@Bean` method name in `GatewayConfig` |
| Used in YAML | Spring Cloud Gateway resolves the bean at runtime |

This is the standard Spring Cloud Gateway pattern for injecting custom `KeyResolver` beans into filter configuration.

---

## What This Class Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Define rate limit numbers (`10`, `20`) | `application.yml` `default-filters` |
| Redis connection | `application.yml` `spring.redis` + reactive starter |
| Route definitions | `application.yml` `spring.cloud.gateway.routes` |
| JWT validation | [`SecurityConfig.md`](./SecurityConfig.md) |
| CORS | [`CorsConfig.java`](../src/main/java/com/key/gateway/config/CorsConfig.java) |
| Circuit breaker / retry | Per-route filters in `application.yml` |
| Return custom 429 body | Default gateway behavior — no custom error handler |

---

## Configuration Tuning

| Goal | What to change |
|------|----------------|
| **Stricter limits** | Lower `replenishRate` (e.g. `5`) and `burstCapacity` (e.g. `10`) in `application.yml` |
| **Per-user limits** | Replace `userKeyResolver` with JWT/subject-based `KeyResolver` |
| **Per-route limits** | Move `RequestRateLimiter` from `default-filters` to individual route `filters` with different rates |
| **Disable rate limiting** | Remove `RequestRateLimiter` from `default-filters` |
| **Behind ingress** | Custom resolver reading `X-Forwarded-For` from trusted proxy |

---

## Security & Operations

| Topic | Current (dev) | Production recommendation |
|-------|:-------------:|---------------------------|
| IP-based limiting | 🟢 Good default | Keep for anonymous/public endpoints |
| Ingress IP issue | 🟡 Not handled | Add forwarded-header resolver behind nginx/ingress |
| Redis availability | 🟡 Hard dependency | Redis HA (sentinel/cluster), health checks |
| `anonymous` fallback | 🟡 Shared bucket | Monitor — should be rare in production |
| DDoS mitigation | 🟢 First line of defense | Combine with WAF / ingress rate limits |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `429` on normal usage | Limits too low or shared IP (NAT/proxy) | Raise limits or fix IP resolution |
| All users share one bucket | Behind proxy — resolver sees proxy IP | Use `X-Forwarded-For` resolver |
| Gateway fails to start | Redis not reachable | Start Redis; check `SPRING_DATA_REDIS_HOST` |
| Rate limit not applied | `RequestRateLimiter` removed from YAML | Verify `default-filters` block |
| Bean not found error | `userKeyResolver` bean missing | Ensure `GatewayConfig` is scanned |

### Verify rate limiting

```bash
# Send 25 rapid requests — expect 429 after burst is exhausted
for i in $(seq 1 25); do
  curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/actuator/health
done
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`application.yml`](../src/main/resources/application.yml) | `RequestRateLimiter` args reference `#{@userKeyResolver}` |
| [`CorsConfig.java`](../src/main/java/com/key/gateway/config/CorsConfig.java) | CORS — runs before rate limiter |
| [`SecurityConfig.md`](./SecurityConfig.md) | JWT auth — runs before rate limiter |
| [`build.gradle`](../build.gradle) | `spring-boot-starter-data-redis-reactive` dependency |
| [`MICROSERVICES_PATTERNS.md`](../../MICROSERVICES_PATTERNS.md) | API Gateway pattern documentation |

---

## See also

- [`SecurityConfig.md`](./SecurityConfig.md) — JWT validation and public/authenticated paths
- [`CorsConfig.md`](./CorsConfig.md) — CORS configuration at the gateway
- [`application.yml`](../src/main/resources/application.yml) — routes, rate limit values, Redis config
- [`MICROSERVICES_PATTERNS.md`](../../MICROSERVICES_PATTERNS.md) — gateway rate limiting pattern
- [`REDIS_NON_IMPLEMENTED_PLAN.md`](../../REDIS_NON_IMPLEMENTED_PLAN.md) — Redis rollout history

---

*Last updated: July 2026*
