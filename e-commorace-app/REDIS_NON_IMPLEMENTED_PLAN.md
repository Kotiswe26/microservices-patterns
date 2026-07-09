# Redis — Non-Implemented Parts: Step-by-Step Implementation Plan

> **Scope:** Redis features **not yet fully implemented**. Completed items are ~~struck through~~ below.  
> Already-implemented parts are documented in `REDIS_IMPLEMENTATION.md`.

**Last updated:** June 2026

---

## Summary of What Needs to Be Done

| # | Feature | Service / File | Effort | Status |
|---|---------|---------------|--------|--------|
| 1 | Fix cart-service — add `@Cacheable` to `getCartByUserId` | `cart-service` | Small | Open |
| 2 | Add `@Cacheable` to `getAllProducts` (product catalog list) | `inventory-service` | Small | Open |
| 3 | Add Redis TTL config to all service `application.yml` files | All services | Config | 🟡 Partial |
| 4 | ~~Enable API Gateway Redis Rate Limiter for all routes~~ | `api-gateway` | Config | ✅ Done |
| 5 | ~~Add Distributed Lock for `reserveStock`~~ | `inventory-service` | Medium | ✅ `StockLockService` |
| 6 | ~~JWT Token Blacklist (logout)~~ | business services + auth | Medium | ✅ Done |

---

## Implementation Order (recommended)

```mermaid
flowchart TD
    A["Step 1\nFix cart-service @Cacheable"]
    B["Step 2\nAdd getAllProducts cache"]
    C["Step 3\nAdd Redis TTL config\n(audit all services)"]
    D["~~Step 4\nEnable Gateway Rate Limiter~~ ✅"]
    E["~~Step 5\nDistributed Lock for reserveStock~~ ✅"]
    F["~~Step 6\nJWT Token Blacklist~~ ✅"]

    A --> C
    B --> C
    C --> D

    style D fill:#cfc,stroke:#333
    style E fill:#cfc,stroke:#333
    style F fill:#cfc,stroke:#333
```

---

## Step 1 — Fix cart-service: Add `@Cacheable` to `getCartByUserId`

### Problem

`CartService.getCartByUserId()` has no `@Cacheable`. All 4 write methods have `@CacheEvict(value = "cart-cache", key = "#userId")` — but they evict a key that is never stored. This means:
- Every cart page load hits MySQL.
- The 4 `@CacheEvict` lines on write methods are currently no-ops (evicting nothing).

### File to Change

```
cart-service/src/main/java/com/key/cartservice/service/CartService.java
```

### Current code (lines 52–62)

```java
@Transactional
@CircuitBreaker(name = "cart-service", fallbackMethod = "getCartFallback")
@Retry(name = "cart-service")
@Bulkhead(name = "cart-service")
@TimeLimiter(name = "cart-service")
public CompletableFuture<CartDto> getCartByUserId(Long userId) {
    log.info("Fetching cart for user ID: {}", userId);
    Cart cart = cartRepository.findByUserId(userId)
        .orElseGet(() -> createNewCart(userId));
    return CompletableFuture.completedFuture(cartMapper.toDto(cart));
}
```

### Change required — add one annotation

```java
@Transactional
@Cacheable(value = "cart-cache", key = "#userId")      // <-- ADD THIS LINE
@CircuitBreaker(name = "cart-service", fallbackMethod = "getCartFallback")
@Retry(name = "cart-service")
@Bulkhead(name = "cart-service")
@TimeLimiter(name = "cart-service")
public CompletableFuture<CartDto> getCartByUserId(Long userId) {
    log.info("Fetching cart for user ID: {}", userId);
    Cart cart = cartRepository.findByUserId(userId)
        .orElseGet(() -> createNewCart(userId));
    return CompletableFuture.completedFuture(cartMapper.toDto(cart));
}
```

### No other changes needed

- `@EnableCaching` is already on `CartServiceApplication.java` (line 17).
- `spring-boot-starter-data-redis` is already in `cart-service/build.gradle` (line 23).
- The cache instance `cart-cache` is already declared in `cart-service/src/main/resources/application.yml` (lines 100–107).
- The 4 existing `@CacheEvict` annotations on write methods will now work correctly because the key `cart-cache::{userId}` will actually exist.

### How cache+evict flow works after this fix

