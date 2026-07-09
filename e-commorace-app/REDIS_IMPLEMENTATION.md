# Redis Implementation in E-Commerce Application

## Table of Contents

1. [Overview](#overview)
2. [Current State — What Is Implemented](#current-state--what-is-implemented)
   - [Redis Server (Infrastructure)](#1-redis-server-infrastructure)
   - [Connection Configuration (All Services)](#2-connection-configuration-all-services)
   - [Spring Cache via Redis — Service by Service](#3-spring-cache-via-redis--service-by-service)
   - [API Gateway — Redis Rate Limiter (Ready but Disabled)](#4-api-gateway--redis-rate-limiter-ready-but-disabled)
3. [How Spring Cache + Redis Works Internally](#how-spring-cache--redis-works-internally)
4. [Known Gap — cart-service Missing @Cacheable](#known-gap--cart-service-missing-cacheable)
5. [Where Redis Can Be Extended (Future Implementations)](#where-redis-can-be-extended-future-implementations)
6. [Redis Key Reference (All Active Cache Keys)](#redis-key-reference-all-active-cache-keys)
7. [How to Verify Redis Is Working](#how-to-verify-redis-is-working)
8. [Common Mistakes and How to Avoid Them](#common-mistakes-and-how-to-avoid-them)

---

## Overview

Redis **is implemented** in this project. It serves two primary purposes today:

| Purpose | Status |
|---------|--------|
| In-memory caching (read-through / cache-aside) for all 7 business services | ✅ Active |
| API Gateway Redis-backed rate limiting | ✅ Enabled (`RequestRateLimiter`) |
| JWT blacklist / logout (Redis) | ✅ `JwtBlacklistServletFilter` on business services |
| Redis distributed lock on `reserveStock` | ✅ `StockLockService` |

Redis is deployed as a single-node pod in Kubernetes and as a named container in Docker Compose. Every microservice connects to it via Spring's cache abstraction (`@EnableCaching`, `@Cacheable`, `@CacheEvict`).

---

## Current State — What Is Implemented

### 1. Redis Server (Infrastructure)

#### Kubernetes — `k8s/redis-deployment.yaml`

```yaml
image: redis:7-alpine
namespace: e-commerce
port: 6379
resources:
  requests: 128Mi / 100m CPU
  limits:  256Mi / 200m CPU
livenessProbe:  redis-cli ping
readinessProbe: redis-cli ping
Service type: ClusterIP (internal only, not exposed outside the cluster)
```

A single Redis pod is deployed in the `e-commerce` namespace. All microservice pods reach it via the Kubernetes service DNS name `redis:6379`.

#### Docker Compose — `docker-compose.yml`

```yaml
redis:
  image: redis:7-alpine
  container_name: redis
  ports:
    - "6379:6379"
```

All 8 services in Docker Compose declare `depends_on: redis`, ensuring Redis starts before any service.

#### Kubernetes ConfigMap — `k8s/configmap.yaml`

```yaml
SPRING_REDIS_HOST: "redis"
SPRING_DATA_REDIS_HOST: "redis"
```

Both keys are present (one for older Spring Data property name, one for the current one) to avoid environment mismatches.

---

### 2. Connection Configuration (All Services)

Every service has the same Redis connection block in `src/main/resources/application.yml`:

```yaml
spring:
  data:
    redis:
      host: ${SPRING_DATA_REDIS_HOST:localhost}
      port: ${SPRING_DATA_REDIS_PORT:6379}
      timeout: 2000ms
      lettuce:
        pool:
          max-active: 8
          max-idle: 8
          min-idle: 0
```

**What each setting means:**

| Setting | Value | Meaning |
|---------|-------|---------|
| `host` | Env var, default `localhost` | Resolved to `redis` in K8s/Docker, `localhost` on developer machine |
| `port` | Env var, default `6379` | Standard Redis port |
| `timeout` | 2000ms | Connection timeout — if Redis is unreachable, the call fails after 2 seconds |
| `lettuce.pool.max-active` | 8 | Maximum connections in the Lettuce connection pool per service instance |
| `lettuce.pool.max-idle` | 8 | Maximum idle connections kept alive |
| `lettuce.pool.min-idle` | 0 | Minimum connections always held open |

**Why Lettuce?** Spring Boot auto-configures Lettuce as the Redis client when `spring-boot-starter-data-redis` is on the classpath. Lettuce is non-blocking and works well with reactive Webflux and standard MVC.

Each service's `build.gradle` declares:
```groovy
implementation 'org.springframework.boot:spring-boot-starter-data-redis'
```
The API Gateway uses the reactive variant:
```groovy
implementation 'org.springframework.boot:spring-boot-starter-data-redis-reactive'
```

---

### 3. Spring Cache via Redis — Service by Service

Every service main class has `@EnableCaching` which activates Spring's cache abstraction. Spring Boot auto-detects Redis on the classpath + connected, and automatically uses Redis as the cache store — no manual `CacheManager` configuration needed.

#### Architecture diagram — how caching works

```mermaid
sequenceDiagram
    participant Client
    participant Service
    participant Redis
    participant MySQL

    Client->>Service: GET /api/orders/5
    Service->>Redis: check key "order-cache::5"
    alt Cache HIT
        Redis-->>Service: return cached OrderDto
        Service-->>Client: 200 OK (fast, no DB query)
    else Cache MISS
        Redis-->>Service: null
        Service->>MySQL: SELECT * FROM orders WHERE id=5
        MySQL-->>Service: Order row
        Service->>Redis: store "order-cache::5" = OrderDto
        Service-->>Client: 200 OK
    end
```

```mermaid
sequenceDiagram
    participant Client
    participant Service
    participant Redis
    participant MySQL

    Client->>Service: PUT /api/orders/5/status (update)
    Service->>MySQL: UPDATE orders SET status=... WHERE id=5
    MySQL-->>Service: success
    Service->>Redis: DELETE "order-cache::5"  (@CacheEvict)
    Service-->>Client: 200 OK

    Note over Redis: Next GET /api/orders/5 will re-fetch from MySQL and re-cache
```

---

#### user-service — `UserService.java`

| Method | Annotation | Cache key | Effect |
|--------|-----------|-----------|--------|
| `getUserById(Long id)` | `@Cacheable("user-cache")` | `user-cache::5` | First call hits MySQL, subsequent calls served from Redis |
| `getUserByUsername(String username)` | `@Cacheable("user-cache")` | `user-cache::john` | Same — keyed by username string |
| `updateUser(Long id, ...)` | `@CacheEvict("user-cache", key="#id")` | deletes `user-cache::5` | Ensures stale data is not served after an update |
| `deleteUser(Long id)` | `@CacheEvict("user-cache", key="#id")` | deletes `user-cache::5` | Removes deleted user from cache |

Cache TTL config (Resilience4j cache config in `application.yml`):
```yaml
resilience4j:
  cache:
    configs:
      default:
        cache-size: 100
        time-to-live: 1m
    instances:
      user-cache:
        base-config: default
```
> **Note:** The `time-to-live: 1m` here is the Resilience4j in-memory cache config, not a Redis TTL. When Redis is the backend (which it is here), TTL is controlled at the Spring Cache level. Currently there is no explicit TTL configured for Redis entries — keys persist until evicted by `@CacheEvict` or until Redis memory pressure triggers LRU eviction.

---

#### order-service — `OrderService.java`

| Method | Annotation | Cache key |
|--------|-----------|-----------|
| `getOrderById(Long id)` | `@Cacheable("order-cache")` | `order-cache::7` |
| `updateOrderStatus(Long id, ...)` | `@CacheEvict("order-cache", key="#id")` | deletes `order-cache::7` |
| `cancelOrder(Long id)` | `@CacheEvict("order-cache", key="#id")` | deletes `order-cache::7` |

---

#### payment-service — `PaymentService.java`

| Method | Annotation | Cache key |
|--------|-----------|-----------|
| `getPaymentById(Long id)` | `@Cacheable("payment-cache")` | `payment-cache::3` |
| `refundPayment(Long id)` | `@CacheEvict("payment-cache", key="#id")` | deletes `payment-cache::3` |

---

#### invoice-service — `InvoiceService.java`

| Method | Annotation | Cache key |
|--------|-----------|-----------|
| `getInvoiceById(Long id)` | `@Cacheable("invoice-cache")` | `invoice-cache::2` |
| `issueInvoice(Long id)` | `@CacheEvict("invoice-cache", key="#id")` | deletes `invoice-cache::2` |
| `markAsPaid(Long id)` | `@CacheEvict("invoice-cache", key="#id")` | deletes `invoice-cache::2` |

---

#### inventory-service — `InventoryService.java`

| Method | Annotation | Cache key |
|--------|-----------|-----------|
| `getProductById(Long id)` | `@Cacheable("inventory-cache")` | `inventory-cache::10` |
| `updateStock(StockUpdateDto dto)` | `@CacheEvict("inventory-cache", key="#stockUpdateDto.productId")` | deletes `inventory-cache::10` |
| `reserveStock(Long productId, ...)` | `@CacheEvict("inventory-cache", key="#productId")` | deletes `inventory-cache::10` |

---

#### delivery-service — `DeliveryService.java`

| Method | Annotation | Cache key |
|--------|-----------|-----------|
| `getDeliveryById(Long id)` | `@Cacheable("delivery-cache")` | `delivery-cache::8` |
| `updateDeliveryStatus(Long id, ...)` | `@CacheEvict("delivery-cache", key="#id")` | deletes `delivery-cache::8` |

---

#### cart-service — `CartService.java` ⚠️ (Partial)

| Method | Annotation | Cache key | Issue |
|--------|-----------|-----------|-------|
| `getCartByUserId(Long userId)` | ❌ None | — | **No `@Cacheable` — always hits MySQL** |
| `addItemToCart(Long userId, ...)` | `@CacheEvict("cart-cache", key="#userId")` | deletes `cart-cache::1` | Evicts a key that was never stored |
| `updateCartItem(Long userId, ...)` | `@CacheEvict("cart-cache", key="#userId")` | deletes `cart-cache::1` | Same |
| `removeItemFromCart(Long userId, ...)` | `@CacheEvict("cart-cache", key="#userId")` | deletes `cart-cache::1` | Same |
| `clearCart(Long userId)` | `@CacheEvict("cart-cache", key="#userId")` | deletes `cart-cache::1` | Same |

See [Known Gap](#known-gap--cart-service-missing-cacheable) for details.

---

### 4. API Gateway — Redis Rate Limiter (Ready but Disabled)

#### What exists

**`api-gateway/src/main/java/com/key/gateway/config/GatewayConfig.java`** — fully implemented:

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

This resolves each request to the caller's IP address, which becomes the rate-limit bucket key in Redis.

**`api-gateway/build.gradle`** — correct dependency present:
```groovy
implementation 'org.springframework.boot:spring-boot-starter-data-redis-reactive'
```

**`api-gateway/src/main/resources/application.yml`** — filter is **enabled**:

```yaml
- name: RequestRateLimiter
  args:
    key-resolver: "#{@userKeyResolver}"
    redis-rate-limiter.replenishRate: 10
    redis-rate-limiter.burstCapacity: 20
```

~~**Why it is commented out:**~~ OAuth2/JWT is implemented; rate limiting is active by IP. Optional future improvement: key resolver by JWT `sub` instead of IP.

| Setting | Value | Meaning |
|---------|-------|---------|
| `replenishRate` | 10 | Sustained requests/sec per IP |
| `burstCapacity` | 20 | Short burst allowance |

---

## How Spring Cache + Redis Works Internally

```mermaid
flowchart TB
    subgraph App["Spring Boot Service"]
        Controller["REST Controller"]
        Service["Service Layer\n@Cacheable / @CacheEvict"]
        CacheManager["RedisCacheManager\n(Spring Boot auto-configured)"]
    end

    subgraph Redis["Redis Pod"]
        KeySpace["Key: order-cache::5\nValue: serialized OrderDto (JSON/binary)\nTTL: none (until evicted)"]
    end

    subgraph MySQL["MySQL Pod"]
        DB["orders table"]
    end

    Controller --> Service
    Service -- "cache miss" --> MySQL
    Service -- "store result" --> CacheManager
    CacheManager --> Redis
    Service -- "cache hit" --> CacheManager
    CacheManager -- "return cached value" --> Service
    Service -- "@CacheEvict on write" --> CacheManager
    CacheManager -- "DEL order-cache::5" --> Redis
```

**Serialization:** Spring Boot auto-configures `GenericJackson2JsonRedisSerializer` when Jackson is on the classpath, meaning cached objects are stored as JSON in Redis. This makes them human-readable with `redis-cli`.

---

## Known Gap — cart-service Missing @Cacheable

### Problem

The `CartService.getCartByUserId()` method does NOT have `@Cacheable`:

```java
// CartService.java — current code (no cache on read)
public CompletableFuture<CartDto> getCartByUserId(Long userId) {
    log.info("Fetching cart for user ID: {}", userId);
    Cart cart = cartRepository.findByUserId(userId)
        .orElseGet(() -> createNewCart(userId));
    return CompletableFuture.completedFuture(cartMapper.toDto(cart));
}
```

But write methods have `@CacheEvict`:

```java
@CacheEvict(value = "cart-cache", key = "#userId")
public CompletableFuture<CartDto> addItemToCart(Long userId, CartItemDto itemDto) { ... }
```

### Impact

- Every `GET /api/carts/{userId}` hits MySQL regardless of how frequently it is called.
- The `@CacheEvict` annotations on write methods evict a key (`cart-cache::1`) that was never stored — they are no-ops.
- Cart data is read on every page load in a shopping UI, making this the highest-frequency read that currently bypasses Redis.

### What needs to change (when implementing)

Add `@Cacheable(value = "cart-cache", key = "#userId")` to `getCartByUserId()`. The existing `@CacheEvict` annotations on write methods will then work correctly.

---

## Where Redis Can Be Extended (Future Implementations)

### Extension 1 — Enable API Gateway Rate Limiting (Quick Win)

**What:** Uncomment the `RequestRateLimiter` filter in `api-gateway/src/main/resources/application.yml`.

**Why:** Protects all downstream services from traffic spikes. A single IP cannot flood the system. Only the gateway needs changing — no service code changes required.

**Impact:** 10 requests/second sustained, 20 burst per IP. Any IP exceeding this receives `429 Too Many Requests`.

**When to do it:** Before going to production or while testing HPA scaling scenarios.

---

### Extension 2 — JWT Token Blacklist / Revocation (After Security Implementation)

**What:** After OAuth2 + JWT is implemented (`SECURITY_IMPLEMENTATION_PLAN.md`), add a Redis store for revoked tokens.

**Why:** JWT tokens are stateless by design — once issued, they are valid until expiry. There is no built-in way to invalidate a token when a user logs out or changes their password. With Redis, a revoked token's `jti` (JWT ID) can be stored with a TTL matching the token's remaining lifetime.

**Where:** New filter in `api-gateway` or inside `auth-service`.

**How it works:**

```mermaid
sequenceDiagram
    participant User
    participant Gateway
    participant Redis
    participant AuthService

    User->>AuthService: POST /auth/logout (Bearer token)
    AuthService->>Redis: SET "revoked::jti:abc123" = "true" EX 3600
    AuthService-->>User: 200 OK — Logged out

    User->>Gateway: GET /api/orders (Bearer token with jti:abc123)
    Gateway->>Redis: GET "revoked::jti:abc123"
    Redis-->>Gateway: "true"
    Gateway-->>User: 401 Unauthorized — Token has been revoked
```

**Redis key pattern:** `revoked::jti:<token-jti-claim>`
**TTL:** Set to the token's remaining `exp` time so the key auto-expires and does not grow unbounded.

---

### Extension 3 — Per-User Rate Limiting (After Security Implementation)

**What:** Change the `KeyResolver` in `GatewayConfig.java` to use the JWT subject (user ID) instead of IP address.

**Why:** IP-based rate limiting is easily bypassed (VPN, proxies, NAT). User-based rate limiting is more accurate and fair — each authenticated user gets their own 10 req/sec quota regardless of their IP.

**When:** After JWT is working in the gateway.

---

### Extension 4 — Product Catalog Cache (inventory-service)

**What:** Add `@Cacheable` to `getAllProducts()` in `InventoryService`.

**Why:** Product listing pages are the most-read endpoint in any e-commerce app. Currently every product list request queries MySQL. With caching and a short TTL (e.g., 5 minutes), the database is queried at most once every 5 minutes for the full product list, regardless of how many users browse the catalog simultaneously.

**Cache key:** `inventory-cache::all` or use `@CachePut` with pagination keys.
**Eviction trigger:** Any `updateStock` or `addProduct` operation.

---

### Extension 5 — Distributed Locks for Stock Operations (inventory-service)

**What:** Use Redis `SET NX EX` (set-if-not-exists with expiry) to create distributed locks around stock reservation.

**Why:** When multiple order-service instances try to reserve stock for the same product simultaneously (e.g., during a flash sale at 100 RPS), two instances can read the same stock count and both succeed — resulting in overselling. A Redis distributed lock ensures only one reservation runs at a time per product.

**How it works:**

```mermaid
sequenceDiagram
    participant OrderA["order-service Instance A"]
    participant OrderB["order-service Instance B"]
    participant Redis
    participant Inventory["inventory DB"]

    OrderA->>Redis: SET lock:product:42 "A" NX EX 5
    Redis-->>OrderA: OK (lock acquired)
    OrderB->>Redis: SET lock:product:42 "B" NX EX 5
    Redis-->>OrderB: nil (lock already held — retry)

    OrderA->>Inventory: check stock (5 available), reserve 2
    Inventory-->>OrderA: reserved
    OrderA->>Redis: DEL lock:product:42 (release lock)
    Redis-->>OrderA: OK

    OrderB->>Redis: SET lock:product:42 "B" NX EX 5
    Redis-->>OrderB: OK (now acquired)
    OrderB->>Inventory: check stock (3 available), reserve 3
    Inventory-->>OrderB: reserved
    OrderB->>Redis: DEL lock:product:42
```

**Where to implement:** `InventoryService.reserveStock()` method.
**Library:** Redisson (Redis-based Java client with Redlock support) or manual `SET NX EX` via `StringRedisTemplate`.

---

### Extension 6 — Spring Session for Multi-Replica Gateway

**What:** Add `spring-session-data-redis` dependency and `@EnableRedisHttpSession`.

**Why:** When HPA scales `api-gateway` to 2+ replicas, a user's session is tied to one pod. If the next request lands on a different pod, the session is lost. Spring Session stores sessions in Redis, making them accessible to all pods.

**When relevant:** Only relevant if the gateway or any service uses server-side sessions. With stateless JWT (implemented), this is NOT needed. Include only if a stateful component is introduced.

---

### Extension 7 — Real-time Analytics / Event Counters

**What:** Use Redis `INCR` or sorted sets to count events in real time — e.g., "number of orders placed in last 60 seconds", "most viewed products today".

**Why:** MySQL aggregate queries for real-time counters are slow under load. Redis can increment a counter atomically in microseconds and expire it automatically with a TTL.

**Example use cases:**
- `INCR orders:placed:2026-05-22` — count daily orders
- `ZADD popular:products <score> <productId>` — rank products by view count
- `INCR user:1:cart:views` — track how many times a user viewed their cart

---

## Redis Key Reference (All Active Cache Keys)

| Key Pattern | Service | Stored Value | Evicted By |
|-------------|---------|--------------|------------|
| `user-cache::<id>` | user-service | `UserDto` JSON | `updateUser`, `deleteUser` |
| `user-cache::<username>` | user-service | `UserDto` JSON | `updateUser`, `deleteUser` |
| `order-cache::<id>` | order-service | `OrderDto` JSON | `updateOrderStatus`, `cancelOrder` |
| `payment-cache::<id>` | payment-service | `PaymentDto` JSON | `refundPayment` |
| `invoice-cache::<id>` | invoice-service | `InvoiceDto` JSON | `issueInvoice`, `markAsPaid` |
| `inventory-cache::<id>` | inventory-service | `ProductDto` JSON | `updateStock`, `reserveStock` |
| `delivery-cache::<id>` | delivery-service | `DeliveryDto` JSON | `updateDeliveryStatus` |
| `cart-cache::<userId>` | cart-service | ❌ Never stored (bug) | `addItem`, `updateItem`, `removeItem`, `clearCart` |

---

## How to Verify Redis Is Working

### Via redis-cli in Kubernetes

```bash
# Get the Redis pod name
kubectl get pods -n e-commerce | grep redis

# Open a shell in the Redis pod
kubectl exec -it <redis-pod-name> -n e-commerce -- redis-cli

# Check all keys currently cached
KEYS *

# Check a specific cached value
GET "order-cache::5"

# Check how many keys are stored
DBSIZE

# Monitor real-time commands as your app calls Redis
MONITOR
```

### Via Docker Compose (local)

```bash
docker exec -it redis redis-cli
KEYS *
GET "user-cache::1"
```

### Expected output after running E2E steps 1–8

After creating a user (`userId=1`) and fetching them:
```
KEYS *
1) "user-cache::1"
2) "user-cache::john"
```

After creating an order (`orderId=1`) and fetching it:
```
1) "order-cache::1"
```

After updating an order:
```
KEYS *
(empty — key was evicted by @CacheEvict)
```

---

## Common Mistakes and How to Avoid Them

| Mistake | Symptom | Fix |
|---------|---------|-----|
| Redis not running | `RedisConnectionException` on startup | Start Redis pod/container first; check `kubectl get pods -n e-commerce` |
| Wrong host env var | Service connects to `localhost:6379` instead of `redis:6379` | Verify `SPRING_DATA_REDIS_HOST=redis` in pod env; check ConfigMap |
| `@Cacheable` on async method | Returns `CompletableFuture<CompletableFuture<Dto>>` — double wrap | Spring Cache with `CompletableFuture` requires Spring 6.1+; verify Boot version |
| Cache not evicted on update | Stale data served after update | Ensure `@CacheEvict` key matches `@Cacheable` key exactly (same field used) |
| `cart-cache` always misses | Every cart request hits MySQL | Add `@Cacheable` to `getCartByUserId` — see Known Gap section |
| Redis memory fills up | `OOM command not allowed` error | Set `maxmemory` and `maxmemory-policy allkeys-lru` in Redis config |
| No TTL on cache entries | Old cached data after data migration | Configure `spring.cache.redis.time-to-live` in `application.yml` |

---

## Summary

```mermaid
flowchart TB
    subgraph Implemented["✅ Currently Implemented"]
        A["Redis Server\nk8s/redis-deployment.yaml\ndocker-compose.yml"]
        B["user-service\n@Cacheable getUserById\n@Cacheable getUserByUsername\n@CacheEvict on write"]
        C["order-service\n@Cacheable getOrderById\n@CacheEvict on update/cancel"]
        D["payment-service\n@Cacheable getPaymentById\n@CacheEvict on refund"]
        E["invoice-service\n@Cacheable getInvoiceById\n@CacheEvict on issue/paid"]
        F["inventory-service\n@Cacheable getProductById\n@CacheEvict on stock update"]
        G["delivery-service\n@Cacheable getDeliveryById\n@CacheEvict on status update"]
    end

    subgraph Partial["⚠️ Partial / Open"]
        H["cart-service\n@CacheEvict on writes only\nMissing @Cacheable on read"]
        L["inventory-service\ngetAllProducts list\nnot cached"]
        K["Per-user gateway rate limit\nIP-based today"]
    end

    subgraph Implemented2["✅ Also Implemented (June 2026)"]
        I["api-gateway\nRedis RequestRateLimiter\nenabled on all routes"]
        J["JWT Token Blacklist\nlogout via Redis"]
        M["Distributed Locks\nStockLockService on reserveStock"]
    end

    subgraph Future["❌ Not Yet Implemented"]
        N["Spring Session\nMulti-replica sessions"]
        O["Real-time Counters\nOrder/view analytics"]
    end
```
