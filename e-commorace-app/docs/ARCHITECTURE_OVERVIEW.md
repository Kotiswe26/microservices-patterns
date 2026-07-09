# Architecture Overview — Steps & Explanation

> Plain-language guide to how this e-commerce platform is built and how a request moves through it.  
> **Last updated:** June 2026 — OAuth2/JWT, saga, and Angular UI are implemented.

---

## 1. Big picture (three layers)

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TB
    subgraph L1["Layer 1 — Client"]
        C[Postman / Browser / Mobile app]
    end

    subgraph L2["Layer 2 — Edge"]
        GW[api-gateway :8080\nRoutes + JWT + rate limit]
    end

    subgraph L3["Layer 3 — Microservices"]
        US[user :8081]
        CS[cart :8082]
        OS[order :8083]
        PS[payment :8084]
        IS[invoice :8085]
        INV[inventory :8086]
        DS[delivery :8087]
        NS[notification :8088\nKafka only]
        AUTH[auth :8090\nOAuth2 / JWT]
    end

    subgraph L4["Layer 4 — Infrastructure"]
        MY[(MySQL\nDB per service)]
        K[Kafka + Zookeeper]
        R[Redis\ncache + locks]
        Z[Zipkin\ntracing]
    end

    C --> GW
    GW --> US & CS & OS & PS & IS & INV & DS
    C -. login .-> AUTH
    GW -. JWT check .-> AUTH
    US & CS & OS & PS & IS & INV & DS --> MY
    US & OS & PS & IS & INV & DS --> K
    K --> NS
    US & CS & OS & INV --> R
    US & CS & OS & PS & IS & INV & DS -. traces .-> Z
```

| Layer | What it does | Why it exists |
|-------|----------------|---------------|
| **Client** | Calls HTTP APIs | Shopper or admin UI / Postman |
| **Edge (Gateway)** | Single public URL, routing, later JWT check | Clients do not call 7 ports directly |
| **Microservices** | One business capability each | Independent deploy, scale, and database |
| **Infrastructure** | Shared platform services | Async events, cache, persistence, observability |

---

## 2. Services at a glance

| Step | Service | Port | Role |
|------|---------|------|------|
| — | **api-gateway** | 8080 | Front door: `/api/users` → user-service, etc. |
| 0 | **auth-service** | 8090 | Login, issue JWT, JWKS public keys |
| 1 | **user-service** | 8081 | Register, profile |
| 2 | **inventory-service** | 8086 | Products, stock, reserve/release |
| 3 | **cart-service** | 8082 | Shopping cart |
| 4 | **order-service** | 8083 | Orders, status |
| 5 | **payment-service** | 8084 | Payments (often triggered by Kafka) |
| 6 | **invoice-service** | 8085 | Invoices |
| 7 | **delivery-service** | 8087 | Shipments |
| — | **notification-service** | 8088 | Listens to Kafka only (email/SMS logs) |

Each business service has **its own MySQL database** (database-per-service pattern).

---

## 3. Architecture steps — happy path (shopper journey)

These are the **logical steps** in order. Auth, saga, and UI are live; PKCE/Stripe remain optional.

### Step 0 — Start the platform (ops)

| What | Explanation |
|------|-------------|
| Run `.\start.ps1` | Starts Minikube, deploys pods, port-forwards `localhost:8080` (gateway), `8081`–`8088`, MySQL `3307`, etc. |
| Kafka + ZK healthy | Required for registration email and order pipeline |

---

### Step 1 — Register (identity) ✅ **implemented**

```
POST /api/users  →  gateway  →  user-service  →  MySQL
                              →  Kafka user-events  →  notification-service (welcome log)
