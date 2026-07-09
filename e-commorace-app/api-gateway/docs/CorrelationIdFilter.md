# CorrelationIdFilter

> **Package:** `com.key.gateway.filter`  
> **Source:** [`CorrelationIdFilter.java`](../src/main/java/com/key/gateway/filter/CorrelationIdFilter.java)  
> **Type:** Global gateway filter (`@Component`)  
> **Order:** `Ordered.HIGHEST_PRECEDENCE` — runs **first** among gateway global filters  
> **Header:** `X-Correlation-Id`

---

## Overview

`CorrelationIdFilter` assigns a **unique correlation ID** to every request entering the API Gateway. The ID is attached as the `X-Correlation-Id` header and forwarded to downstream services, making it possible to tie together logs across the gateway and microservices for a single user action.

| Aspect | Detail |
|--------|--------|
| 🎯 **Header** | `X-Correlation-Id` |
| 🆕 **Generated** | `UUID.randomUUID()` when header absent or empty |
| ♻️ **Preserved** | Reuses client-supplied ID if already present |
| 📍 **Scope** | All requests — public and authenticated |
| 🔗 **Companion** | [`LoggingFilter.md`](./LoggingFilter.md) logs this ID on every request/response |

> 💡 **Purpose:** When a user clicks "Place Order," one correlation ID flows through gateway → order-service → payment-service → inventory-service so you can grep all logs for that single checkout attempt.

---

## How It Works

```mermaid
flowchart TB
    REQ["Incoming request"]

    REQ --> CHECK{"X-Correlation-Id<br/>present?"}

    CHECK -->|No / empty| GEN["Generate UUID<br/>e.g. a1b2c3d4-e5f6-..."]
    CHECK -->|Yes| KEEP["Reuse existing ID"]

    GEN --> ADD["Set X-Correlation-Id on request"]
    KEEP --> ADD
    ADD --> FWD["Continue filter chain<br/>→ downstream services"]

    style GEN fill:#e8f4fd,stroke:#2196F3
    style KEEP fill:#e8f5e9,stroke:#4CAF50
    style ADD fill:#fff3e0,stroke:#FF9800,stroke-width:2px
```

### Source logic

```java
private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

String correlationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);

if (correlationId == null || correlationId.isEmpty()) {
    correlationId = UUID.randomUUID().toString();
} else {
    // preserve client/trace tooling supplied ID
}

ServerWebExchange modifiedExchange = exchange.mutate()
    .request(exchange.getRequest().mutate()
        .header(CORRELATION_ID_HEADER, correlationId)
        .build())
    .build();

return chain.filter(modifiedExchange);
```

---

## Position in the Filter Pipeline

Runs at **`HIGHEST_PRECEDENCE`** so every downstream filter and service sees a guaranteed correlation ID.

```mermaid
flowchart LR
    REQ["Request"] --> CID["🔗 CorrelationIdFilter<br/><i>FIRST — HIGHEST_PRECEDENCE</i>"]
    CID --> STRIP["StripSpoofedHeadersFilter<br/>-200"]
    STRIP --> BL["JwtBlacklistFilter<br/>-100"]
    BL --> SEC["SecurityWebFilterChain<br/>JWT"]
    SEC --> PROP["AuthHeaderPropagationFilter<br/>-90"]
    PROP --> RL["RequestRateLimiter"]
    RL --> LOG["LoggingFilter<br/><i>LAST — logs correlation ID</i>"]
    LOG --> SVC["Downstream microservice"]

    style CID fill:#e8f4fd,stroke:#2196F3,stroke-width:3px
    style LOG fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
```

| Order | Filter | Why correlation ID matters here |
|:-----:|--------|--------------------------------|
| **FIRST** | **`CorrelationIdFilter`** | **Sets ID before anything else runs** |
| `-200` | [`StripSpoofedHeadersFilter`](./StripSpoofedHeadersFilter.md) | Identity headers stripped; correlation ID untouched |
| `-100` | [`JwtBlacklistFilter`](./JwtBlacklistFilter.md) | Can log rejected `jti` alongside correlation ID |
| security | `SecurityConfig` | Auth failures traceable by correlation ID |
| `-90` | `AuthHeaderPropagationFilter` | User identity + correlation ID both forwarded |
| **LAST** | `LoggingFilter` | Reads `X-Correlation-Id` for request/response logs |

---

## `X-Correlation-Id` vs Zipkin `traceId` / `spanId`

