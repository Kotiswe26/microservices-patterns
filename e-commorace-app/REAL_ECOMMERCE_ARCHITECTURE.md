# Real E-Commerce Backend — Full Architecture & Flow

> This document defines the ideal full-scale architecture for this e-commerce application.
> It covers every service, the real business flow, where to use Feign/Kafka/Redis,
> and all non-functional system design aspects.
>
> ### Implementation progress
> | Phase | Status |
> |-------|--------|
> | Redis cart `@Cacheable` fix | ⬜ Pending — `@CacheEvict` exists; read path still uncached |
> | Feign (cart→inventory, order→user, order→inventory) | ✅ Done |
> | Kafka consumers (payment, invoice, delivery, order, inventory) | ✅ Done |
> | notification-service | ✅ Done (Compose; K8s optional) |
> | Zipkin distributed tracing | ✅ Done |
> | ~~auth-service + `@PreAuthorize` + JWT blacklist~~ | ✅ Done (PKCE optional) |
> | ~~Gateway rate limit, distributed lock, payment idempotency, Kafka DLT~~ | ✅ Done |
> | ~~Transactional outbox + saga compensation + refund~~ | ✅ Done |
> | ~~Angular UI (customer + admin)~~ | ✅ Done |
> | Redis TTL audit, `getAllProducts` cache | ⬜ Pending |
> | Grafana + Prometheus + Helm dashboards | ⬜ Pending |
> | kind multi-node | ⬜ Pending |
> | Stripe/PayPal, PKCE, saga E2E tests | ⬜ Pending |

---

## Table of Contents

