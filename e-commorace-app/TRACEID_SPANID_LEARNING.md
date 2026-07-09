# TraceId, SpanId and Zipkin — Complete Learning Guide

> **Purpose:** This is a personal learning document explaining what traceId and spanId are,
> why they exist, every configuration entry we added, and exactly when and where to use them.
> Read this top to bottom once — you will understand distributed tracing completely.

---

## Table of Contents

1. [The Problem Distributed Tracing Solves](#1-the-problem-distributed-tracing-solves)
2. [What is a TraceId](#2-what-is-a-traceid)
3. [What is a SpanId](#3-what-is-a-spanid)
4. [TraceId vs SpanId — Visual Explanation](#4-traceid-vs-spanid--visual-explanation)
5. [How It Works in This Project](#5-how-it-works-in-this-project)
6. [Every Configuration Entry We Added — Purpose Explained](#6-every-configuration-entry-we-added--purpose-explained)
7. [The Libraries Explained](#7-the-libraries-explained)
8. [Step-by-Step: What Happens When a Request Comes In](#8-step-by-step-what-happens-when-a-request-comes-in)
9. [How to Use TraceId for Debugging](#9-how-to-use-traceid-for-debugging)
10. [Zipkin UI — What to Look For](#10-zipkin-ui--what-to-look-for)
11. [When and Where to Utilize](#11-when-and-where-to-utilize)
12. [Common Questions](#12-common-questions)

---

## 1. The Problem Distributed Tracing Solves

In a monolith application, when something fails you look at **one log file**. Easy.

In microservices, one user action touches many services:

```
User clicks "Place Order"
  → api-gateway
    → order-service
      → inventory-service  (check stock)
      → MySQL (save order)
      → Kafka (publish event)
        → payment-service (consume event)
          → MySQL (save payment)
```

If this fails, you get an error. **But which service failed?**

- Each service has its own log file
- Logs are in different pods
- Timestamps may be slightly different across pods
- You cannot tell which log belongs to which request

**Distributed tracing solves this** by giving every request a unique ID (`traceId`) that flows through every service. Now you can grep all logs with that one ID and see the full story.

---

## 2. What is a TraceId

A `traceId` is a **unique identifier for one end-to-end request** across all services.

```
User calls POST /api/orders
→ traceId = 7f3a9b1c2d4e5f6a  (generated at the gateway)
→ This SAME traceId is passed to every service this request touches
→ Every log line in every service includes this traceId
```

**Key properties:**
- Generated once — at the first entry point (API Gateway)
- Stays the same across ALL services for that request
- Is a UUID (16 hex characters) — unique per request
- Passed via HTTP header `X-B3-TraceId` between services automatically

---

## 3. What is a SpanId

A `spanId` is a **unique identifier for one operation within a trace**.

Each service creates its own span. Think of it as:
- `traceId` = the full journey
- `spanId` = one leg of the journey

```
traceId = 7f3a9b1c2d4e5f6a  (same for all)

api-gateway    spanId = 1a2b3c4d  (gateway processing)
  order-service  spanId = 2b3c4d5e  (order creation)
    inventory    spanId = 3c4d5e6f  (stock check)
    MySQL        spanId = 4d5e6f7a  (DB write)
```

**Key properties:**
- A new spanId is created for each service hop
- Multiple spans share the same traceId
- SpanId tells you which specific service/operation did what

---

## 4. TraceId vs SpanId — Visual Explanation

```mermaid
flowchart LR
    subgraph Trace["One Trace = traceId: 7f3a9b1c"]
        GW["api-gateway\nspanId: 1a2b\nDuration: 2ms"]
        OS["order-service\nspanId: 2b3c\nDuration: 45ms"]
        IS["inventory-service\nspanId: 3c4d\nDuration: 12ms"]
        PS["payment-service\nspanId: 4d5e\nDuration: 200ms"]

        GW --> OS --> IS
        OS --> PS
    end
```

**In logs — what you see:**

```
api-gateway log:
INFO [api-gateway, 7f3a9b1c, 1a2b] - Routing request to order-service

order-service log:
INFO [order-service, 7f3a9b1c, 2b3c] - Creating order for userId=5
INFO [order-service, 7f3a9b1c, 2b3c] - Order saved with ID=10

inventory-service log:
INFO [inventory-service, 7f3a9b1c, 3c4d] - Checking stock for product=42
INFO [inventory-service, 7f3a9b1c, 3c4d] - Stock available: 15 units

payment-service log:
INFO [payment-service, 7f3a9b1c, 4d5e] - Processing payment for order=10
```

**Notice:** `7f3a9b1c` is the same everywhere. `spanId` changes per service.

---

## 5. How It Works in This Project

### The complete tracing chain

```mermaid
sequenceDiagram
    participant C as Client (Postman)
    participant GW as api-gateway
    participant OS as order-service
    participant IS as inventory-service
    participant Z as Zipkin Server

    C->>GW: POST /api/orders
    Note over GW: Generate traceId = abc123\nGenerate spanId = 111
    GW->>OS: Forward request\n+ X-B3-TraceId: abc123\n+ X-B3-SpanId: 222 (new span)
    OS->>IS: Feign call\n+ X-B3-TraceId: abc123\n+ X-B3-SpanId: 333 (new span)

    IS-->>OS: Response
    OS-->>GW: Response
    GW-->>C: 200 OK

    Note over GW,IS: Async — each service sends span data to Zipkin
    GW->>Z: span{traceId=abc123, spanId=111, service=gateway, duration=2ms}
    OS->>Z: span{traceId=abc123, spanId=222, service=order, duration=45ms}
    IS->>Z: span{traceId=abc123, spanId=333, service=inventory, duration=12ms}

    Note over Z: Zipkin groups all spans by traceId\nShows full call tree in UI
```

---

## 6. Every Configuration Entry We Added — Purpose Explained

### Entry 1 — `build.gradle` — `micrometer-tracing-bridge-brave`

**File:** Every service `build.gradle` — line 25
```groovy
implementation 'io.micrometer:micrometer-tracing-bridge-brave'
```

**What it does:**
- `micrometer-tracing` = Spring's tracing API (the standard interface)
- `bridge-brave` = connects micrometer to the Brave library (Zipkin's Java client)
- This library **generates** traceId and spanId for every incoming HTTP request
- It automatically propagates traceId to outgoing HTTP calls (Feign, RestTemplate)
- It puts traceId and spanId into the log context (MDC) so log patterns can print them

**Without this:** No traceId or spanId anywhere. Logs have no correlation.

**Was this already there before your changes?** YES — this was already in all `build.gradle` files before you started.

---

### Entry 2 — `build.gradle` — `zipkin-reporter-brave`

**File:** Every service `build.gradle` — line 27
```groovy
implementation 'io.zipkin.reporter2:zipkin-reporter-brave'
```

**What it does:**
- Takes the spans generated by `micrometer-tracing-bridge-brave`
- **Ships them over HTTP** to the Zipkin server at the configured endpoint
- Without this, spans exist only in memory and in log lines — they are never sent to Zipkin UI
- This is an async sender — it does NOT slow down your request

**Think of it as:**
- `micrometer-tracing-bridge-brave` = the recorder (records the span)
- `zipkin-reporter-brave` = the postman (delivers the span to Zipkin)

**Did you add this?** YES — you added this to all 8 services.

---

### Entry 3 — `application.yml` — `management.zipkin.tracing.endpoint`

**File:** Every service `src/main/resources/application.yml`
```yaml
management:
  zipkin:
    tracing:
      endpoint: ${ZIPKIN_ENDPOINT:http://zipkin:9411/api/v2/spans}
```

**What it does:**
- Tells `zipkin-reporter-brave` WHERE to send the spans
- `http://zipkin:9411` = Kubernetes DNS name of the Zipkin pod (service name = `zipkin`)
- `/api/v2/spans` = the Zipkin REST endpoint that accepts span data
- `${ZIPKIN_ENDPOINT:...}` = reads from environment variable; falls back to default if not set

**Why the env var?**
- In Kubernetes: `ZIPKIN_ENDPOINT` comes from the ConfigMap → `http://zipkin:9411/api/v2/spans`
- In local Docker Compose: override with `http://localhost:9411/api/v2/spans`
- In local IDE (no Zipkin): leave unset → spans sent but connection refused → service still works (non-blocking)

**Did you add this?** YES — you added this to all 8 services (and fixed the indentation issue in delivery-service).

---

### Entry 4 — `application.yml` — `management.tracing.sampling.probability`

**File:** Every service `src/main/resources/application.yml`
```yaml
management:
  tracing:
    sampling:
      probability: 1.0
```

**What it does:**
- Controls what percentage of requests are traced and sent to Zipkin
- `1.0` = 100% — every single request is traced
- `0.1` = 10% — only 1 in 10 requests is traced (used in high-traffic production to reduce overhead)
- `0.0` = 0% — tracing disabled completely

**For this project:** 1.0 is correct — you want to see all requests in Zipkin during development and learning.

**Was this already there?** YES — it was already in all `application.yml` files before your changes.

---

### Entry 5 — `application.yml` — `logging.pattern.level`

**File:** Every service `src/main/resources/application.yml`
```yaml
logging:
  pattern:
    level: "%5p [${spring.application.name},%X{traceId},%X{spanId}]"
```

**What it does:**
- `%5p` = log level (INFO, DEBUG, ERROR) padded to 5 chars
- `${spring.application.name}` = service name (e.g. `order-service`)
- `%X{traceId}` = reads traceId from MDC (Mapped Diagnostic Context) — populated by micrometer-tracing
- `%X{spanId}` = reads spanId from MDC

**Result in log:**
```
 INFO [order-service,7f3a9b1c2d4e5f6a,2b3c4d5e] OrderService - Creating order
```

**Was this already there?** YES — already in all services before your changes.

---

### Entry 6 — `k8s/configmap.yaml` — `ZIPKIN_ENDPOINT`

**File:** `k8s/configmap.yaml`
```yaml
data:
  ZIPKIN_ENDPOINT: "http://zipkin:9411/api/v2/spans"
```

**What it does:**
- Makes `ZIPKIN_ENDPOINT` available as an environment variable in every Kubernetes pod
- All deployment YAMLs reference `app-config` ConfigMap via `envFrom`
- This means every pod automatically gets `ZIPKIN_ENDPOINT=http://zipkin:9411/api/v2/spans`
- The `application.yml` reads `${ZIPKIN_ENDPOINT}` — gets the value from this ConfigMap entry

**Did you add this?** YES — you added this to `configmap.yaml`.

---

### Entry 7 — `k8s/zipkin-deployment.yaml`

**File:** `k8s/zipkin-deployment.yaml`
```yaml
image: openzipkin/zipkin:latest
port: 9411
service name: zipkin
namespace: e-commerce
```

**What it does:**
- Runs the Zipkin server inside Kubernetes
- Services send spans to `http://zipkin:9411/api/v2/spans` — this is where those spans land
- Stores spans in memory (lost on pod restart — fine for development)
- Serves the Zipkin UI at `http://localhost:9411` (after port-forward)

**Was this already there?** YES — the file existed but had NOT been applied to the cluster yet.

---

## 7. The Libraries Explained

```mermaid
flowchart TB
    subgraph SpringBoot["Spring Boot Service"]
        HTTP["Incoming HTTP Request"]
        MT["micrometer-tracing-bridge-brave\n• Generates traceId + spanId\n• Puts them in MDC (for logs)\n• Propagates via HTTP headers\n• Records span timing"]
        ZR["zipkin-reporter-brave\n• Collects completed spans\n• Sends them to Zipkin over HTTP\n• Async — does not block request"]
        LOG["Log file\nINFO [service,traceId,spanId] message"]
    end

    Z["Zipkin Server\n:9411\nStores and visualizes spans"]

    HTTP --> MT
    MT --> LOG
    MT --> ZR
    ZR -- "POST /api/v2/spans" --> Z
```

| Library | Role | Already there? | You added? |
|---------|------|---------------|-----------|
| `micrometer-tracing-bridge-brave` | Generate + propagate traces | ✅ Yes | No |
| `zipkin-reporter-brave` | Ship spans to Zipkin | ❌ No | ✅ Yes |
| Zipkin server pod | Store + show spans | ❌ No | ✅ Yes (yaml) |

---

## 8. Step-by-Step: What Happens When a Request Comes In

```
1. Client sends POST /api/orders to api-gateway:8080

2. api-gateway receives request
   → micrometer-tracing generates: traceId=abc123, spanId=111
   → Puts traceId and spanId into thread's MDC
   → Every log.info() now includes [api-gateway, abc123, 111]

3. api-gateway routes request to order-service
   → Adds HTTP headers: X-B3-TraceId: abc123, X-B3-SpanId: 111
   → Creates a NEW spanId for the child span: spanId=222

4. order-service receives request
   → micrometer-tracing reads X-B3-TraceId=abc123 from header
   → Reuses traceId=abc123, creates new spanId=222
   → Every log.info() now includes [order-service, abc123, 222]

5. order-service makes Feign call to inventory-service
   → Adds X-B3-TraceId: abc123 (same), new spanId=333
   → inventory-service logs include [inventory-service, abc123, 333]

6. Request completes
   → Each service's span is "finished" with duration
   → zipkin-reporter-brave sends each span to http://zipkin:9411/api/v2/spans

7. Zipkin receives all spans
   → Groups them by traceId=abc123
   → Shows them as a tree in the UI with timing
```

---

## 9. How to Use TraceId for Debugging

### Scenario: User reports "order placement failed"

**Step 1 — Get the traceId**

Option A — from Postman response headers:
```
X-Trace-Id: abc123def456
```

Option B — from api-gateway logs:
```powershell
kubectl logs deployment/api-gateway -n e-commerce | findstr "POST /api/orders"
# Copy the traceId from the log line: [api-gateway, abc123def456, ...]
```

**Step 2 — Search all service logs with that traceId**

```powershell
# PowerShell — search each service
kubectl logs deployment/order-service -n e-commerce | findstr "abc123def456"
kubectl logs deployment/inventory-service -n e-commerce | findstr "abc123def456"
kubectl logs deployment/payment-service -n e-commerce | findstr "abc123def456"
```

**Step 3 — Find where the logs stop**

```
api-gateway      → logs found   ✅  (request reached gateway)
order-service    → logs found   ✅  (request reached order-service)
inventory-service → logs found  ✅  (Feign call reached inventory)
inventory-service → ERROR found ❌  "Insufficient stock for product 42"
payment-service  → no logs      ❌  (never reached — failure was before this)
```

**Conclusion:** Failure is in inventory-service. Root cause: insufficient stock.
Time taken to find: less than 1 minute.

**Step 4 — Verify in Zipkin UI**

```powershell
kubectl port-forward deployment/zipkin 9411:9411 -n e-commerce
```

Open `http://localhost:9411`, search for `abc123def456` → see full tree visually.

---

## 10. Zipkin UI — What to Look For

After `kubectl port-forward deployment/zipkin 9411:9411 -n e-commerce` and opening `http://localhost:9411`:

### Search page
- **Service Name** dropdown — filter by specific service
- **Lookback** — time range (last 1 hour, last 15 minutes, etc.)
- Click **Search** — shows all recent traces

### Trace list
```
traceId: abc123   duration: 250ms   spans: 4   services: gateway, order, inventory, payment
traceId: def456   duration: 45ms    spans: 2   services: gateway, user
```

Click any trace → opens the detail view.

### Trace detail view
```
api-gateway          [████ 2ms]
  order-service      [     ████████████ 45ms]
    inventory-service[              █████ 12ms]
    payment-service  [                   ████████████████ 200ms]
```

- **Width** = how long that service took
- **Red** = error happened in that span
- **Click a span** = see exact method name, HTTP status, error message, tags

### What each colour means
- **Blue** = normal, completed
- **Red/Orange** = error or slow span
- **Yellow** = timeout

---

## 11. When and Where to Utilize

| Situation | What to do |
|-----------|-----------|
| User reports a specific request failed | Get traceId from response header → search Zipkin |
| You see 500 error but don't know which service | Get traceId from gateway log → grep all services |
| Performance issue — request is slow | Open Zipkin → find the widest span → that service is slow |
| Kafka consumer not working | Look for traces that stop at the producing service (no consumer span) |
| After deploying new code | Check Zipkin for error rate increase in that service's spans |
| Load testing | Check Zipkin for P95/P99 latency across services |
| Interview question about debugging | Explain traceId + spanId + Zipkin — shows senior-level knowledge |

---

## 12. Common Questions

**Q: If Zipkin server is down, does my service crash?**
No. `zipkin-reporter-brave` sends spans asynchronously. If Zipkin is unreachable, it logs a warning and continues. Your service keeps working normally.

**Q: Does tracing slow down my service?**
Negligibly. Span generation is in-memory and fast. The HTTP send to Zipkin is async (separate thread). At 1.0 sampling it adds ~1-2ms overhead maximum.

**Q: What is `probability: 1.0` — should I change it?**
For development: keep 1.0 (trace everything — you want to see all requests).
For production at high traffic (1000+ RPS): consider 0.1 or 0.01 (trace 10% or 1%) to reduce Zipkin storage and network load.

**Q: Spans are in logs but not in Zipkin UI — why?**
Either: (a) `zipkin-reporter-brave` is missing from `build.gradle`, or (b) `management.zipkin.tracing.endpoint` is missing from `application.yml`, or (c) Zipkin pod is not running.

**Q: What is the difference between `spring.zipkin.base-url` and `management.zipkin.tracing.endpoint`?**
- `spring.zipkin.base-url` = Spring Cloud Sleuth (Spring Boot 2.x) — **old, do not use**
- `management.zipkin.tracing.endpoint` = Micrometer Tracing (Spring Boot 3.x) — **this is what you have — correct**

**Q: Can I use traceId in my own code?**
Yes:
```java
import io.micrometer.tracing.Tracer;

@Autowired
private Tracer tracer;

public void someMethod() {
    String traceId = tracer.currentSpan().context().traceId();
    log.info("Processing with traceId: {}", traceId);
}
```

---

## Configuration Summary — Everything at a Glance

| What | File | Added by | Purpose |
|------|------|---------|---------|
| `micrometer-tracing-bridge-brave` | All `build.gradle` | Already existed | Generate traceId/spanId |
| `zipkin-reporter-brave` | All `build.gradle` | You | Ship spans to Zipkin |
| `management.zipkin.tracing.endpoint` | All `application.yml` | You | Tell reporter where Zipkin is |
| `management.tracing.sampling.probability: 1.0` | All `application.yml` | Already existed | Trace 100% of requests |
| `logging.pattern.level` with `%X{traceId}` | All `application.yml` | Already existed | Print traceId in every log line |
| `ZIPKIN_ENDPOINT` | `k8s/configmap.yaml` | You | Env var for all pods |
| `zipkin-deployment.yaml` | `k8s/` folder | Already existed | Run Zipkin server in K8s |