```mermaid
sequenceDiagram
    participant Client
    participant CartService
    participant Redis
    participant MySQL

    Client->>CartService: GET /api/carts/1
    CartService->>Redis: GET cart-cache::1
    Note over Redis: Cache MISS (first call)
    CartService->>MySQL: SELECT * FROM carts WHERE user_id=1
    MySQL-->>CartService: Cart row + items
    CartService->>Redis: SET cart-cache::1 = CartDto JSON
    CartService-->>Client: 200 OK CartDto

    Client->>CartService: GET /api/carts/1 (again)
    CartService->>Redis: GET cart-cache::1
    Note over Redis: Cache HIT
    Redis-->>CartService: CartDto JSON
    CartService-->>Client: 200 OK CartDto (no DB query)

    Client->>CartService: POST /api/carts/1/items (add item)
    CartService->>MySQL: INSERT cart_items
    CartService->>Redis: DEL cart-cache::1  (@CacheEvict)
    CartService-->>Client: 200 OK

    Client->>CartService: GET /api/carts/1
    CartService->>Redis: GET cart-cache::1
    Note over Redis: Cache MISS (was evicted)
    CartService->>MySQL: SELECT fresh data
    CartService->>Redis: SET cart-cache::1 = fresh CartDto
    CartService-->>Client: 200 OK fresh data
```

### Verify after implementation

```bash
# Connect to Redis pod
kubectl exec -it <redis-pod> -n e-commerce -- redis-cli

# Call GET cart for user 1 via Postman first, then:
KEYS *
# Expected: "cart-cache::1" is present

# Call add/update/remove item via Postman, then:
KEYS *
# Expected: "cart-cache::1" is gone (evicted)
```

---

## Step 2 — Add `@Cacheable` to `getAllProducts` in inventory-service

### Problem

`InventoryService.getAllProducts()` has no `@Cacheable`. It runs `productRepository.findAll()` on every call — a full table scan query every time any user browses the product catalog.

### File to Change

```
inventory-service/src/main/java/com/key/inventoryservice/service/InventoryService.java
```

### Current code (lines 159–170)

```java
@CircuitBreaker(name = "inventory-service", fallbackMethod = "getAllProductsFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<List<ProductDto>> getAllProducts() {
    log.info("Fetching all products");
    List<Product> products = productRepository.findAll();
    List<ProductDto> productDtos = products.stream()
        .map(productMapper::toDto)
        .collect(Collectors.toList());
    return CompletableFuture.completedFuture(productDtos);
}
```

### Change required — add one annotation

```java
@Cacheable(value = "inventory-cache", key = "'all-products'")    // <-- ADD THIS LINE
@CircuitBreaker(name = "inventory-service", fallbackMethod = "getAllProductsFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<List<ProductDto>> getAllProducts() {
    log.info("Fetching all products");
    List<Product> products = productRepository.findAll();
    List<ProductDto> productDtos = products.stream()
        .map(productMapper::toDto)
        .collect(Collectors.toList());
    return CompletableFuture.completedFuture(productDtos);
}
```

> **Why `key = "'all-products'"`?**
> `getAllProducts()` takes no parameters, so Spring cannot derive a key automatically.
> We use a string literal `'all-products'` (single quotes inside double quotes is Spring SpEL syntax for string constant).
> This stores the full list under the key `inventory-cache::all-products`.

### Also add `@CacheEvict` to `createProduct` method

When a new product is created, the `all-products` list cache becomes stale. Add a `@CacheEvict` to invalidate it:

```
inventory-service/src/main/java/com/key/inventoryservice/service/InventoryService.java
```

#### Current `createProduct` method (lines 52–81)

```java
@Transactional
@CircuitBreaker(name = "inventory-service", fallbackMethod = "createProductFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<ProductDto> createProduct(CreateProductDto createProductDto) { ... }
```

#### Change required

```java
@Transactional
@CacheEvict(value = "inventory-cache", key = "'all-products'")   // <-- ADD THIS LINE
@CircuitBreaker(name = "inventory-service", fallbackMethod = "createProductFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<ProductDto> createProduct(CreateProductDto createProductDto) { ... }
```

### No other changes needed

- `@EnableCaching` is already on `InventoryServiceApplication.java` (line 17).
- `spring-boot-starter-data-redis` is already in `inventory-service/build.gradle` (line 23).
- Cache instance `inventory-cache` is already in `inventory-service/src/main/resources/application.yml` (lines 100–107).

### Verify after implementation

```bash
kubectl exec -it <redis-pod> -n e-commerce -- redis-cli

# Call GET /api/inventory via Postman, then:
KEYS *
# Expected: "inventory-cache::all-products" is present

# Call POST /api/inventory (create product) via Postman, then:
KEYS *
# Expected: "inventory-cache::all-products" is gone (evicted)
```

---

## Step 3 — Add Redis TTL to All Service `application.yml` Files

### Problem

Currently no TTL (time-to-live) is set on cached keys at the Redis level. Without TTL:
- A cached user profile or product record could be served from Redis for days/weeks if `@CacheEvict` is missed or if a direct database change occurs (e.g., admin DB update bypassing the service).
- Redis memory grows without a safety net.

### What to Add

Add `spring.cache.redis` configuration to every service's `application.yml`. This configures Spring's `RedisCacheManager` to apply TTL automatically to every key it stores.