1. [Services Overview](#services-overview)
2. [Real Business Flow — Step by Step](#real-business-flow--step-by-step)
3. [Where to Use What — Decision Guide](#where-to-use-what--decision-guide)
4. ~~[Feign Client Usage — All Sync Calls](#feign-client-usage--all-sync-calls)~~ ✅ Implemented
5. ~~[Kafka Usage — All Async Events](#kafka-usage--all-async-events)~~ ✅ Consumers implemented
6. [Redis Usage — All Caching and Locks](#redis-usage--all-caching-and-locks)
7. [Non-Functional Aspects Coverage](#non-functional-aspects-coverage)
8. [Full Architecture Diagram](#full-architecture-diagram)
9. [What Is Already Done vs What Needs to Be Added](#what-is-already-done-vs-what-needs-to-be-added)

---

## Services Overview

| Service | Responsibility | Port |
|---------|---------------|------|
| api-gateway | Route, rate-limit, JWT validation | 8080 |
| auth-service *(add)* | Issue JWT tokens, user login/logout | 8090 |
| user-service | User registration, profile | 8081 |
| cart-service | Shopping cart management | 8082 |
| order-service | Order creation and status | 8083 |
| payment-service | Payment processing | 8084 |
| invoice-service | Invoice generation | 8085 |
| inventory-service | Product catalog, stock management | 8086 |
| delivery-service | Shipment and tracking | 8087 |
| notification-service ✅ | Email / SMS / push — event-driven only | 8088 |

---

## Real Business Flow — Step by Step

### Step 1 — User Registration

```
Client → POST /api/users/register → user-service
  user-service → saves user to MySQL
  user-service → publishes USER_CREATED to Kafka
    └── notification-service consumes → sends welcome email
```

**Technologies:** MySQL (persist), Kafka (notify)

---

### Step 2 — User Login → Get JWT Token

```
Client → POST /auth/token → auth-service (Spring Authorization Server)
  auth-service → validates credentials against user-service DB
  auth-service → issues JWT (access token 15min + refresh token 7d)
  Client stores JWT
```

**Technologies:** auth-service, BCrypt, JWT, Redis (token blacklist for logout)

---

### Step 3 — Browse Products (Product Catalog)

```
Client → GET /api/inventory/products → api-gateway → inventory-service
  inventory-service → checks Redis cache (inventory-cache::all-products)
    Cache HIT  → return from Redis (< 1ms)
    Cache MISS → query MySQL, store in Redis with TTL 5min
```

**Technologies:** Redis (cache), MySQL (source of truth)
No Feign, no Kafka needed — pure read.

---

### ~~Step 4 — Add Item to Cart~~ ✅ (Feign to inventory implemented)

```
Client → POST /api/carts/{userId}/items → api-gateway → cart-service
  cart-service → Feign call → inventory-service
    "Does product {id} exist? Is it in stock?"
    inventory-service returns product details
  If product valid:
    cart-service → saves cart item to MySQL
    cart-service → evicts Redis cart-cache::{userId}
```

**Technologies:** Feign (sync check before saving), Redis (evict stale cache), MySQL

> **Why Feign here?** cart-service must know the product is valid BEFORE saving. It needs the answer now.

---

### Step 5 — Place Order (Checkout) ✅ (Feign + Redis lock + saga outbox)

```
Client → POST /api/orders → api-gateway → order-service
  order-service → Feign call → user-service
    "Does user {userId} exist and is active?"
  order-service → Feign call → inventory-service
    "Is stock available for each item?"
    inventory-service → acquires Redis distributed lock (lock:stock:{productId})
    inventory-service → checks available quantity
    inventory-service → reserves stock (availableQty--, reservedQty++)
    inventory-service → releases Redis lock
  If all checks pass:
    order-service → saves order to MySQL (status: PENDING)
    order-service → publishes ORDER_CREATED to Kafka
```

**Technologies:**
- Feign (user validation + stock check — must know before saving order)
- Redis distributed lock (prevent overselling during concurrent orders)
- Kafka (trigger downstream async processing)
- MySQL (persist order)

---

### ~~Step 6 — Payment (Async — triggered by ORDER_CREATED)~~ ✅

```
Kafka ORDER_CREATED → payment-service (OrderEventConsumer)
  payment-service → initiates payment processing
  payment-service → calls payment gateway (Stripe/PayPal) — external HTTP call
  If success:
    payment-service → saves payment (status: COMPLETED) to MySQL
    payment-service → publishes PAYMENT_COMPLETED to Kafka
  If failed:
    payment-service → saves payment (status: FAILED) to MySQL
    payment-service → publishes PAYMENT_FAILED to Kafka
```

**Technologies:** Kafka (consume ORDER_CREATED, publish PAYMENT_COMPLETED/FAILED), MySQL

> **Why Kafka here (not Feign)?** Payment processing can take seconds (external gateway call).
> The client already got 200 OK when order was created. Payment happens in background.

---

### ~~Step 7 — On PAYMENT_COMPLETED (Multiple consumers in parallel)~~ ✅

```
Kafka PAYMENT_COMPLETED →
  ├── invoice-service (PaymentEventConsumer)
  │     invoice-service → creates invoice in MySQL
  │     invoice-service → publishes INVOICE_CREATED to Kafka
  │
  ├── delivery-service (PaymentEventConsumer)
  │     delivery-service → creates delivery record in MySQL
  │     delivery-service → publishes DELIVERY_CREATED to Kafka
  │
  ├── order-service (PaymentEventConsumer)
  │     order-service → updates order status to CONFIRMED in MySQL
  │     order-service → evicts Redis order-cache::{orderId}
  │
  └── notification-service (PaymentEventConsumer)
        sends email: "Payment confirmed for order #xxx"
```

**Technologies:** Kafka (fan-out to 4 consumers simultaneously), Redis (evict stale order cache)

---

### ~~Step 8 — On PAYMENT_FAILED~~ ✅ (order → CANCELLED; inventory releases stock)

```
Kafka PAYMENT_FAILED →
  ├── order-service → updates order status to PAYMENT_FAILED
  ├── inventory-service → releases reserved stock (reservedQty--, availableQty++)
  └── notification-service → sends email: "Payment failed — please retry"
```

**Technologies:** Kafka (fan-out), Redis (evict inventory cache after stock release)

---

### ~~Step 9 — Delivery Updates~~ ✅ (consumers; manual ship/deliver API to trigger events)

```
delivery-service → manually or via scheduled job updates delivery status
  DELIVERY_SHIPPED → publishes to Kafka
    └── notification-service → sends SMS + email with tracking number
    └── order-service → updates order status to SHIPPED

  DELIVERY_DELIVERED → publishes to Kafka
    └── notification-service → sends email: "Your order has been delivered"
    └── order-service → updates order status to DELIVERED
    └── invoice-service → marks invoice as PAID
```

**Technologies:** Kafka (status propagation), notification-service

---

### ~~Step 10 — Low Stock Alert (Background)~~ ✅ (producer exists; notification consumer listens)

```
inventory-service → during updateStock()
  if availableQty < reorderThreshold:
    publishes LOW_STOCK_ALERT to Kafka
      └── notification-service → sends admin email: "Product X is running low"
```

**Technologies:** Kafka, notification-service

---

## Where to Use What — Decision Guide

```mermaid
flowchart TD
    Q["Does Service A need an answer\nfrom Service B to continue?"]
    Q -- Yes --> F["Use FEIGN CLIENT\n(synchronous)"]
    Q -- No --> Q2["Does Service A just need to\nnotify that something happened?"]
    Q2 -- Yes --> K["Use KAFKA\n(async event)"]
    Q2 -- No --> Q3["Is this frequently read data\nthat rarely changes?"]
    Q3 -- Yes --> R["Use REDIS CACHE"]
    Q3 -- No --> DB["Direct DB read/write"]
```

---

## ~~Feign Client Usage — All Sync Calls~~ ✅ Implemented

These are calls where one service MUST get an answer before it can proceed.

> **Status:** Implemented in `cart-service` and `order-service`. Reference below kept for learning.

| Caller | Called | What it checks | When |
|--------|--------|---------------|------|
| `cart-service` | `inventory-service` | Product exists? In stock? | Before adding item to cart |
| `order-service` | `user-service` | User exists and is active? | Before creating order |
| `order-service` | `inventory-service` | Stock available for all items? | Before creating order |
| `payment-service` | `order-service` | Order exists and is in PENDING state? | Before processing payment (optional — can use event data) |

### How to implement (same pattern for all)

**Step 1 — Enable Feign in the calling service main class:**
```java
@SpringBootApplication
@EnableKafka
@EnableCaching
@EnableFeignClients   // ← add this
public class OrderServiceApplication { }
```

**Step 2 — Create Feign client interface:**

File: `order-service/src/main/java/com/key/orderservice/client/InventoryClient.java`
```java
@FeignClient(name = "inventory-service", url = "${inventory.service.url:http://inventory-service:8086}")
public interface InventoryClient {

    @GetMapping("/api/inventory/{id}")
    ProductDto getProductById(@PathVariable Long id);

    @PostMapping("/api/inventory/{id}/reserve")
    ProductDto reserveStock(@PathVariable Long id, @RequestParam Integer quantity);
}
```

**Step 3 — Inject and use in service:**
```java
// OrderService.java
private final InventoryClient inventoryClient;

public CompletableFuture<OrderDto> createOrder(CreateOrderDto dto) {
    // Check stock before saving order
    for (var item : dto.getItems()) {
        ProductDto product = inventoryClient.getProductById(item.getProductId());
        if (product.getAvailableQuantity() < item.getQuantity()) {
            throw new InsufficientStockException("Not enough stock for product: " + item.getProductId());
        }
    }
    // proceed to save order...
}
```

---

## ~~Kafka Usage — All Async Events~~ ✅ Consumers implemented

These are fire-and-forget notifications — caller does NOT wait for a response.

> **Status:** Consumers implemented in payment, invoice, delivery, order, inventory, and notification-service. Stock reserve uses Feign from order-service (not a separate `order-events` consumer on inventory).

```mermaid
flowchart LR
    US["user-service"] -- USER_CREATED --> NS["notification-service\n✉ welcome email"]
    OS["order-service"] -- ORDER_CREATED --> PS["payment-service\nauto payment"]
    OS -- ORDER_CREATED --> INV["inventory-service\nreserve stock"]
    PS["payment-service"] -- PAYMENT_COMPLETED --> IS["invoice-service\nauto invoice"]
    PS -- PAYMENT_COMPLETED --> DS["delivery-service\nauto delivery"]
    PS -- PAYMENT_COMPLETED --> OS2["order-service\nstatus → CONFIRMED"]
    PS -- PAYMENT_COMPLETED --> NS
    PS -- PAYMENT_FAILED --> OS3["order-service\nstatus → FAILED"]
    PS -- PAYMENT_FAILED --> INV2["inventory-service\nrelease stock"]
    PS -- PAYMENT_FAILED --> NS2["notification-service\n✉ failure email"]
    DS["delivery-service"] -- DELIVERY_SHIPPED --> NS3["notification-service\n✉ tracking SMS"]
    DS -- DELIVERY_DELIVERED --> NS4["notification-service\n✉ delivered email"]
    INV3["inventory-service"] -- LOW_STOCK_ALERT --> NS5["notification-service\n✉ admin alert"]
```

### Full Topic and Consumer Table

| Topic | Producer | Consumers | Consumer action |
|-------|----------|-----------|----------------|
| `user-events` | user-service | notification-service ✅ | Send welcome email |
| `order-events` | order-service | payment-service ✅ | Auto-initiate payment |
| `order-events` | order-service | ~~inventory-service~~ | ~~Reserve stock~~ → **Feign** reserve in order-service |
| `payment-events` | payment-service | invoice-service ✅ | Auto-create invoice |
| `payment-events` | payment-service | delivery-service ✅ | Auto-create delivery |
| `payment-events` | payment-service | order-service ✅ | Update order status |
| `payment-events` | payment-service | inventory-service ✅ | Release stock on PAYMENT_FAILED |
| `payment-events` | payment-service | notification-service ✅ | Payment email |
| `invoice-events` | invoice-service | notification-service ✅ | Invoice ready email |
| `delivery-events` | delivery-service | order-service ✅ | Update order status |
| `delivery-events` | delivery-service | notification-service ✅ | Shipping SMS/email |
| `inventory-events` | inventory-service | notification-service ✅ | Low stock admin alert |

---

## Redis Usage — All Caching and Locks

| Use | Service | Key pattern | TTL | Type |
|-----|---------|-------------|-----|------|
| Product by ID cache | inventory-service | `inventory-cache::{id}` | 2 min | Cache |
| All products list cache | inventory-service | `inventory-cache::all-products` | 5 min | Cache |
| User by ID cache | user-service | `user-cache::{id}` | 5 min | Cache |
| User by username cache | user-service | `user-cache::{username}` | 5 min | Cache |
| Cart cache ✅ | cart-service | `cart-cache::{userId}` | 2 min | Cache |
| Order cache | order-service | `order-cache::{id}` | 10 min | Cache |
| Payment cache | payment-service | `payment-cache::{id}` | 10 min | Cache |
| Invoice cache | invoice-service | `invoice-cache::{id}` | 10 min | Cache |
| Delivery cache | delivery-service | `delivery-cache::{id}` | 5 min | Cache |
| Stock reservation lock | inventory-service | `lock:stock::{productId}` | 10s max | Distributed Lock |
| JWT blacklist | api-gateway / auth-service | `blacklist:jti::{jti}` | token TTL | Blacklist |
| Rate limit bucket | api-gateway | `request_rate_limiter::{ip}` | auto | Rate Limit |

---

## Non-Functional Aspects Coverage

### 1. Performance
| Technique | Where | Benefit |
|-----------|-------|---------|
| Redis cache | All services | Avoid repeated DB queries |
| Async processing via Kafka | Payment, invoice, delivery | Client gets response immediately, processing happens in background |
| Kafka partitioning (key = entity ID) | All producers | Parallel processing, ordered per entity |
| HPA | All K8s deployments | Scale pods under load |
| Connection pooling (Lettuce, HikariCP) | All services | Reuse connections, avoid overhead |

### 2. Scalability
| Technique | Where |
|-----------|-------|
| Stateless services (JWT, no server session) | All services |
| HPA (CPU/memory based scaling) | All K8s deployments |
| Redis cache reduces DB load | All services |
| Kafka consumers scale independently | Each consumer group |
| Database per service | No shared DB — each scales independently |
| kind multi-node cluster | K8s infrastructure |

### 3. Resilience
| Pattern | Where | Tool |
|---------|-------|------|
| Circuit Breaker | All services + gateway | Resilience4j |
| Retry with backoff | All services + gateway | Resilience4j |
| Bulkhead | All services | Resilience4j |
| Time Limiter | All services | Resilience4j |
| Fallback methods | All services | Resilience4j |
| Dead Letter Queue | All Kafka consumers | Spring Kafka DefaultErrorHandler |
| Feign timeout | Feign clients | `feign.client.config.default.connectTimeout` |

### 4. Consistency
| Problem | Solution |
|---------|----------|
| Concurrent stock reservation | Redis distributed lock (Redisson) |
| Stale cache after update | `@CacheEvict` on every write |
| Payment duplicate processing | Idempotency key (UUID per order) |
| Kafka message processed twice | Idempotent consumer (check if already processed) |
| Order + payment atomicity | Saga pattern via Kafka events |

### 5. Security
| Layer | What |
|-------|------|
| API Gateway | JWT validation, rate limiting, CORS |
| auth-service | OAuth2, token issuance, refresh tokens |
| Services | `@PreAuthorize` role-based access |
| Redis | JWT blacklist for logout/revocation |
| Kubernetes | Secrets for DB passwords, API keys |
| Network | ClusterIP services (not exposed externally) |

### 6. Observability
| Pillar | Tool | What it shows |
|--------|------|--------------|
| Metrics | Prometheus + Grafana | RPS, latency, error rate, JVM, HPA |
| Tracing | Zipkin ✅ | Full request path across services |
| Logging | Structured JSON logs + traceId/spanId | Correlate logs across services |
| Health | Spring Actuator `/health` | Kubernetes liveness/readiness probes |
| Alerting | Grafana alerts | Notify on high error rate, low stock |

### 7. Data Management
| Pattern | Applied to |
|---------|-----------|
| Database per service | All 7 services have own MySQL DB |
| Event sourcing (partial) | All state changes publish Kafka events |
| CQRS (partial) | Read from cache (Redis), write to DB |
| Saga (choreography) | Order → Payment → Invoice → Delivery via Kafka |

---

## Full Architecture Diagram

```mermaid
flowchart TB
    Client["Client\nPostman / Browser"]

    subgraph GW["API Gateway :8080"]
        JWT["JWT Validation"]
        RL["Rate Limiter\n(Redis)"]
        CB["Circuit Breaker"]
    end

    subgraph Auth["auth-service :8090"]
        TokenIssue["Token Issuer\nOAuth2 + JWT"]
    end

    subgraph Services["Business Services"]
        US["user-service :8081\nFeign: none\nProduces: user-events"]
        CS["cart-service :8082\nFeign → inventory-service\nProduces: cart-events"]
        OS["order-service :8083\nFeign → user + inventory\nProduces: order-events\nConsumes: payment-events, delivery-events"]
        PS["payment-service :8084\nFeign → order-service\nProduces: payment-events\nConsumes: order-events"]
        IS["invoice-service :8085\nProduces: invoice-events\nConsumes: payment-events"]
        INV["inventory-service :8086\nFeign: none\nProduces: inventory-events\nConsumes: order-events, payment-events"]
        DS["delivery-service :8087\nProduces: delivery-events\nConsumes: payment-events"]
        NS["notification-service :8088\nConsumes: ALL events\nNo DB, no REST API"]
    end

    subgraph Infra["Infrastructure"]
        K["Kafka + Zookeeper"]
        R["Redis\nCache + Locks + Rate Limit + JWT Blacklist"]
        DB["MySQL\n8 separate databases"]
    end

    Client --> GW
    GW --> Auth
    GW --> Services

    CS -- Feign --> INV
    OS -- Feign --> US
    OS -- Feign --> INV

    Services --> K
    K --> Services

    Services --> R
    Services --> DB
```

---

## What Is Already Done vs What Needs to Be Added

### Done ✅
- All 7 services with REST APIs
- Kafka producers in all 7 services (7 topics, event classes)
- Redis cache (`@Cacheable` / `@CacheEvict`) in 6 of 7 services
- Resilience4j (Circuit Breaker, Retry, Bulkhead, TimeLimiter) in all services
- HPA configuration in `k8s/hpa.yaml`
- Kubernetes deployments for all services, Redis, Kafka, MySQL
- Prometheus metrics exposed on all services
- **Redis cart cache fix** — `@Cacheable` on `getCartByUserId` (cart-service)
- **Feign clients** — cart→inventory, order→user, order→inventory
- **Kafka consumers** — payment, invoice, delivery, order (payment + delivery events), inventory (PAYMENT_FAILED release)
- **notification-service** — Kafka-only consumers (log-based email/SMS)
- **Zipkin** — tracing in all services + Zipkin deployment

### Needs to Be Added ❌

| Feature | Where | Priority |
|---------|-------|----------|
| ~~**Feign: cart → inventory**~~ | ~~cart-service~~ | ~~High~~ ✅ |
| ~~**Feign: order → user**~~ | ~~order-service~~ | ~~High~~ ✅ |
| ~~**Feign: order → inventory**~~ | ~~order-service~~ | ~~High~~ ✅ |
| ~~**Kafka consumers**~~ | ~~payment, invoice, delivery, order, inventory, notification~~ | ~~High~~ ✅ |
| ~~**notification-service**~~ | ~~new service~~ | ~~Medium~~ ✅ |
| ~~**Redis cart cache fix**~~ | ~~cart-service~~ | ~~Medium~~ ✅ |
| ~~**Zipkin** distributed tracing~~ | ~~K8s + all services~~ | ~~Low~~ ✅ |
| ~~**auth-service** (OAuth2 + JWT)~~ | auth-service | ~~High~~ ✅ |
| ~~**`@PreAuthorize`** role-based access~~ | all services | ~~Medium~~ ✅ |
| ~~**JWT blacklist** (logout)~~ | auth + business services | ~~Medium~~ ✅ |
| ~~**Redis distributed lock** for `reserveStock`~~ | inventory-service | ~~Medium~~ ✅ |
| ~~**Gateway rate limiter**~~ | api-gateway | ~~Medium~~ ✅ |
| ~~**Dead Letter Queue** for Kafka consumers~~ | all consumer services | ~~Low~~ ✅ |
| ~~**Idempotency** (prevent duplicate payment)~~ | payment-service | ~~Medium~~ ✅ |
| ~~**Transactional outbox + saga compensation**~~ | order, payment, invoice, delivery | ~~High~~ ✅ |
| ~~**Angular UI** (catalog, cart, checkout, admin)~~ | frontend | ~~High~~ ✅ |
| **Redis TTL** on all caches | all services | Medium |
| **`getAllProducts` cache** | inventory-service | Low |
| **Grafana + Prometheus** dashboards (Helm) | K8s infra | Low |
| **Authorization Code + PKCE** | auth + Angular UI | Medium |
| **Stripe / PayPal** payment gateway | payment-service | Medium |
| **shared events-common module** | new Gradle module | Low |
| **kind multi-node cluster** | infra | Low (do last) |
| **Deploy notification-service to K8s** | `k8s/notification-service-deployment.yaml` | Medium |
| **Automated saga E2E tests** | CI | Medium |

### Implementation Order (recommended)

```mermaid
flowchart TD
    A["~~1. Fix Redis cart cache~~ ✅"] --> B
    B["~~2. Feign: cart→inventory\norder→user, order→inventory~~ ✅"] --> C
    C["~~3. Kafka consumers\npayment, invoice, delivery,\norder, inventory~~ ✅"] --> D
    D["~~4. notification-service~~ ✅"] --> E
    E["~~5. auth-service\nOAuth2 + JWT~~ ✅"] --> F
    F["~~6. @PreAuthorize\nJWT blacklist~~ ✅"] --> G
    G["~~7. Redis distributed lock\noutbox + saga compensation~~ ✅"] --> H
    H["~~8. Angular UI~~ ✅"] --> I
    I["9. PKCE + Stripe + saga E2E"] --> J
    J["10. Grafana Helm\n~~Zipkin done~~"] --> K
    K["11. kind multi-node\nscaling tests"]
```