This project uses **two complementary tracing mechanisms**:

| Mechanism | ID | Set by | Used for |
|-----------|-----|--------|----------|
| **Application correlation** | `X-Correlation-Id` | `CorrelationIdFilter` | Custom log grep, support tickets, manual debugging |
| **Distributed tracing** | `traceId` + `spanId` | Micrometer Tracing / Zipkin | Zipkin UI waterfall, automatic span propagation |

```yaml
# application.yml — all services
logging:
  pattern:
    level: "%5p [${spring.application.name},%X{traceId},%X{spanId}]"
```

Example log line:

```
INFO [api-gateway,abc123trace,span456] Incoming Request - CorrelationId: f47ac10b-..., Method: POST, Path: /api/orders
```

| ID | Same across services? | Where to search |
|----|:---------------------:|-----------------|
| `X-Correlation-Id` | ✅ If propagated in headers | `grep X-Correlation-Id` / gateway `LoggingFilter` output |
| `traceId` | ✅ Via Micrometer propagation | Zipkin UI, `%X{traceId}` in logs |

> They may differ in value — use `traceId` for Zipkin traces and `X-Correlation-Id` for application-level correlation in gateway logs.

---

## End-to-End Flow

```mermaid
sequenceDiagram
    participant C as Client / Frontend
    participant CID as CorrelationIdFilter
    participant LOG as LoggingFilter
    participant GW as Gateway route
    participant OS as order-service
    participant PS as payment-service

    C->>CID: POST /api/orders
    CID->>CID: Set X-Correlation-Id: uuid-1234
    CID->>LOG: Continue chain
    LOG->>LOG: Log Incoming CorrelationId: uuid-1234
    LOG->>GW: Proxy request
    GW->>OS: POST /api/orders<br/>X-Correlation-Id: uuid-1234
    OS->>PS: Feign call<br/>(traceId via Micrometer)
    PS-->>OS: Response
    OS-->>GW: 201 Created
    GW->>LOG: Response
    LOG->>LOG: Log Outgoing CorrelationId: uuid-1234, Status: 201
    LOG-->>C: 201 Created
```

---

## Scenarios

| Scenario | `X-Correlation-Id` behavior |
|----------|----------------------------|
| ✅ Normal browser/API request (no header) | Gateway generates new UUID |
| ✅ Client sends `X-Correlation-Id: my-trace-42` | Gateway **preserves** `my-trace-42` |
| ✅ Client sends empty `X-Correlation-Id: ""` | Gateway generates new UUID |
| ✅ Public path `GET /api/inventory/products` | Correlation ID still added |
| ✅ Authenticated `POST /api/orders` | Correlation ID added + forwarded |
| ✅ `POST /oauth2/token` (login) | Correlation ID added |
| ♻️ Retry from same client with same header | Same correlation ID on retry — useful for dedup debugging |

---

## Integration with LoggingFilter

[`LoggingFilter`](./LoggingFilter.md) depends on this filter running first:

```java
// LoggingFilter — reads header set by CorrelationIdFilter
String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
log.info("Incoming Request - CorrelationId: {}, Method: {}, Path: {}", correlationId, method, path);
// ...
log.info("Outgoing Response - CorrelationId: {}, Status: {}", correlationId, statusCode);
```

| Log event | Fields logged |
|-----------|---------------|
| Incoming | `CorrelationId`, `Method`, `Path` |
| Outgoing | `CorrelationId`, `Status` |

Without `CorrelationIdFilter` running first, `LoggingFilter` would log `CorrelationId: null` for requests that did not supply the header.

---

## Downstream Propagation

The gateway adds `X-Correlation-Id` to the **outbound proxied request**. Downstream services receive it automatically when called through the gateway.

| Service | Receives header? | Reads in Java code? |
|---------|:----------------:|:-------------------:|
| user-service | ✅ Via gateway proxy | Not yet — available for future use |
| order-service | ✅ | Not yet |
| payment-service | ✅ | Not yet |
| All `/api/**` routes | ✅ | Header present in HTTP request |

Services can adopt it later:

```java
@GetMapping("/api/orders/{id}")
public Order getOrder(
        @PathVariable Long id,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
    log.info("Processing order {} correlationId={}", id, correlationId);
    // ...
}
```

---

## Debugging Workflow

From [`TheRightDebuggingOrder.md`](../../TheRightDebuggingOrder.md) and [`Debug_patterns.md`](../../Debug_patterns.md):