### Files to Change (same block in all 7 services)

```
user-service/src/main/resources/application.yml
cart-service/src/main/resources/application.yml
order-service/src/main/resources/application.yml
payment-service/src/main/resources/application.yml
invoice-service/src/main/resources/application.yml
inventory-service/src/main/resources/application.yml
delivery-service/src/main/resources/application.yml
```

### Change required — add under `spring:` block

In each service's `application.yml`, inside the `spring:` section, add:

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
  cache:                          # <-- ADD THIS ENTIRE BLOCK
    type: redis
    redis:
      time-to-live: 300000        # 5 minutes in milliseconds
      cache-null-values: false    # do not cache null results
      use-key-prefix: true        # prefix keys with cache name (already the default)
```

### TTL values per service (recommended)

| Service | Cache name | Recommended TTL | Reason |
|---------|-----------|-----------------|--------|
| user-service | user-cache | 5 min (300000ms) | User data changes rarely |
| cart-service | cart-cache | 2 min (120000ms) | Cart changes frequently during shopping |
| order-service | order-cache | 10 min (600000ms) | Orders change status slowly after creation |
| payment-service | payment-cache | 10 min (600000ms) | Payments rarely change after creation |
| invoice-service | invoice-cache | 10 min (600000ms) | Invoices are mostly immutable |
| inventory-service | inventory-cache | 2 min (120000ms) | Stock changes frequently |
| delivery-service | delivery-cache | 5 min (300000ms) | Delivery status changes occasionally |

> **Note:** TTL does not replace `@CacheEvict`. Think of TTL as a safety net that clears stale
> data even if an eviction annotation is ever missed. `@CacheEvict` is the primary invalidation mechanism.

### No dependency changes needed

`spring-boot-starter-data-redis` is already present in every service's `build.gradle`.
Adding `spring.cache.type: redis` in YAML is enough — Spring Boot auto-configures `RedisCacheManager`.

---

## ~~Step 4 — Enable Redis Rate Limiter in API Gateway~~ ✅ Done (June 2026)

### ~~Problem~~

~~The `RequestRateLimiter` filter is commented out...~~ **Enabled** in `api-gateway/src/main/resources/application.yml` for all routes.

### ~~File to Change~~

No action required — see active `RequestRateLimiter` blocks in gateway YAML.

### ~~Current state~~ (historical — was commented)

```yaml
- id: user-service
  uri: http://user-service:8081
  predicates:
    - Path=/api/users/**
  filters:
    - name: CircuitBreaker
      args:
        name: user-service
        fallbackUri: forward:/fallback/user-service
    - name: Retry
      args:
        retries: 3
        statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE
        methods: GET,POST
        backoff:
          firstBackoff: 10ms
          maxBackoff: 50ms
          factor: 2
    # - name: RequestRateLimiter         <-- COMMENTED OUT
    #   args:
    #     key-resolver: "#{@userKeyResolver}"
    #     redis-rate-limiter.replenishRate: 10
    #     redis-rate-limiter.burstCapacity: 20
```

### Change required — uncomment for all 7 routes

For each route, uncomment the `RequestRateLimiter` block. The final state for every route should look like this:

```yaml
- name: RequestRateLimiter
  args:
    key-resolver: "#{@userKeyResolver}"
    redis-rate-limiter.replenishRate: 10
    redis-rate-limiter.burstCapacity: 20
```

### All 7 routes that need the same change

| Route id | Path | Line range (approx) |
|----------|------|---------------------|
| user-service | `/api/users/**` | ~33–37 |
| cart-service | `/api/carts/**` | No rate limiter block present — needs to be added |
| order-service | `/api/orders/**` | No rate limiter block present — needs to be added |
| payment-service | `/api/payments/**` | No rate limiter block present — needs to be added |
| invoice-service | `/api/invoices/**` | No rate limiter block present — needs to be added |
| inventory-service | `/api/inventory/**` | No rate limiter block present — needs to be added |
| delivery-service | `/api/delivery/**` | No rate limiter block present — needs to be added |

> **Note:** The commented-out block only exists on the `user-service` route. For all other 6 routes,
> the `RequestRateLimiter` filter block must be **added** (not uncommented). Add the same 5-line
> block to the `filters:` list of each route.

### Full updated user-service route (example after change)

```yaml
- id: user-service
  uri: http://user-service:8081
  predicates:
    - Path=/api/users/**
  filters:
    - name: CircuitBreaker
      args:
        name: user-service
        fallbackUri: forward:/fallback/user-service
    - name: Retry
      args:
        retries: 3
        statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE
        methods: GET,POST
        backoff:
          firstBackoff: 10ms
          maxBackoff: 50ms
          factor: 2
    - name: RequestRateLimiter            # <-- UNCOMMENTED
      args:
        key-resolver: "#{@userKeyResolver}"
        redis-rate-limiter.replenishRate: 10
        redis-rate-limiter.burstCapacity: 20
```

### Full updated cart-service route (example — block added fresh)

```yaml
- id: cart-service
  uri: http://cart-service:8082
  predicates:
    - Path=/api/carts/**
  filters:
    - name: CircuitBreaker
      args:
        name: cart-service
        fallbackUri: forward:/fallback/cart-service
    - name: Retry
      args:
        retries: 3
        statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE
        methods: GET,POST,PUT,DELETE
        backoff:
          firstBackoff: 10ms
          maxBackoff: 50ms
          factor: 2
    - name: RequestRateLimiter            # <-- ADDED
      args:
        key-resolver: "#{@userKeyResolver}"
        redis-rate-limiter.replenishRate: 10
        redis-rate-limiter.burstCapacity: 20
```

Apply the same pattern to order-service, payment-service, invoice-service, inventory-service, and delivery-service routes.

### How it works after enabling

```mermaid
flowchart LR
    C1["Client A\nIP: 10.0.0.1"]
    C2["Client B\nIP: 10.0.0.2"]
    GW["API Gateway\nRequestRateLimiter filter"]
    R["Redis\nToken Buckets"]
    SVC["Downstream Services"]

    C1 -- "Request 1-10/sec" --> GW
    C2 -- "Request 1-10/sec" --> GW
    GW -- "EVAL lua\nkey=10.0.0.1" --> R
    GW -- "EVAL lua\nkey=10.0.0.2" --> R
    R -- "tokens OK" --> GW
    GW -- "Forward" --> SVC

    C1x["Client A — 11th req/sec"]
    C1x -- "Request" --> GW
    GW -- "tokens=0 for 10.0.0.1" --> R
    R -- "denied" --> GW
    GW -- "429 Too Many Requests" --> C1x
```

| Setting | Value | Meaning |
|---------|-------|---------|
| `replenishRate` | 10 | Max sustained requests per second per IP |
| `burstCapacity` | 20 | Max burst (short spike allowed) per IP |
| `key-resolver` | IP address | Each IP gets its own bucket in Redis |

### No dependency changes needed

`spring-boot-starter-data-redis-reactive` and `spring-cloud-starter-gateway` are already in `api-gateway/build.gradle`. The `KeyResolver` bean `userKeyResolver()` is already in `GatewayConfig.java`. Only YAML changes are required.

### Verify after enabling

```bash
# Send 25 rapid requests to any route in < 1 second
for i in {1..25}; do curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/api/users/1; done

# Expected output: first 20 return 200, requests 21-25 return 429
```

---

## ~~Step 5 — Distributed Lock for `reserveStock` in inventory-service~~ ✅ Done (June 2026)

> **Implemented:** `StockLockService` (Redisson) wraps `reserveStock` in `InventoryService`. See `inventory-service/.../service/StockLockService.java`. Body below is historical reference.

### Problem

When HPA scales `inventory-service` to 2+ replicas, concurrent order placements for the same product
can cause a **race condition**:

```
Instance A reads: product 10 has 5 units available
Instance B reads: product 10 has 5 units available (same moment)
Instance A reserves 3 → saves 2 available
Instance B reserves 4 → saves 1 available   ← but actual should be -2 (oversell!)
```

MySQL transactions alone prevent the final save from corrupting data at the DB level, but two threads
reading the same available quantity before either writes creates overselling.

### Files to Change

**1. New file:**
```
inventory-service/src/main/java/com/key/inventoryservice/config/RedisLockConfig.java
```

**2. Existing file:**
```
inventory-service/src/main/java/com/key/inventoryservice/service/InventoryService.java
```

**3. `inventory-service/build.gradle`** — add Redisson dependency.

### Change 1 — Add Redisson dependency to `inventory-service/build.gradle`

#### Current `build.gradle` dependencies block

```groovy
dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-data-jpa'
    implementation 'org.springframework.boot:spring-boot-starter-web'
    implementation 'org.springframework.boot:spring-boot-starter-validation'
    implementation 'org.springframework.boot:spring-boot-starter-actuator'
    implementation 'org.springframework.kafka:spring-kafka'
    implementation 'org.springframework.boot:spring-boot-starter-data-redis'
    implementation 'io.github.resilience4j:resilience4j-spring-boot3:2.1.0'
    implementation 'io.micrometer:micrometer-tracing-bridge-brave'
    implementation 'org.springframework.cloud:spring-cloud-starter-openfeign'
    runtimeOnly 'com.mysql:mysql-connector-j'
    compileOnly 'org.projectlombok:lombok'
    annotationProcessor 'org.projectlombok:lombok'
    testImplementation 'org.springframework.boot:spring-boot-starter-test'
    testImplementation 'org.springframework.kafka:spring-kafka-test'
}
```

#### Change required — add one line

```groovy
dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-data-jpa'
    implementation 'org.springframework.boot:spring-boot-starter-web'
    implementation 'org.springframework.boot:spring-boot-starter-validation'
    implementation 'org.springframework.boot:spring-boot-starter-actuator'
    implementation 'org.springframework.kafka:spring-kafka'
    implementation 'org.springframework.boot:spring-boot-starter-data-redis'
    implementation 'org.redisson:redisson-spring-boot-starter:3.25.2'   // <-- ADD THIS
    implementation 'io.github.resilience4j:resilience4j-spring-boot3:2.1.0'
    implementation 'io.micrometer:micrometer-tracing-bridge-brave'
    implementation 'org.springframework.cloud:spring-cloud-starter-openfeign'
    runtimeOnly 'com.mysql:mysql-connector-j'
    compileOnly 'org.projectlombok:lombok'
    annotationProcessor 'org.projectlombok:lombok'
    testImplementation 'org.springframework.boot:spring-boot-starter-test'
    testImplementation 'org.springframework.kafka:spring-kafka-test'
}
```

> **Why Redisson?** Redisson is a Java Redis client that implements the Redlock distributed lock
> algorithm correctly — it handles lock expiry, automatic release on failure, and re-entrant
> locking. Using raw `StringRedisTemplate SET NX EX` manually is error-prone. Redisson is the
> production-standard approach.

### Change 2 — Create new config file: `RedisLockConfig.java`

**File path:**
```
inventory-service/src/main/java/com/key/inventoryservice/config/RedisLockConfig.java
```

**Full file content:**

```java
package com.key.inventoryservice.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedisLockConfig {

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private int redisPort;

    @Bean
    public RedissonClient redissonClient() {
        Config config = new Config();
        config.useSingleServer()
              .setAddress("redis://" + redisHost + ":" + redisPort)
              .setConnectionMinimumIdleSize(1)
              .setConnectionPoolSize(4);
        return Redisson.create(config);
    }
}
```

**What this does:** Creates a `RedissonClient` bean pointing to the same Redis server already
configured in `application.yml`. Redisson operates alongside the existing Lettuce client — both
can connect to the same Redis simultaneously.

### Change 3 — Update `reserveStock` in `InventoryService.java`

**File path:**
```
inventory-service/src/main/java/com/key/inventoryservice/service/InventoryService.java
```

#### Add `RedissonClient` injection (to the class field declarations, after line 44)

Current class fields:
```java
private final ProductRepository productRepository;
private final ProductMapper productMapper;
private final InventoryEventProducer inventoryEventProducer;
```

After change:
```java
private final ProductRepository productRepository;
private final ProductMapper productMapper;
private final InventoryEventProducer inventoryEventProducer;
private final RedissonClient redissonClient;    // <-- ADD THIS (Lombok @RequiredArgsConstructor injects it)
```

Also add the import at the top of the file:
```java
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import java.util.concurrent.TimeUnit;
```

#### Current `reserveStock` method (lines 264–297)

```java
@Transactional
@CacheEvict(value = "inventory-cache", key = "#productId")
@CircuitBreaker(name = "inventory-service", fallbackMethod = "reserveStockFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<ProductDto> reserveStock(Long productId, Integer quantity) {
    log.info("Reserving stock for product ID: {}, quantity: {}", productId, quantity);
    Product product = productRepository.findById(productId)
        .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + productId));

    if (product.getAvailableQuantity() < quantity) {
        throw new IllegalArgumentException("Insufficient stock available for reservation");
    }

    product.setAvailableQuantity(product.getAvailableQuantity() - quantity);
    product.setReservedQuantity(product.getReservedQuantity() + quantity);
    Product updatedProduct = productRepository.save(product);

    InventoryEvent event = InventoryEvent.builder()
        .eventId(UUID.randomUUID().toString())
        .eventType("STOCK_RESERVED")
        .productId(updatedProduct.getId())
        .sku(updatedProduct.getSku())
        .quantity(quantity)
        .availableQuantity(updatedProduct.getAvailableQuantity())
        .timestamp(LocalDateTime.now())
        .build();
    inventoryEventProducer.publishInventoryEvent(event);

    log.info("Stock reserved successfully");
    return CompletableFuture.completedFuture(productMapper.toDto(updatedProduct));
}
```

#### Updated `reserveStock` method (after change)

```java
@Transactional
@CacheEvict(value = "inventory-cache", key = "#productId")
@CircuitBreaker(name = "inventory-service", fallbackMethod = "reserveStockFallback")
@Retry(name = "inventory-service")
@Bulkhead(name = "inventory-service")
@TimeLimiter(name = "inventory-service")
public CompletableFuture<ProductDto> reserveStock(Long productId, Integer quantity) {
    String lockKey = "lock:stock:" + productId;           // Redis key for this product's lock
    RLock lock = redissonClient.getLock(lockKey);

    try {
        boolean acquired = lock.tryLock(5, 10, TimeUnit.SECONDS); // wait 5s, hold max 10s
        if (!acquired) {
            throw new IllegalStateException("Could not acquire stock lock for product " + productId);
        }

        log.info("Reserving stock for product ID: {}, quantity: {}", productId, quantity);
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + productId));

        if (product.getAvailableQuantity() < quantity) {
            throw new IllegalArgumentException("Insufficient stock available for reservation");
        }

        product.setAvailableQuantity(product.getAvailableQuantity() - quantity);
        product.setReservedQuantity(product.getReservedQuantity() + quantity);
        Product updatedProduct = productRepository.save(product);

        InventoryEvent event = InventoryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("STOCK_RESERVED")
            .productId(updatedProduct.getId())
            .sku(updatedProduct.getSku())
            .quantity(quantity)
            .availableQuantity(updatedProduct.getAvailableQuantity())
            .timestamp(LocalDateTime.now())
            .build();
        inventoryEventProducer.publishInventoryEvent(event);

        log.info("Stock reserved successfully");
        return CompletableFuture.completedFuture(productMapper.toDto(updatedProduct));

    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Stock reservation interrupted for product " + productId, e);
    } finally {
        if (lock.isHeldByCurrentThread()) {
            lock.unlock();                                 // always release lock
        }
    }
}
```

### How the distributed lock works

```mermaid
sequenceDiagram
    participant A["inventory-service\nPod A"]
    participant B["inventory-service\nPod B"]
    participant R["Redis\nlock:stock:10"]
    participant DB["MySQL\nproducts"]

    A->>R: tryLock("lock:stock:10") wait=5s hold=10s
    R-->>A: ACQUIRED ✅
    B->>R: tryLock("lock:stock:10") wait=5s hold=10s
    Note over R: Key already held by A — B waits up to 5s

    A->>DB: findById(10) — reads 5 available
    A->>DB: save: available=2, reserved=3
    A->>R: unlock("lock:stock:10")
    R-->>A: Released

    R-->>B: ACQUIRED ✅ (now available)
    B->>DB: findById(10) — reads 2 available (fresh!)
    B->>DB: save: available=0, reserved=5 (if qty=2)
    B->>R: unlock("lock:stock:10")
```

### Lock parameters explained

| Parameter | Value | Meaning |
|-----------|-------|---------|
| `waitTime` | 5 seconds | How long to wait to acquire the lock before giving up with exception |
| `leaseTime` | 10 seconds | Maximum time the lock is held — auto-released even if the JVM crashes |
| Lock key | `lock:stock:{productId}` | Per-product lock — different products don't block each other |

---

## ~~Step 6 — JWT Token Blacklist (After Security Implementation)~~ ✅ Done (June 2026)

> **Implemented:** `TokenBlacklistService` in auth-service; `JwtBlacklistFilter` on gateway; `JwtBlacklistServletFilter` on business services. Body below is historical reference.

> ~~**Prerequisite:** Complete Phases 1–3 of `SECURITY_IMPLEMENTATION_PLAN.md` first.~~  
> ~~This step requires `auth-service` to be created and JWT tokens to be issued.~~ ✅ Prerequisites met.

### Problem

JWT tokens are stateless. Once issued, a token remains valid until its `exp` (expiry) time
regardless of logout or password change. Without a blacklist:
- A logged-out user's token can still access APIs until it expires.
- A compromised token cannot be revoked.

### Files to Change

**New file:**
```
auth-service/src/main/java/com/key/authservice/service/TokenBlacklistService.java
```

**New file:**
```
auth-service/src/main/java/com/key/authservice/controller/AuthController.java
  (add logout endpoint to existing controller)
```

**Existing file:**
```
api-gateway/src/main/java/com/key/gateway/filter/JwtBlacklistFilter.java  (new filter)
```

**Existing file:**
```
auth-service/build.gradle  (add spring-boot-starter-data-redis if not present)
```

### Change 1 — `TokenBlacklistService.java` (new file in auth-service)

```java
package com.key.authservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenBlacklistService {

    private static final String BLACKLIST_PREFIX = "blacklist:jti:";

    private final StringRedisTemplate redisTemplate;

    /**
     * Adds a JWT token ID to the blacklist with TTL matching the token's remaining lifetime.
     *
     * @param jti         the JWT ID claim (unique per token)
     * @param ttlSeconds  remaining seconds until the token expires
     */
    public void blacklistToken(String jti, long ttlSeconds) {
        String key = BLACKLIST_PREFIX + jti;
        redisTemplate.opsForValue().set(key, "revoked", Duration.ofSeconds(ttlSeconds));
        log.info("Token blacklisted: jti={}, TTL={}s", jti, ttlSeconds);
    }

    /**
     * Checks if a token has been blacklisted.
     *
     * @param jti  the JWT ID claim
     * @return true if blacklisted, false if valid
     */
    public boolean isBlacklisted(String jti) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(BLACKLIST_PREFIX + jti));
    }
}
```

### Change 2 — Logout endpoint in `AuthController.java`

Add this method to the existing auth controller:

```java
@PostMapping("/logout")
public ResponseEntity<Void> logout(@RequestHeader("Authorization") String authHeader) {
    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
        return ResponseEntity.badRequest().build();
    }
    String token = authHeader.substring(7);

    // Decode the JWT to extract jti and exp claims (no validation needed — just parsing)
    Claims claims = Jwts.parserBuilder()
        .setSigningKey(jwtSecretKey)
        .build()
        .parseClaimsJws(token)
        .getBody();

    String jti = claims.getId();
    long expiry = claims.getExpiration().getTime();
    long now = System.currentTimeMillis();
    long ttlSeconds = (expiry - now) / 1000;

    if (ttlSeconds > 0) {
        tokenBlacklistService.blacklistToken(jti, ttlSeconds);
    }

    return ResponseEntity.noContent().build();
}
```

### Change 3 — JWT Blacklist Check Filter in API Gateway

**New file:**
```
api-gateway/src/main/java/com/key/gateway/filter/JwtBlacklistFilter.java
```

```java
package com.key.gateway.filter;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtBlacklistFilter implements GlobalFilter, Ordered {

    private static final String BLACKLIST_PREFIX = "blacklist:jti:";

    private final ReactiveStringRedisTemplate redisTemplate;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String authHeader = exchange.getRequest().getHeaders().getFirst("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return chain.filter(exchange);
        }

        String token = authHeader.substring(7);
        String jti = extractJti(token);  // parse JWT claims without full validation

        if (jti == null) {
            return chain.filter(exchange);
        }

        return redisTemplate.hasKey(BLACKLIST_PREFIX + jti)
            .flatMap(blacklisted -> {
                if (Boolean.TRUE.equals(blacklisted)) {
                    log.warn("Rejected blacklisted token jti={}", jti);
                    exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                    return exchange.getResponse().setComplete();
                }
                return chain.filter(exchange);
            });
    }

    @Override
    public int getOrder() {
        return -100;  // run before route filters
    }

    private String extractJti(String token) {
        try {
            // decode base64 JWT payload (no signature verification — gateway verifies separately)
            String[] parts = token.split("\\.");
            if (parts.length != 3) return null;
            String payload = new String(java.util.Base64.getUrlDecoder().decode(parts[1]));
            // simple jti extraction — replace with Jackson ObjectMapper in real implementation
            int jtiStart = payload.indexOf("\"jti\":\"") + 7;
            int jtiEnd = payload.indexOf("\"", jtiStart);
            if (jtiStart < 7 || jtiEnd < 0) return null;
            return payload.substring(jtiStart, jtiEnd);
        } catch (Exception e) {
            log.error("Failed to extract jti from token", e);
            return null;
        }
    }
}
```

### Change 4 — Add `spring-boot-starter-data-redis` to `auth-service/build.gradle`

When `auth-service` is created as part of `SECURITY_IMPLEMENTATION_PLAN.md`, add:

```groovy
implementation 'org.springframework.boot:spring-boot-starter-data-redis'
```

And add Redis connection config to `auth-service/src/main/resources/application.yml`:

```yaml
spring:
  data:
    redis:
      host: ${SPRING_DATA_REDIS_HOST:localhost}
      port: ${SPRING_DATA_REDIS_PORT:6379}
      timeout: 2000ms
      lettuce:
        pool:
          max-active: 4
          max-idle: 4
          min-idle: 0