```

| Detail | Explanation |
|--------|-------------|
| **Sync HTTP** | Client needs immediate answer: “user created, id=5”. |
| **No Feign** | Registration does not call other services first. |
| **Kafka** | Fire-and-forget welcome notification; failure should not block registration (today: log if consumer down). |
| **Security today** | Endpoint is **public** (no JWT). After OAuth: still public. |

---

### Step 2 — Login & get JWT ✅ **implemented**

```
POST /oauth2/token  →  auth-service  →  validate password  →  return JWT
```

| Detail | Explanation |
|--------|-------------|
| **Authentication** | Proves username + password. |
| **Authorization (start)** | JWT contains `roles` (CUSTOMER, ADMIN, …). |
| **All later API calls** | Header: `Authorization: Bearer <token>`. |

---

### Step 3 — Browse products ✅ **implemented**

```
GET /api/inventory/products  →  gateway  →  inventory-service
                                    →  Redis cache (by product id) or MySQL
```

| Detail | Explanation |
|--------|-------------|
| **Read-only** | No order, no cart change. |
| **Redis** | Speeds repeated reads; `getAllProducts` list cache still pending. |
| **Public today** | No token. After security: catalog GET often stays public. |

---

### Step 4 — Add to cart ✅ **implemented**

```
POST /api/carts/user/{userId}/items  →  cart-service
         →  Feign GET inventory (product exists? in stock?)
         →  save cart in MySQL
         →  evict Redis cart-cache for userId
```

| Detail | Explanation |
|--------|-------------|
| **Feign (sync)** | Must know stock **before** saving cart line. “Ask now, wait for answer.” |
| **Why not Kafka?** | User waiting on screen; async would feel broken. |

---

### Step 5 — Checkout / place order ✅ **partial**

```
POST /api/orders  →  order-service
       →  Feign: user exists & active?
       →  Feign: reserve stock per line
       →  save order PENDING in MySQL
       →  Kafka ORDER_CREATED
```

| Detail | Explanation |
|--------|-------------|
| **Feign** | User validation + stock reserve must complete before order is saved. |
| **Redis lock** | *Pending* — avoids two orders reserving last item at same time. |
| **Kafka** | Client already got 201; payment runs in background. |

---

### Step 6 — Payment (async) ✅ **implemented**

```
Kafka ORDER_CREATED  →  payment-service
       →  process payment (simulated gateway)
       →  PAYMENT_COMPLETED or PAYMENT_FAILED  →  Kafka
```

| Detail | Explanation |
|--------|-------------|
| **Kafka (async)** | Payment can take seconds; order API already returned. |
| **Why not Feign from order?** | Decouples order from payment failures/retries. |
| **Idempotency** | *Pending* — duplicate events must not double-charge. |

---

### Step 7 — Payment succeeded (parallel fan-out) ✅ **implemented**

```
Kafka PAYMENT_COMPLETED  →  invoice-service   (create invoice)
                        →  delivery-service  (create delivery)
                        →  order-service     (status CONFIRMED)
                        →  notification-service (email log)
```

| Detail | Explanation |
|--------|-------------|
| **Choreography** | No central orchestrator; each service reacts to the same event. |
| **Parallel** | Four consumers independent; one slow service does not block others. |

---

### Step 8 — Payment failed ✅ **implemented**

```
Kafka PAYMENT_FAILED  →  order-service      (CANCELLED)
                     →  inventory-service (release stock via Feign/order data)
                     →  notification-service
```

| Detail | Explanation |
|--------|-------------|
| **Compensating action** | Reserved stock is released so items can be sold again. |

---

### Step 9 — Delivery updates ✅ **implemented**

```
PUT delivery status  →  delivery-service  →  Kafka DELIVERY_SHIPPED / DELIVERED
                     →  order-service (SHIPPED / DELIVERED)
                     →  notification-service
```

| Detail | Explanation |
|--------|-------------|
| **Often manual/API** | Admin or job marks shipped; events propagate state. |

---

### Step 10 — Low stock alert ✅ **implemented**

```
inventory update  →  if qty low  →  Kafka LOW_STOCK_ALERT  →  notification-service
```

| Detail | Explanation |
|--------|-------------|
| **Background** | No shopper request; ops/admin notification. |

---

## 4. How to choose: Feign vs Kafka vs Redis

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TD
    Q{Need answer before continuing?}
    Q -->|Yes| F[Feign — synchronous HTTP]
    Q -->|No| Q2{Just notifying something happened?}
    Q2 -->|Yes| K[Kafka — async event]
    Q2 -->|No| Q3{Frequent read, rare write?}
    Q3 -->|Yes| R[Redis cache]
    Q3 -->|No| DB[MySQL only]
```

