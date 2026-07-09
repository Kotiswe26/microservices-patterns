# The Right Debugging Order — Microservices Failure Investigation

> **Goal:** When something fails across distributed services, follow this exact order.
> This prevents wasting time checking the wrong service or the wrong layer.
> Works for any failure: 4xx, 5xx, wrong data, timeout, missing event, cache issue.

---

## Table of Contents

1. [The Core Problem](#the-core-problem)
2. [The 8-Step Debugging Order](#the-8-step-debugging-order)
3. [Step 1 — Read the HTTP Response Code](#step-1--read-the-http-response-code)
4. [Step 2 — Use traceId to Follow the Request](#step-2--use-traceid-to-follow-the-request)
5. [Step 3 — Kubectl Commands for Live Debugging](#step-3--kubectl-commands-for-live-debugging)
6. [Step 4 — Circuit Breaker State (Resilience4j)](#step-4--circuit-breaker-state-resilience4j)
7. [Step 5 — Database Check](#step-5--database-check)
8. [Step 6 — Kafka Check](#step-6--kafka-check)
9. [Step 7 — Redis Check](#step-7--redis-check)
10. [Step 8 — Zipkin Visual Trace](#step-8--zipkin-visual-trace)
11. [Decision Tree — Which Step for Which Error](#decision-tree--which-step-for-which-error)
12. [Quick Reference Card](#quick-reference-card)

---

## The Core Problem

When a failure happens in microservices, you don't immediately know which service failed because:

- A single request passes through **Gateway → Service A → Service B → Database/Kafka/Redis**
- The error can come from any layer in that chain
- Logs are spread across multiple pods running independently
- Services may fail silently (Kafka consumer crashes, circuit breaker opens)

**Without a systematic approach you waste time checking the wrong place.**

```mermaid
flowchart LR
    C["Client\nPostman"] --> GW["API Gateway\n:8080"]
    GW --> S1["order-service\n:8083"]
    S1 --> S2["inventory-service\n:8086\n(via Feign)"]
    S1 --> DB1[("order MySQL")]
    S1 --> K["Kafka\norder-events"]
    K --> S3["payment-service\n(consumer)"]
    S3 --> DB2[("payment MySQL")]
    S1 --> R["Redis\norder-cache"]

    style C fill:#f5f5f5
    style GW fill:#ffe0b2
    style S1 fill:#e3f2fd
    style S2 fill:#e3f2fd
    style S3 fill:#e3f2fd
```

**Any node in this diagram can be the failure point.**

---

## The 8-Step Debugging Order

```mermaid
flowchart TD
    S1["Step 1\nRead HTTP response code\n(what type of failure?)"]
    S2["Step 2\nGet traceId\n(follow the request across all services)"]
    S3["Step 3\nKubectl — pod status + logs\n(is the service running? what did it log?)"]
    S4["Step 4\nCircuit Breaker state\n(is it OPEN? why did it open?)"]
    S5["Step 5\nDatabase check\n(did data get saved?)"]
    S6["Step 6\nKafka check\n(was the event published? was it consumed?)"]
    S7["Step 7\nRedis check\n(is stale cached data being returned?)"]
    S8["Step 8\nZipkin\n(visual full-trace when available)"]

    S1 --> S2 --> S3 --> S4 --> S5 --> S6 --> S7 --> S8
```

> You will find the failure in most cases by Step 3 or 4.
> Steps 5–8 are for subtler issues — wrong data, missing events, stale cache.

---

## Step 1 — Read the HTTP Response Code

The response code narrows down the failure category immediately.

| Code | Meaning | Where to look first |
|------|---------|---------------------|
| `401 Unauthorized` | JWT missing, expired, or invalid signature | Gateway `SecurityConfig`, token expiry, `issuer-uri` mismatch |
| `403 Forbidden` | JWT valid but role insufficient | `@PreAuthorize` expression on the controller method |
| `404 Not Found` | Wrong URL OR entity does not exist in DB | Gateway route config, controller `@RequestMapping`, DB query |
| `429 Too Many Requests` | Rate limiter triggered | Redis rate limiter bucket in `api-gateway` |
| `500 Internal Server Error` | Unhandled exception in service code | Service logs — find the stack trace |
| `503 Service Unavailable` | Circuit breaker is OPEN | Resilience4j state via `/actuator/health` |
| `504 Gateway Timeout` | Service exceeded `TimeLimiter` duration | Service is slow — check DB query time, Feign call timeout |

### For 401 — quick checks

```bash
# Decode your JWT at jwt.io and verify:
# 1. "iss" matches "http://auth-service:8090"
# 2. "exp" is in the future (not expired)
# 3. "roles" contains the expected role

# Get a fresh token
curl -X POST http://localhost:8080/oauth2/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password&username=testuser&password=pass&client_id=ecommerce-client&client_secret=secret"
```

### For 403 — check the @PreAuthorize expression

```bash
# Decode the JWT and check the "roles" claim
# Then compare with the @PreAuthorize on the endpoint
# Example: endpoint requires hasRole('ADMIN') but token has ROLE_CUSTOMER → 403
```

---

## Step 2 — Use traceId to Follow the Request

This is **the single most powerful debugging tool** in this project.

Every service logs the `traceId` and `spanId` on every log line (configured in all `application.yml`):

```
2026-05-22 21:00:01 INFO [order-service,7f3a9b1c2d4e5f6a,1a2b3c4d] OrderService - Creating order for user 5
                                          ↑ traceId           ↑ spanId
```

**The `traceId` is identical across all services for the same incoming request.**
This means you can grep every service's logs for one traceId and reconstruct the full call chain.

### How to get the traceId

**Option A** — from the response header (if configured):
```
X-Trace-Id: 7f3a9b1c2d4e5f6a
```

**Option B** — from the gateway logs (first service that sees the request):
```bash
kubectl logs deployment/api-gateway -n e-commerce | tail -100 | grep "POST /api/orders"
# Copy the traceId from the log line
```

### Follow the traceId across all services

```bash
TRACE_ID="7f3a9b1c2d4e5f6a"

kubectl logs deployment/api-gateway       -n e-commerce | grep $TRACE_ID
kubectl logs deployment/order-service     -n e-commerce | grep $TRACE_ID
kubectl logs deployment/inventory-service -n e-commerce | grep $TRACE_ID
kubectl logs deployment/payment-service   -n e-commerce | grep $TRACE_ID
kubectl logs deployment/invoice-service   -n e-commerce | grep $TRACE_ID
kubectl logs deployment/delivery-service  -n e-commerce | grep $TRACE_ID
```

**The last service that logs the traceId (before the logs stop) is where the failure occurred.**

### Why traceId works

```mermaid
sequenceDiagram
    participant GW as API Gateway
    participant OS as order-service
    participant IS as inventory-service

    Note over GW: traceId = abc123 generated
    GW->>OS: forward request [traceId=abc123]
    Note over OS: logs: [order-service,abc123,...] Creating order
    OS->>IS: Feign call [traceId=abc123 propagated]
    Note over IS: logs: [inventory-service,abc123,...] ERROR — insufficient stock
    IS-->>OS: 400 Bad Request
    OS-->>GW: 400
    GW-->>Client: 400

    Note over GW,IS: Grep "abc123" → shows all 3 logs in order
    Note over IS: Last service to log = inventory-service = root cause
```

---

## Step 3 — Kubectl Commands for Live Debugging

### Check pod health first

```bash
# See all pods — are they Running or CrashLoopBackOff?
kubectl get pods -n e-commerce

# Example output:
# NAME                              READY   STATUS             RESTARTS
# order-service-7d9f8b-xk2p9       1/1     Running            0         ← healthy
# payment-service-5c6d7e-lm3q1     0/1     CrashLoopBackOff   5         ← crashing
# inventory-service-3a4b5c-np4r2   1/1     Running            0         ← healthy
```

### Stream live logs

```bash
# Follow logs in real time (good while reproducing the issue)
kubectl logs -f deployment/order-service -n e-commerce

# Last 200 lines
kubectl logs deployment/order-service -n e-commerce --tail=200

# Logs from a previous crashed pod
kubectl logs deployment/payment-service -n e-commerce --previous
```

### Why did the pod crash or fail to start?

```bash
# Shows events, resource limits, image pull errors, OOMKilled
kubectl describe pod <pod-name> -n e-commerce

# Common issues shown here:
# OOMKilled        → pod ran out of memory → increase memory limit in deployment yaml
# CrashLoopBackOff → service throwing exception on startup → check logs --previous
# ImagePullBackOff → wrong image name or not built → rebuild and load into minikube
# Pending          → insufficient cluster resources → check node capacity
```

### Check recent cluster events

```bash
# Shows all events across all pods, sorted by time
kubectl get events -n e-commerce --sort-by='.lastTimestamp'

# Filter for warnings only
kubectl get events -n e-commerce --field-selector type=Warning
```

---

## Step 4 — Circuit Breaker State (Resilience4j)

When you get `503 Service Unavailable`, the circuit breaker is OPEN.
This means the service was failing repeatedly and Resilience4j stopped forwarding requests to protect the system.

### Check circuit breaker state

```bash
# Port-forward to the service
kubectl port-forward deployment/order-service 8083:8083 -n e-commerce

# Check health — shows circuit breaker state
curl http://localhost:8083/actuator/health | python -m json.tool
```

Response:
```json
{
  "status": "DOWN",
  "components": {
    "circuitBreakers": {
      "status": "DOWN",
      "details": {
        "order-service": {
          "status": "CIRCUIT_OPEN",
          "details": {
            "failureRate": "60.0%",
            "slowCallRate": "0.0%",
            "bufferedCalls": 10,
            "failedCalls": 6,
            "state": "OPEN"
          }
        }
      }
    }
  }
}
```

### What to do when circuit is OPEN

| Circuit state | Meaning | Action |
|--------------|---------|--------|
| `CLOSED` | Normal — all calls go through | No action |
| `OPEN` | Failing — all calls blocked, fallback returned | Fix the root cause (DB down? Feign timeout?) |
| `HALF_OPEN` | Testing — some calls let through to check recovery | Wait and watch |

The circuit opens when failure rate exceeds `failure-rate-threshold: 50` (configured in `application.yml`).

**Find the root cause by checking logs BEFORE the circuit opened** — the first failures are logged with stack traces.

```bash
kubectl logs deployment/order-service -n e-commerce | grep -i "exception\|error\|failed" | head -20
```

---

## Step 5 — Database Check

Use when: you got a 200 OK (or no error) but the data is wrong or missing.

```bash
# Port-forward MySQL
kubectl port-forward deployment/mysql 3306:3306 -n e-commerce

# Connect
mysql -h 127.0.0.1 -u root -proot
```

### Useful queries per service

```sql
-- Did the order get saved?
USE order_service;
SELECT id, order_number, user_id, status, total_amount, created_at
FROM orders ORDER BY created_at DESC LIMIT 10;

-- Check order items
SELECT oi.*, o.order_number FROM order_items oi
JOIN orders o ON oi.order_id = o.id
ORDER BY oi.id DESC LIMIT 10;

-- Did payment get created?
USE payment_service;
SELECT id, order_id, user_id, status, amount, created_at
FROM payments ORDER BY created_at DESC LIMIT 10;

-- Did invoice get created?
USE invoice_service;
SELECT id, order_id, user_id, status, amount, created_at
FROM invoices ORDER BY created_at DESC LIMIT 10;

-- Did delivery get created?
USE delivery_service;
SELECT id, order_id, user_id, status, tracking_number, created_at
FROM deliveries ORDER BY created_at DESC LIMIT 10;

-- Is stock correct?
USE inventory_service;
SELECT id, sku, name, total_quantity, available_quantity, reserved_quantity, status
FROM products ORDER BY id;

-- Is password BCrypt encoded?
USE user_service;
SELECT id, username, email, LEFT(password, 10) as password_prefix FROM users;
-- Should start with $2a$ (BCrypt prefix)
```

### What the DB tells you

| DB state | Conclusion |
|----------|-----------|
| Order saved, payment missing | order-service worked; payment failure — check payment-service logs |
| Order NOT saved | order-service failed before the DB write — check order-service logs |
| Payment FAILED status | payment gateway returned failure — expected; check `PAYMENT_FAILED` Kafka event |
| Stock not decremented | inventory-service `reserveStock` was never called — Feign call failed or consumer missing |

---

## Step 6 — Kafka Check

Use when: a service published an event but the downstream service did not react.

```bash
# Get the Kafka pod name
kubectl get pods -n e-commerce | grep kafka

# Shell into Kafka pod
kubectl exec -it <kafka-pod-name> -n e-commerce -- bash
```

### List all topics

```bash
kafka-topics --bootstrap-server localhost:9092 --list
# Expected:
# cart-events
# delivery-events
# inventory-events
# invoice-events
# order-events
# payment-events
# user-events
```

### Read all messages from a topic

```bash
# Read all messages from the beginning
kafka-console-consumer \
  --bootstrap-server localhost:9092 \
  --topic order-events \
  --from-beginning

# Read only new messages (watch in real time while reproducing)
kafka-console-consumer \
  --bootstrap-server localhost:9092 \
  --topic order-events
```

### Check consumer group lag

```bash
# Is the consumer keeping up? Is it falling behind?
kafka-consumer-groups \
  --bootstrap-server localhost:9092 \
  --describe \
  --group payment-service-group
```

Output:
```
TOPIC         PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
order-events  0          5               5               0    ← fully caught up
order-events  0          2               5               3    ← consumer is 3 messages behind
```

### What Kafka tells you

| Kafka state | Conclusion |
|-------------|-----------|
| Event IS in topic, consumer group LAG = 0 | Consumer processed it — failure is in consumer logic, check consumer logs |
| Event IS in topic, consumer group LAG > 0 | Consumer is not running or stuck — check consumer pod |
| Event IS NOT in topic | Producer never published — failure is in the producing service before `kafkaTemplate.send()` |
| Topic does not exist | Service never started or never published — check service logs |

---

## Step 7 — Redis Check

Use when: data looks correct in the DB but the API returns stale/wrong data, or caching is suspected.

```bash
# Shell into Redis pod
kubectl exec -it <redis-pod-name> -n e-commerce -- redis-cli
```

### Useful Redis commands

```bash
# List all cached keys
KEYS *

# Get a specific cached value
GET "order-cache::5"
GET "user-cache::1"
GET "inventory-cache::10"
GET "inventory-cache::all-products"

# Check TTL remaining (seconds)
TTL "order-cache::5"
# -1 = no TTL (never expires)
# -2 = key does not exist
# 247 = expires in 247 seconds

# Manually evict a key (force fresh DB read on next request)
DEL "order-cache::5"

# Evict all keys (use carefully — flushes everything)
FLUSHDB

# Watch live commands (see what is being read/written in real time)
MONITOR
```

### What Redis tells you

| Redis state | Conclusion |
|-------------|-----------|
| Key exists with old data | `@CacheEvict` was missed on a write operation — cache not invalidated |
| Key does not exist | Cache miss — next request will go to DB (normal after eviction or TTL expiry) |
| Key exists with `TTL = -1` | No TTL configured — add `spring.cache.redis.time-to-live` to `application.yml` |
| `cart-cache::{userId}` missing even after GET | `@Cacheable` not on `getCartByUserId` (known gap) |
| JWT blacklist key exists | Token was revoked — if user still logged in, investigate blacklist filter |

---

## Step 8 — Zipkin Visual Trace

Use when: you want to see the full end-to-end request path visually with timing per service.
Available after Zipkin is deployed (see `OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`).

```bash
# Port-forward Zipkin UI
kubectl port-forward deployment/zipkin 9411:9411 -n e-commerce

# Open in browser
http://localhost:9411
```

### What Zipkin shows

```
Trace for traceId: 7f3a9b1c2d4e5f6a

api-gateway          |████ 2ms
  order-service      |     ████████████ 45ms
    inventory-service|              ████████████████████ ERROR 10002ms  ← slow + failed
```

- Width = time spent in that service
- Red/error highlight = which service threw the error
- Nested = which service called which

### Why Zipkin is the fastest debugging tool (when working)

Instead of grep-ing logs across 7 pods, you open one browser tab and see:
- Which service failed (highlighted in red)
- Exactly how long each service took
- The full call chain in the correct order
- The error message attached to the failing span

---

## Decision Tree — Which Step for Which Error

```mermaid
flowchart TD
    E["Got an error or wrong result"]

    E --> Q1{What is the HTTP code?}

    Q1 -- "401" --> A1["JWT problem\nCheck: token expiry, issuer-uri mismatch\nFix: get fresh token from auth-service"]
    Q1 -- "403" --> A2["Role problem\nCheck: @PreAuthorize expression\nCheck: roles claim in JWT at jwt.io"]
    Q1 -- "404" --> A3["URL or entity missing\nCheck: gateway route config\nCheck: DB — does entity exist?"]
    Q1 -- "429" --> A4["Rate limit hit\nCheck: Redis token bucket keys\nFix: wait 1 second or increase replenishRate"]
    Q1 -- "503" --> A5["Circuit breaker OPEN\nCheck: actuator/health on service\nFind root cause in logs before circuit opened"]
    Q1 -- "504/timeout" --> A6["TimeLimiter hit\nService is too slow\nCheck: DB query time, Redis miss rate, Feign timeout"]
    Q1 -- "500" --> A7["Unhandled exception\nGet traceId → grep all service logs\nFind stack trace"]
    Q1 -- "200 but wrong data" --> A8["Data issue\nCheck Redis cache — DEL the key, retry\nCheck DB — is source data correct?"]
    Q1 -- "200 but no downstream effect" --> A9["Kafka issue\nCheck if event was published to topic\nCheck consumer group lag\nCheck consumer pod logs"]
```

---

## Quick Reference Card

```bash
# ─── PODS ────────────────────────────────────────────────────────────────────
kubectl get pods -n e-commerce
kubectl logs -f deployment/<service-name> -n e-commerce
kubectl logs deployment/<service-name> -n e-commerce --previous
kubectl describe pod <pod-name> -n e-commerce
kubectl get events -n e-commerce --sort-by='.lastTimestamp'

# ─── TRACE ID ─────────────────────────────────────────────────────────────────
kubectl logs deployment/api-gateway -n e-commerce | grep <traceId>
kubectl logs deployment/order-service -n e-commerce | grep <traceId>
# (repeat for each service)

# ─── CIRCUIT BREAKER ──────────────────────────────────────────────────────────
kubectl port-forward deployment/<service-name> <port>:<port> -n e-commerce
curl http://localhost:<port>/actuator/health

# ─── DATABASE ─────────────────────────────────────────────────────────────────
kubectl port-forward deployment/mysql 3306:3306 -n e-commerce
mysql -h 127.0.0.1 -u root -proot

# ─── KAFKA ────────────────────────────────────────────────────────────────────
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-console-consumer --bootstrap-server localhost:9092 --topic order-events --from-beginning
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-consumer-groups --bootstrap-server localhost:9092 --describe --group payment-service-group

# ─── REDIS ────────────────────────────────────────────────────────────────────
kubectl exec -it <redis-pod> -n e-commerce -- redis-cli
KEYS *
GET "order-cache::5"
TTL "order-cache::5"
DEL "order-cache::5"
MONITOR

# ─── ZIPKIN ───────────────────────────────────────────────────────────────────
kubectl port-forward deployment/zipkin 9411:9411 -n e-commerce
# Open: http://localhost:9411
```

---

## Related Documents

| Document | How it helps with debugging |
|----------|-----------------------------|
| `Debug_patterns.md` | Detailed patterns including remote debugger (JDWP), port-forward, breakpoints |
| `REDIS_IMPLEMENTATION.md` | All Redis keys, what is cached where, how to verify |
| `KAFKA_IMPLEMENTATION.md` | All topics, which service produces/consumes, how to verify |
| `OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md` | Grafana dashboards, Prometheus metrics, Zipkin setup |
| `REAL_ECOMMERCE_ARCHITECTURE.md` | Full service call chain — helps identify what calls what |

---

*The golden rule: get the `traceId` first. Everything else follows from it.*