```

### Logout flow after implementation

```mermaid
sequenceDiagram
    participant User
    participant Gateway["API Gateway\nJwtBlacklistFilter"]
    participant Redis["Redis\nblacklist store"]
    participant Auth["auth-service\n/logout"]

    User->>Gateway: POST /auth/logout (Bearer eyJ...)
    Gateway->>Auth: forward (not a blacklisted jti yet)
    Auth->>Redis: SET blacklist:jti:abc123 "revoked" EX 1800
    Redis-->>Auth: OK
    Auth-->>Gateway: 204 No Content
    Gateway-->>User: 204 No Content (logged out)

    Note over User: User tries to use old token
    User->>Gateway: GET /api/orders (Bearer eyJ... same token)
    Gateway->>Redis: hasKey blacklist:jti:abc123
    Redis-->>Gateway: true
    Gateway-->>User: 401 Unauthorized (token revoked)
```

---

## File Change Summary

| # | Step | File | Change Type |
|---|------|------|-------------|
| 1 | Fix cart cache | `cart-service/.../service/CartService.java` | Add 1 annotation |
| 2a | Product list cache | `inventory-service/.../service/InventoryService.java` | Add 1 annotation on `getAllProducts` |
| 2b | Product list cache eviction | `inventory-service/.../service/InventoryService.java` | Add 1 annotation on `createProduct` |
| 3 | Redis TTL | `*/src/main/resources/application.yml` × 7 | Add `spring.cache.redis` block to each |
| 4 | Gateway rate limiter | `api-gateway/.../resources/application.yml` | Uncomment or add 5-line block × 7 routes |
| 5a | Distributed lock dependency | `inventory-service/build.gradle` | Add 1 Redisson line |
| 5b | Distributed lock config | `inventory-service/.../config/RedisLockConfig.java` | New file |
| 5c | Distributed lock logic | `inventory-service/.../service/InventoryService.java` | Update `reserveStock` method |
| 6a | JWT blacklist service | `auth-service/.../service/TokenBlacklistService.java` | New file (after security plan) |
| 6b | Logout endpoint | `auth-service/.../controller/AuthController.java` | Add method |
| 6c | Gateway blacklist filter | `api-gateway/.../filter/JwtBlacklistFilter.java` | New file |
| 6d | Auth service Redis config | `auth-service/build.gradle` + `application.yml` | Add dependency + YAML block |

---

## Verification Checklist

### After Step 1 (cart-service cache fix)

- [ ] Call `GET /api/carts/{userId}` → check `KEYS *` in redis-cli shows `cart-cache::{userId}`
- [ ] Call `POST /api/carts/{userId}/items` → check `KEYS *` shows `cart-cache::{userId}` is gone
- [ ] Call `GET /api/carts/{userId}` again → confirm key is back (re-cached)

### After Step 2 (getAllProducts cache)

- [ ] Call `GET /api/inventory` → check `KEYS *` shows `inventory-cache::all-products`
- [ ] Call `POST /api/inventory` (create product) → check key is evicted
- [ ] Call `GET /api/inventory` again → key is back with updated list

### After Step 3 (TTL config)

- [ ] Call any `GET` endpoint → `TTL <key>` in redis-cli shows the configured seconds (e.g., 300 for 5 min)
- [ ] Confirm `TTL` is NOT `-1` (no TTL) — it should be a positive number

### After Step 4 (Gateway rate limiter)

- [ ] Send 25 rapid requests to any route
- [ ] Confirm first 20 return `200`, next 5 return `429 Too Many Requests`
- [ ] Check redis-cli: `KEYS *` shows `request_rate_limiter.{ip}.tokens` and `request_rate_limiter.{ip}.timestamp`

### After Step 5 (Distributed lock)

- [ ] Scale `inventory-service` to 2 replicas: `kubectl scale deployment inventory-service --replicas=2 -n e-commerce`
- [ ] Send 10 concurrent `POST /api/inventory/{id}/reserve` requests
- [ ] Confirm final stock count in MySQL matches initial stock minus total reserved (no oversell)
- [ ] Confirm `lock:stock:{id}` keys briefly appear in Redis then disappear after lock release

### After Step 6 (JWT blacklist — requires security implementation first)

- [ ] Obtain token via `POST /oauth2/token`
- [ ] Call `POST /auth/logout` with the token
- [ ] Confirm `KEYS *` shows `blacklist:jti:{jti-value}` with positive TTL
- [ ] Call any protected route with the same token → confirm `401 Unauthorized`
- [ ] Wait for TTL to expire → confirm `blacklist:jti:{jti-value}` key disappears from Redis

---

## Common Mistakes to Avoid

| Mistake | When it happens | How to avoid |
|---------|----------------|--------------|
| Forgot `@Cacheable` import | After adding annotation | Import `org.springframework.cache.annotation.Cacheable` |
| SpEL syntax for constant key | `key = "all-products"` (wrong) | Use `key = "'all-products'"` (single quotes inside double quotes) |
| `@CacheEvict` key mismatch | Evict on `userId` but store on `id` | Always use the same SpEL expression for both `@Cacheable` and `@CacheEvict` |
| TTL in wrong unit | `time-to-live: 300` (300ms) | For 5 minutes use `300000` (milliseconds) or `5m` (Spring duration format) |
| Rate limiter on reactive app | Using blocking `StringRedisTemplate` in gateway | Gateway is reactive (WebFlux) — use `ReactiveStringRedisTemplate` for the blacklist filter |
| Lock not released on exception | `lock.unlock()` inside `try` body | Always put `lock.unlock()` in `finally` block |
| Redisson and Lettuce both connecting | Two separate connections | This is normal and expected — both can share the same Redis server |
| `jti` claim missing from JWT | `NullPointerException` in blacklist | Configure JWT builder to always include `id(UUID.randomUUID().toString())` when creating tokens |
