# LoggingFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`LoggingFilter.java`](../src/main/java/com/key/gateway/filter/LoggingFilter.java)  
> **Type:** Global gateway filter (`@Component`)  
> **Order:** `Ordered.LOWEST_PRECEDENCE` — wraps the route chain; logs **after** full processing completes  
> **Level:** `INFO` via `@Slf4j`

---

## Overview

`LoggingFilter` records a **request/response log pair** for every request passing through the API Gateway. It logs the HTTP method, path, correlation ID on the way in, and the final HTTP status code on the way out — giving operators a simple audit trail at the edge without logging sensitive headers or bodies.

| Aspect | Detail |
|--------|--------|
| 📥 **Incoming log** | `CorrelationId`, `Method`, `Path` |
| 📤 **Outgoing log** | `CorrelationId`, `Status` |
| 🔗 **Depends on** | [`CorrelationIdFilter`](./CorrelationIdFilter.md) for `X-Correlation-Id` |
| 📍 **Scope** | All requests — public, authenticated, fallbacks |
| ⚡ **Pattern** | Reactive `chain.filter().then(...)` — response log runs after route completes |

> 💡 **Purpose:** Quick gateway access logs for debugging — *"Did the request reach the gateway? What path? What status came back?"* Pair with `traceId` in the log pattern for full distributed tracing.

---

## Log Output Format

### Incoming (before route)

```
INFO [api-gateway,abc123trace,def456span] Incoming Request - CorrelationId: f47ac10b-58cc-4372-a567-0e02b2c3d479, Method: POST, Path: /api/orders
```

### Outgoing (after route + downstream)

```
INFO [api-gateway,abc123trace,def456span] Outgoing Response - CorrelationId: f47ac10b-58cc-4372-a567-0e02b2c3d479, Status: 201
```

| Field | Source | Example |
|-------|--------|---------|
| `[api-gateway,...]` | `logging.pattern.level` in `application.yml` | Service name + Zipkin `traceId` / `spanId` |
| `CorrelationId` | `X-Correlation-Id` request header | UUID from [`CorrelationIdFilter`](./CorrelationIdFilter.md) |
| `Method` | `exchange.getRequest().getMethod()` | `GET`, `POST`, `PUT`, `DELETE` |
| `Path` | `exchange.getRequest().getPath()` | `/api/orders`, `/oauth2/token` |
| `Status` | `exchange.getResponse().getStatusCode()` | `200`, `401`, `429`, `503` |

---

## How It Works

```mermaid
sequenceDiagram
    participant C as Client
    participant CID as CorrelationIdFilter
    participant OTHER as Other filters<br/>(security, blacklist, etc.)
    participant LOG as LoggingFilter
    participant ROUTE as Gateway route
    participant SVC as Downstream service

    C->>CID: Request
    CID->>CID: Set X-Correlation-Id
    CID->>OTHER: Continue chain
    OTHER->>LOG: Request arrives
    LOG->>LOG: 📥 log.info Incoming Request
    LOG->>ROUTE: chain.filter(exchange)
    ROUTE->>SVC: Proxy request
    SVC-->>ROUTE: Response
    ROUTE-->>LOG: chain completes
    LOG->>LOG: 📤 log.info Outgoing Response
    LOG-->>C: Response
```