```mermaid
flowchart TB
    FAIL["Request failed"]

    FAIL --> S1["1. Find correlation ID in gateway logs<br/><i>LoggingFilter output</i>"]
    S1 --> S2["2. Grep same ID across service logs"]
    S2 --> S3["3. Copy traceId from log line<br/><i>%X{traceId}</i>"]
    S3 --> S4["4. Search Zipkin by traceId<br/><i>full span waterfall</i>"]

    style S1 fill:#e8f4fd,stroke:#2196F3
    style S4 fill:#f3e5f5,stroke:#9C27B0
```

### Quick grep example

```bash
# Find gateway logs for a failed checkout
kubectl logs deployment/api-gateway -n e-commerce | grep "a1b2c3d4-e5f6-7890"

# Follow traceId in Zipkin (from log bracket [api-gateway,TRACE_ID,spanId])
# Zipkin UI → Search → traceId=TRACE_ID
```

---

## What This Filter Does NOT Do

| Responsibility | Handled by |
|----------------|------------|
| Generate Zipkin `traceId` / `spanId` | Micrometer Tracing + Zipkin exporter |
| Log requests/responses | [`LoggingFilter.md`](./LoggingFilter.md) |
| Validate correlation ID format | Accepts any non-empty string from client |
| Store correlation IDs | Stateless — ID lives in request headers only |
| Propagate across async messaging (Kafka) | Not implemented — HTTP headers only |
| Authentication / authorization | [`SecurityConfig.md`](./SecurityConfig.md) |

---

## Filter Order Note

```java
@Override
public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;  // Integer.MIN_VALUE — runs first
}
```

In Spring's `Ordered` interface, **lower values run earlier**. `HIGHEST_PRECEDENCE` ensures the correlation ID exists before security, auth propagation, rate limiting, and logging filters execute.

| Order constant | Value | Runs |
|----------------|-------|------|
| `HIGHEST_PRECEDENCE` | `Integer.MIN_VALUE` | **First** |
| `LOWEST_PRECEDENCE` | `Integer.MAX_VALUE` | **Last** |

---

## Security Considerations

| Topic | Status | Notes |
|-------|--------|-------|
| Client-supplied correlation ID | 🟢 Accepted | Useful for support teams passing ID from frontend |
| ID injection / abuse | 🟢 Low risk | Opaque string — no security decisions based on it |
| PII in correlation ID | 🟢 | UUIDs only when generated server-side |
| Header forwarded downstream | 🟢 | Helps ops — not used for auth |

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `CorrelationId: null` in gateway logs | `CorrelationIdFilter` not loaded or order wrong | Verify `@Component` scan; order must be `HIGHEST_PRECEDENCE` |
| Different ID in gateway vs downstream | Downstream not receiving header | Confirm request goes through gateway, not direct to service |
| Same ID for unrelated requests | Client reusing header incorrectly | Client should generate new ID per user action or omit header |
| Can't find logs across services | Only gateway logs correlation ID today | Use `traceId` from log pattern for cross-service Zipkin/search |

### Verify correlation ID

```bash
curl -v http://localhost:8080/api/inventory/products 2>&1 | grep -i x-correlation
# Response may echo header depending on downstream; check gateway logs:

# Or send your own:
curl -H "X-Correlation-Id: debug-session-001" \
  http://localhost:8080/api/inventory/products
# Gateway logs should show: CorrelationId: debug-session-001
```

---

## Related configuration

| Class / file | Relationship |
|--------------|--------------|
| [`LoggingFilter.md`](./LoggingFilter.md) | Logs `X-Correlation-Id` on request/response |
| [`SecurityConfig.md`](./SecurityConfig.md) | Runs after correlation ID is set |
| [`application.yml`](../src/main/resources/application.yml) | Zipkin endpoint + `traceId`/`spanId` log pattern |
| [`TheRightDebuggingOrder.md`](../../TheRightDebuggingOrder.md) | Step-by-step debugging with traceId |
| [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](../../OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) | Full observability stack |

---

## See also

- [`LoggingFilter.md`](./LoggingFilter.md) — request/response logging using correlation ID
- [`SecurityConfig.md`](./SecurityConfig.md) — gateway security filter pipeline
- [`AuthHeaderPropagationFilter.md`](./AuthHeaderPropagationFilter.md) — identity header propagation
- [`Debug_patterns.md`](../../Debug_patterns.md) — traceId/spanId debugging patterns

---

*Last updated: July 2026*