| Pattern | Used in this app for |
|---------|----------------------|
| **Feign** | Cart→inventory check; order→user, order→inventory reserve |
| **Kafka** | Order created, payment result, invoice, delivery, notifications |
| **Redis** | User/cart/order/product caches; ~~stock locks~~ ✅; ~~JWT blacklist~~ ✅; gateway rate limit |

---

## 5. Security architecture steps ✅ **implemented** (PKCE optional)

| Step | What happens | Status |
|------|----------------|--------|
| **S1** | User registers (`POST /api/users`) | ✅ Public |
| **S2** | User logs in (`POST /oauth2/token`) | ✅ Password grant (PKCE TBD) |
| **S3** | Gateway validates JWT on every request | ✅ |
| **S4** | Gateway forwards `Authorization`; strips spoofed identity headers | ✅ |
| **S5** | Each service validates JWT (resource server) | ✅ |
| **S6** | `@PreAuthorize` on controllers | ✅ |
| **S7** | Feign / internal calls | 🟡 Internal API key for `/internal/**` |
| **S8** | Logout / blacklist | ✅ Redis `jti` blacklist |

Kafka consumers **do not** use JWT — they call service methods inside the JVM, not HTTP.

---

## 6. Request path through the gateway (one example)

**Today (with JWT):**

```
Postman / Angular  →  Bearer JWT  →  gateway validates JWT (JWKS from auth-service)
                 →  business service validates JWT  →  @PreAuthorize
                 →  business logic + Kafka saga
```

~~**After security:**~~ — already active.

---

## 7. What is done vs what is next

| Category | Status | Document |
|----------|--------|----------|
| Business flows + saga (Steps 1, 3–10) | ✅ Done | [REAL_ECOMMERCE_ARCHITECTURE.md](../REAL_ECOMMERCE_ARCHITECTURE.md) |
| ~~Login / JWT / roles (Step 2, S1–S8)~~ | ✅ Done | [SECURITY_IMPLEMENTATION_PLAN.md](../SECURITY_IMPLEMENTATION_PLAN.md) |
| ~~Reliability (locks, idempotency, DLT, outbox)~~ | ✅ Done | [PENDING_BEFORE_OAUTH.md](./PENDING_BEFORE_OAUTH.md) |
| Angular UI | ✅ Done | `frontend/` |
| Per-flow Postman tests | ⬜ 1 of 10 | [functional-flows/README.md](./functional-flows/README.md) |
| PKCE, Stripe, saga E2E CI | ⬜ Open | [PENDING_GAPS_MASTER.md](../PENDING_GAPS_MASTER.md) |

---

## 8. One-page timeline (mental model)

```
Register → Login → Browse → Cart → Order → (async) Payment
                                              ├─ Invoice
                                              ├─ Delivery
                                              ├─ Order CONFIRMED
                                              └─ Email log
                         Payment fail → Cancel order + release stock
                         Invoice/delivery fail → Refund + cancel + release stock
                         Ship → Deliver → Order SHIPPED/DELIVERED
```

~~**[Login]** = not built yet~~ — login via auth-service + Angular UI is implemented.

---

## Related documents

- [REAL_ECOMMERCE_ARCHITECTURE.md](../REAL_ECOMMERCE_ARCHITECTURE.md) — full technical detail, diagrams, file lists  
- [SECURITY_IMPLEMENTATION_PLAN.md](../SECURITY_IMPLEMENTATION_PLAN.md) — OAuth2 + JWT implementation  
- [PENDING_BEFORE_OAUTH.md](./PENDING_BEFORE_OAUTH.md) — backlog before security  