### Source logic

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
    String path = exchange.getRequest().getPath().value();
    String method = exchange.getRequest().getMethod().name();

    // 1. Log immediately on entry
    log.info("Incoming Request - CorrelationId: {}, Method: {}, Path: {}",
            correlationId, method, path);

    // 2. Continue chain; log response when complete
    return chain.filter(exchange).then(Mono.fromRunnable(() -> {
        int statusCode = exchange.getResponse().getStatusCode() != null
            ? exchange.getResponse().getStatusCode().value()
            : 0;
        log.info("Outgoing Response - CorrelationId: {}, Status: {}",
                correlationId, statusCode);
    }));
}
```

| Phase | When it runs | What is logged |
|-------|--------------|----------------|
| **Incoming** | Start of `filter()` | Method, path, correlation ID |
| **Outgoing** | `.then()` after `chain.filter()` completes | Status code, correlation ID |

> The outgoing log captures the **final** status — including errors from security (`401`), blacklist (`401`), rate limiter (`429`), circuit breaker (`503`), or downstream (`201`, `400`, etc.).

---

## Position in the Filter Pipeline

```mermaid
flowchart TB
    REQ["Request"] --> EARLY["Early filters<br/>CorrelationId, Strip, Blacklist, Security, AuthHeaders"]
    EARLY --> LOG_IN["📥 LoggingFilter<br/>Incoming log"]
    LOG_IN --> ROUTE["Route + downstream"]
    ROUTE --> LOG_OUT["📤 LoggingFilter<br/>Outgoing log"]
    LOG_OUT --> RESP["Response to client"]

    style LOG_IN fill:#e8f4fd,stroke:#2196F3
    style LOG_OUT fill:#e8f5e9,stroke:#4CAF50
```

| Order | Filter | Logging relevance |
|:-----:|--------|-------------------|
| FIRST | `CorrelationIdFilter` | Sets `X-Correlation-Id` **before** incoming log |
| `-200` … `-90` | Security, blacklist, auth headers | May change response status before outgoing log |
| default | `RequestRateLimiter` | May return `429` — logged as outgoing status |
| **LAST** | **`LoggingFilter`** | Incoming log → route → outgoing log |

`LOWEST_PRECEDENCE` (`Integer.MAX_VALUE`) places this filter **late** in the global filter chain so the incoming log reflects the final path/method after earlier mutations, and the outgoing log runs after the full route completes.

---

## Scenarios

| Scenario | Incoming log | Outgoing log |
|----------|--------------|--------------|
| ✅ `GET /api/inventory/products` (public) | `Method: GET, Path: /api/inventory/products` | `Status: 200` |
| ✅ `POST /api/orders` with valid JWT | `Method: POST, Path: /api/orders` | `Status: 201` |
| ❌ Protected path, no token | `Method: GET, Path: /api/orders` | `Status: 401` |
| ❌ Logged-out token (blacklisted) | Same path logged | `Status: 401` |
| ❌ Rate limit exceeded | Same path logged | `Status: 429` |
| ❌ Circuit breaker open | `Path: /api/users/...` | `Status: 503` (fallback) |
| `POST /oauth2/token` (login) | `Path: /oauth2/token` | `Status: 200` |
| `/fallback/order-service` | `Path: /fallback/order-service` | `Status: 503` |

---

## What Gets Logged vs What Does Not

| Logged | Not logged | Why |
|--------|------------|-----|
| Correlation ID | `Authorization` header | Avoid leaking JWTs |
| HTTP method | Request body | Size + PII risk |
| Request path | Response body | Size + PII risk |
| Response status | User ID / roles | Available elsewhere |
| *(via log pattern)* `traceId`, `spanId` | Request duration / latency | Not implemented in this filter |

> For latency analysis use Zipkin traces (`traceId` in log bracket) or add a dedicated metrics filter later.

---

## Log Pattern Integration

Gateway `application.yml`:

```yaml
logging:
  pattern:
    level: "%5p [${spring.application.name},%X{traceId},%X{spanId}]"
  level:
    com.key: DEBUG
    org.springframework.cloud.gateway: DEBUG
```

| ID in log bracket | Source | Use for |
|-------------------|--------|---------|
| `traceId` | Micrometer Tracing / Zipkin | Zipkin UI waterfall |
| `spanId` | Current span | Span-level detail |
| `CorrelationId` in message | `X-Correlation-Id` | Manual grep across gateway logs |

Example combined log line:

```
INFO [api-gateway,7f3a2b1c9d8e,span001] Incoming Request - CorrelationId: a1b2c3d4-..., Method: POST, Path: /api/orders
       ↑ service    ↑ traceId      ↑ spanId              ↑ application correlation ID
```

---

## Dependency on CorrelationIdFilter

```mermaid
flowchart LR
    CID["CorrelationIdFilter<br/>HIGHEST_PRECEDENCE"] --> LOG["LoggingFilter<br/>LOWEST_PRECEDENCE"]

    CID -->|"sets X-Correlation-Id"| HDR["Request header"]
    HDR --> LOG -->|"reads header"| OUT["CorrelationId in logs"]

    style CID fill:#e8f4fd,stroke:#2196F3
    style LOG fill:#f3e5f5,stroke:#9C27B0
```

| CorrelationIdFilter state | LoggingFilter sees |
|---------------------------|-------------------|
| Generated new UUID | `CorrelationId: f47ac10b-...` |
| Preserved client ID | `CorrelationId: debug-session-001` |
| Missing (filter broken) | `CorrelationId: null` |

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Generate correlation ID | [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) |
| Structured JSON logging | Plain text `log.info` only |
| Request/response body logging | Not implemented |
| Access logging to file/ELK | Container stdout — collected by K8s/Docker |
| Metrics (Prometheus counters) | `management.metrics` / actuator |
| Distributed tracing spans | Micrometer Tracing + Zipkin |
| Error stack traces | Downstream services + gateway error handlers |

---

## Operational Usage

### Find all logs for one request

```bash
# By correlation ID
kubectl logs deployment/api-gateway -n e-commerce | grep "a1b2c3d4-e5f6-7890"

# By path
kubectl logs deployment/api-gateway -n e-commerce | grep "Path: /api/orders"

# Errors only (4xx/5xx outgoing)
kubectl logs deployment/api-gateway -n e-commerce | grep "Outgoing Response" | grep -E "Status: [45]"
```

### Local development

```bash
# Trigger a request and watch gateway console
curl http://localhost:8080/api/inventory/products
# Expect two lines in gateway logs: Incoming + Outgoing Status: 200
```

---

## Security & Privacy

| Topic | Status | Notes |
|-------|--------|-------|
| JWT in logs | 🟢 Not logged | Only correlation ID + path |
| Password / body | 🟢 Not logged | |
| Path may contain IDs | 🟡 | e.g. `/api/orders/123` — acceptable for ops |
| `INFO` level volume | 🟡 | Every request = 2 log lines — tune level in prod if needed |
| PII in correlation ID | 🟢 | UUID only when server-generated |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `CorrelationId: null` | `CorrelationIdFilter` not running | Verify bean loaded; check filter order |
| Incoming log but no outgoing | Request hung / cancelled | Check downstream timeout (`response-timeout: 30s`) |
| `Status: 0` | Response status not set when log runs | Edge case — investigate gateway error path |
| No logs at all | Log level too high | Set `com.key: INFO` or `DEBUG` |
| Duplicate log pairs | Multiple gateway replicas | Normal — grep by correlation ID |

---

## Possible Enhancements (not implemented)

| Enhancement | Benefit |
|-------------|---------|
| Log `durationMs` | Latency visibility per request |
| Log routed service ID | e.g. `order-service` |
| Log client IP | Abuse investigation |
| Structured JSON (`logstash-logback-encoder`) | ELK/Splunk parsing |
| `DEBUG` body logging (dev only) | Request debugging |

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) | Supplies `X-Correlation-Id` for log messages |
| [`SecurityConfig.md`](./SecurityConfig.md) | May set `401` before outgoing log |
| [`JwtBlacklistFilter.md`](./JwtBlacklistFilter.md) | May set `401` for revoked tokens |
| [`GatewayConfig.md`](./GatewayConfig.md) | Rate limiter may set `429` |
| [`application.yml`](../src/main/resources/application.yml) | Log pattern with `traceId`/`spanId` |

---

## See also

- [`CorrelationIdFilter.md`](./CorrelationIdFilter.md) — generates the correlation ID this filter logs
- [`SecurityConfig.md`](./SecurityConfig.md) — gateway security pipeline
- [`TheRightDebuggingOrder.md`](../../TheRightDebuggingOrder.md) — debugging workflow with logs
- [`Debug_patterns.md`](../../Debug_patterns.md) — `traceId` / `spanId` patterns

---

*Last updated: July 2026*
