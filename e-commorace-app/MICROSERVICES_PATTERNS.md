# Microservices Design Patterns in E-Commerce Application

This document provides a comprehensive analysis of the microservices design patterns implemented in the e-commerce application, including their purposes, implementations, and benefits.

## Table of Contents

1. [Overview](#overview)
2. [Implemented Patterns](#implemented-patterns) — includes Saga, Outbox, OAuth2/JWT, Internal API
3. [Pattern Analysis](#pattern-analysis)
4. [Architecture Diagram](#architecture-diagram)
5. [Benefits and Trade-offs](#benefits-and-trade-offs)
6. [Missing Patterns](#missing-patterns)
7. [Recommendations](#recommendations)

---

## Overview

The e-commerce application implements a comprehensive set of microservices design patterns to ensure scalability, reliability, and maintainability. These patterns address common challenges in distributed systems including service communication, data consistency, fault tolerance, and cross-cutting concerns.

### Architecture Summary

- **11 Microservices**: api-gateway, auth-service, user-service, cart-service, order-service, payment-service, invoice-service, inventory-service, delivery-service, notification-service, plus **ecommerce-ui** (Angular)
- **Infrastructure**: MySQL, Redis, Kafka, Zookeeper, Prometheus, Grafana, Mailpit (dev email)
- **Communication**: REST (sync via Feign) + Event-driven choreography (Kafka)
- **Deployment**: Docker Compose (local) + Kubernetes manifests
- **Resilience**: Circuit Breaker, Retry, Bulkhead, TimeLimiter, Rate Limiting (service + gateway)
- **Security**: OAuth2 Authorization Server (auth-service), JWT resource servers, internal API keys for cluster endpoints
- **Saga**: Full choreography with transactional outbox, idempotent consumers, compensation + payment refund

**Detailed saga flow:** see [`docs/saga-flow.md`](docs/saga-flow.md)

---

## Implemented Patterns

### 1. API Gateway Pattern

#### Purpose
Provides a single entry point for all client requests, handling cross-cutting concerns like routing, load balancing, authentication, and rate limiting.

#### Implementation
**File**: `api-gateway/src/main/resources/application.yml`

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: user-service
          uri: lb://user-service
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
            - name: RequestRateLimiter
              args:
                key-resolver: "#{@userKeyResolver}"
                redis-rate-limiter.replenishRate: 10
                redis-rate-limiter.burstCapacity: 20
```

**Key Features**:
- Request routing to all business microservices (users, carts, orders, payments, invoices, inventory, delivery, auth)
- Load balancing using Spring Cloud LoadBalancer (`lb://` URI scheme)
- Circuit breaking with fallback for every route
- Retry on `502`/`503` with exponential backoff (3 retries, 10ms–50ms)
- Fallback endpoints (`/fallback/{service-name}`) for service failures
- **Redis-backed gateway rate limiting enabled** (10 req/s replenish, burst 20) via `RequestRateLimiter`
- JWT validation and security headers; strips spoofed identity headers from clients

#### Benefits
- **Single Entry Point**: Clients only need to know one URL
- **Cross-Cutting Concerns**: Centralized handling of authentication, logging, monitoring
- **Decoupling**: Services can evolve without affecting clients
- **Security**: Centralized authentication and authorization
- **Performance**: Request/response caching, compression

#### Trade-offs
- **Single Point of Failure**: Gateway becomes critical component
- **Complexity**: Additional infrastructure to manage
- **Latency**: Extra hop for all requests

---

### 2. Service Discovery Pattern

#### Purpose
Enables services to dynamically discover and communicate with each other without hardcoded IP addresses or hostnames.

#### Implementation
**Kubernetes Service DNS**

```yaml
# k8s/user-service-deployment.yaml
apiVersion: v1
kind: Service
metadata:
  name: user-service
  namespace: e-commerce
spec:
  selector:
    app: user-service
  ports:
  - port: 8081
    targetPort: 8081
  type: ClusterIP
```

**Application Configuration**:
```yaml
# application.yml
spring:
  datasource:
    url: jdbc:mysql://mysql:3306/user_service
  kafka:
    bootstrap-servers: kafka:9092
  data:
    redis:
      host: redis
      port: 6379
```

**Key Features**:
- Kubernetes Service DNS for service resolution
- Services communicate using DNS names (e.g., `mysql`, `redis`, `kafka`)
- Automatic service registration via Kubernetes
- Health checking built into Kubernetes

#### Benefits
- **Dynamic Discovery**: Services can be added/removed without configuration changes
- **Load Balancing**: Kubernetes provides built-in load balancing
- **Resilience**: Automatic failover to healthy instances
- **Simplicity**: No additional service registry infrastructure needed

#### Trade-offs
- **Kubernetes Dependency**: Tightly coupled to Kubernetes
- **DNS Latency**: Slight overhead for DNS resolution
- **Limited Features**: Less feature-rich than dedicated service registries (Eureka, Consul)

---

### 3. Circuit Breaker Pattern

#### Purpose
Prevents cascading failures by stopping requests to failing services after a threshold is reached, allowing the system to recover.

#### Implementation
**File**: All services use Resilience4j Circuit Breaker

```yaml
# application.yml
resilience4j:
  circuitbreaker:
    configs:
      default:
        failure-rate-threshold: 50
        wait-duration-in-open-state: 60s
        sliding-window-size: 10
        minimum-number-of-calls: 5
    instances:
      user-service:
        base-config: default
```

**Java Implementation**:
```java
@CircuitBreaker(name = "user-service", fallbackMethod = "fallback")
public UserDto getUserById(Long id) {
    return userService.getUserById(id);
}

public UserDto fallback(Long id, Exception exception) {
    log.error("Fallback triggered for user service", exception);
    return UserDto.builder()
        .id(id)
        .username("fallback")
        .build();
}
```

**API Gateway Fallback**:
```java
@RestController
@RequestMapping("/fallback")
public class FallbackController {
    
    @GetMapping("/user-service")
    public Map<String, Object> userServiceFallback() {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("message", "User Service is currently unavailable. Please try again later.");
        response.put("service", "user-service");
        return response;
    }
}
```

#### Benefits
- **Prevents Cascading Failures**: Stops failure propagation
- **Fast Failure**: Fails fast instead of hanging
- **Automatic Recovery**: Automatically retries when service recovers
- **Graceful Degradation**: Provides fallback responses

#### Trade-offs
- **Complexity**: Additional configuration and monitoring needed
- **False Positives**: May trigger incorrectly under temporary issues
- **State Management**: Need to track circuit state

---

### 4. Rate Limiting Pattern

#### Purpose
Protects services from being overwhelmed by too many requests, ensuring fair resource allocation and preventing abuse.

#### Implementation
**Active: Service-Level Rate Limiting (Resilience4j)**

All controllers use `@RateLimiter` from Resilience4j — 10 requests per second per service instance:

```java
// All controllers — e.g. UserController.java
@PostMapping
@RateLimiter(name = "user-service", fallbackMethod = "rateLimitFallback")
public CompletableFuture<ResponseEntity<UserDto>> createUser(@Valid @RequestBody UserRegistrationDto dto) {
    return userService.createUser(dto)
        .thenApply(user -> ResponseEntity.status(HttpStatus.CREATED).body(user));
}

public ResponseEntity<String> rateLimitFallback(Exception exception) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
        .body("Rate limit exceeded. Please try again later.");
}
```

**Resilience4j Rate Limiter Config** (`application.yml` — all services):
```yaml
resilience4j:
  ratelimiter:
    configs:
      default:
        limit-for-period: 10      # Max 10 requests per refresh period
        limit-refresh-period: 1s  # Refresh every 1 second
        timeout-duration: 0       # Reject immediately if limit exceeded
    instances:
      user-service:
        base-config: default
```

**Gateway-Level Rate Limiting (enabled)**:
```java
// GatewayConfig.java — KeyResolver configured by IP address
@Bean
public KeyResolver userKeyResolver() {
    return exchange -> Mono.just(
        exchange.getRequest().getRemoteAddress() != null
            ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
            : "anonymous"
    );
}
```
> The `RequestRateLimiter` filter is **active** in `api-gateway/src/main/resources/application.yml`. Service-level Resilience4j rate limiters (10 req/sec per instance) provide a second layer of protection.

#### Benefits
- **Protection**: Prevents service overload (10 req/sec per instance enforced)
- **Fast Rejection**: `timeout-duration: 0` means immediate HTTP 429 — no blocking
- **Fairness**: Ensures fair resource allocation per client IP (gateway, when enabled)
- **DDoS Protection**: Mitigates denial-of-service attacks

#### Trade-offs
- **Complexity**: Distributed rate limiting (Redis) required for gateway-level limiting across multiple gateway replicas
- **User Experience**: May block legitimate users under burst traffic
- **Configuration**: Needs careful tuning — current 10/sec is suitable for dev/test, not production burst traffic

---

### 5. Database per Service Pattern

#### Purpose
Each microservice has its own database, ensuring data isolation and independent scaling.

#### Implementation
**Separate Database Schemas**:
```yaml
# docker-compose.yml
mysql:
  environment:
    MYSQL_DATABASE: user_service

cart-service:
  environment:
    SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/cart_service

order-service:
  environment:
    SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/order_service
```

**Service-Specific Entities**:
```java
// user-service
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String username;
    private String email;
    // ...
}

// cart-service
@Entity
@Table(name = "carts")
public class Cart {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    // ...
}
```

#### Benefits
- **Data Isolation**: Services own their data
- **Independent Scaling**: Databases can scale independently
- **Technology Freedom**: Each service can use different database technologies
- **Fault Isolation**: Database failures don't affect other services

#### Trade-offs
- **Data Consistency**: No ACID transactions across services
- **Complex Queries**: Cross-service queries require API calls
- **Data Duplication**: May need to duplicate data for performance
- **Operational Overhead**: Managing multiple databases

---

### 6. Saga Pattern (Event-Driven Choreography)

#### Purpose
Maintains data consistency across microservices without distributed transactions using a sequence of local transactions coordinated by Kafka events, with compensating actions on failure.

#### Implementation Status: **Fully implemented** (happy path + compensation)

**Pattern type:** Choreography saga with lightweight state tracking in `order-service` (`saga_instances` table via `SagaOrchestratorService`). See [`docs/saga-flow.md`](docs/saga-flow.md).

**Happy-path flow:**
```
POST /api/orders (checkout — UI calls order-service only)
  → order-service: validate user (Feign), reserve stock (Feign + Redis lock), save order
  → outbox: ORDER_CREATED
  → payment-service consumer: create payment → outbox: PAYMENT_COMPLETED | PAYMENT_FAILED
  → order-service consumer: CONFIRMED | compensate on failure
  → invoice-service + delivery-service (parallel): create records on PAYMENT_COMPLETED
  → order-service: saga COMPLETED when payment + invoice + delivery all done
```

**Order creation with outbox** (`order-service/OrderService.java`):
```java
@Transactional
public CompletableFuture<OrderDto> createOrder(CreateOrderDto createOrderDto) {
    // Feign: validate user, reserve stock per line item
    Order savedOrder = orderRepository.save(order);
    // ... save line items, compute total ...
    outboxService.enqueueOrderEvent(OrderEvent.builder()
        .eventType("ORDER_CREATED")
        .orderId(savedOrder.getId())
        // ...
        .build());
    sagaOrchestratorService.onOrderCreated(savedOrder.getId());
    return CompletableFuture.completedFuture(orderMapper.toDto(orderWithItems));
}
```

**Kafka consumers (saga chain):**

| Service | Consumer | Topic | Action |
|---------|----------|-------|--------|
| payment-service | `OrderEventConsumer` | `order-events` | Auto-create payment on `ORDER_CREATED` |
| order-service | `PaymentEventConsumer` | `payment-events` | Confirm order or trigger compensation |
| invoice-service | `PaymentEventConsumer` | `payment-events` | Create invoice on `PAYMENT_COMPLETED` |
| delivery-service | `PaymentEventConsumer` | `payment-events` | Create delivery on `PAYMENT_COMPLETED` |
| order-service | `InvoiceEventConsumer` | `invoice-events` | Track saga step / compensate on `INVOICE_FAILED` |
| order-service | `DeliveryEventConsumer` | `delivery-events` | Track saga step / compensate on `DELIVERY_FAILED` |
| inventory-service | `OrderEventConsumer` | `order-events` | Release stock on `ORDER_CANCELLED` |
| order-service | `OrderSagaEventConsumer` | `order-events` | Mark saga `COMPENSATED` after cancel |
| notification-service | Multiple consumers | various | Send email notifications (side effect) |

**Compensation** (`SagaCompensationService` in order-service):

| Failure event | Refund payment? | Cancel order | Release stock |
|---------------|-----------------|--------------|---------------|
| `PAYMENT_FAILED` | No | Yes → `ORDER_CANCELLED` via outbox | Yes (inventory consumer) |
| `INVOICE_FAILED` | Yes (`POST /internal/payments/order/{id}/refund`) | Yes | Yes |
| `DELIVERY_FAILED` | Yes | Yes | Yes |

**Saga state** (`saga_instances` table): `IN_PROGRESS` → `COMPLETED` | `COMPENSATING` → `COMPENSATED`

**Demo failure flags** (docker-compose env):
- `SAGA_SIMULATE_PAYMENT_FAILURE` — payment-service
- `SAGA_SIMULATE_INVOICE_FAILURE` — invoice-service
- `SAGA_SIMULATE_DELIVERY_FAILURE` — delivery-service

#### Benefits
- **Eventual Consistency**: Achieves consistency without 2PC
- **Decoupling**: Checkout triggers one REST call; downstream steps are async
- **Compensation**: Payment refund + stock release on late failures
- **Audit Trail**: Events + saga state provide traceability

#### Trade-offs
- **Complexity**: Choreography + compensation paths require careful testing
- **Debugging**: Use Zipkin trace IDs + Kafka consumer logs + `saga_instances`
- **Partial artifacts**: Invoice/delivery records may exist briefly before compensation on late failure
- **Mock payment**: Simulated gateway — real Stripe/PayPal integration is a future enhancement

---

### 7. Event-Driven Architecture Pattern

#### Purpose
Enables asynchronous communication between services using events, improving scalability and decoupling.

#### Implementation Status: **Fully implemented** (producers + consumers)

**Kafka topics (actual names in code):**
- `order-events` — order created, cancelled, status changes
- `payment-events` — payment completed, failed, refunded
- `invoice-events` — invoice created, failed
- `delivery-events` — delivery created, shipped, delivered, failed

**Transactional outbox publishing** (order, payment, invoice, delivery services):
```java
// payment-service/PaymentEventProducer.java — enqueues instead of direct Kafka send
public void publishPaymentEvent(PaymentEvent event) {
    outboxService.enqueuePaymentEvent(event);  // same DB transaction as payment save
}

// OutboxPublisher.java — scheduled poller (every 3s)
@Scheduled(fixedDelayString = "${saga.outbox.poll-interval-ms:3000}")
public void publishPendingEvents() {
    // read outbox_events WHERE published=false → kafkaTemplate.send → mark published
}
```

**Consumer with idempotency** (`payment-service/OrderEventConsumer.java`):
```java
@KafkaListener(topics = "order-events", groupId = "payment-service-group")
public void handleOrderEvent(OrderEvent event) {
    if (!OrderEventTypes.ORDER_CREATED.equals(event.getEventType())) return;
    if (idempotencyService.alreadyProcessed(event.getEventId())) return;
    if (!paymentService.getPaymentsByOrderId(event.getOrderId()).join().isEmpty()) {
        idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
        return;
    }
    paymentService.createPayment(paymentDto).join();
    idempotencyService.markProcessed(event.getEventId(), event.getEventType(), event.getOrderId());
}
```

**Dead letter topics:** All saga consumers use `DefaultErrorHandler` with 3 retries → `<topic>.DLT` (e.g. `payment-events.DLT`).

**Idempotency table:** `processed_events` in payment, invoice, delivery, inventory, and **order-service** consumers.

**Sync vs async boundary:**
- **Sync (Feign):** cart → inventory (product validation), order → user/inventory (pre-order checks + stock reserve)
- **Async (Kafka):** order → payment → invoice + delivery (post-checkout saga)

#### Benefits
- **Decoupling**: Services react to events without direct REST coupling
- **Scalability**: Consumer groups scale independently
- **Reliability**: Outbox + idempotency + DLT handle failures and duplicates
- **Flexibility**: notification-service adds email side effects without changing order flow

#### Trade-offs
- **Eventual consistency**: UI polls order status after checkout until `CONFIRMED`
- **Operational overhead**: Kafka, outbox pollers, and DLT monitoring required
- **Schema evolution**: Event JSON classes must stay backward compatible

---

### 7a. Transactional Outbox Pattern

#### Purpose
Guarantees that a database write and its corresponding Kafka event are published atomically — no lost events if Kafka is temporarily unavailable.

#### Implementation
**Services with outbox:** `order-service`, `payment-service`, `invoice-service`, `delivery-service`

**Entity:** `outbox_events` table (`OutboxEvent.java`) — topic, messageKey, payload (JSON), eventType, published flag, timestamps.

**Write path:** Business service saves entity + calls `OutboxService.enqueue*Event()` in the same `@Transactional` method.

**Publish path:** `OutboxPublisher` scheduled task polls unpublished rows and sends to Kafka.

```yaml
# application.yml (all four services)
saga:
  outbox:
    poll-interval-ms: 3000
```

#### Benefits
- **At-least-once delivery** without losing events on Kafka outage
- **Same transaction** as business data — no dual-write inconsistency

#### Trade-offs
- **Latency:** Up to poll interval (3s) before event appears on Kafka
- **Not universal:** notification-service still publishes directly (non-critical side effects)

---

### 7b. OAuth2 / JWT Security Pattern

#### Purpose
Centralizes authentication and provides stateless authorization across all microservices.

#### Implementation
- **auth-service:** Spring Authorization Server — issues JWT access tokens (`/oauth2/token`), JWKS endpoint, optional persistent RSA keys via env PEM
- **Business services:** OAuth2 Resource Server — validate JWT on every request, `@PreAuthorize` for RBAC
- **api-gateway:** Validates JWT, propagates `Authorization` header, strips client-forged identity headers
- **JWT blacklist:** Redis-backed logout/revocation via `jti` claim (`JwtBlacklistServletFilter`)

```java
// Typical controller protection
@PreAuthorize("hasRole('ADMIN')")
@GetMapping
public CompletableFuture<ResponseEntity<List<OrderDto>>> getAllOrders() { ... }
```

#### Benefits
- **Stateless scaling:** No server-side sessions
- **Centralized auth:** Single token issuer
- **RBAC:** Role-based access on service endpoints

#### Trade-offs
- **Password grant in UI:** Dev convenience; production should use Authorization Code + PKCE
- **Key rotation:** Requires coordinated PEM/key rollout across auth-service and validators

---

### 7c. Internal API Key Pattern (Service-to-Service)

#### Purpose
Protects cluster-internal REST endpoints used for saga compensation and cross-service data access.

#### Implementation
```java
// order-service/PaymentClient.java — Feign to payment-service internal refund
@FeignClient(name = "payment-service", url = "${payment.service.url:http://payment-service:8084}",
             configuration = FeignInternalApiConfig.class)
public interface PaymentClient {
    @PostMapping("/internal/payments/order/{orderId}/refund")
    void refundByOrderId(@PathVariable Long orderId);
}

// InternalApiKeyFilter.java — validates X-Internal-Api-Key on /internal/** paths
```

**Internal endpoints:**
- `GET /internal/orders/{id}` — order-service (inventory stock release reads line items)
- `POST /internal/payments/order/{orderId}/refund` — payment-service (saga compensation)

> These paths are **not** exposed through the API Gateway — intended for Docker/K8s network only.

---

### 7d. Redis Distributed Lock Pattern (Inventory)

#### Purpose
Prevents overselling when multiple orders reserve the same product concurrently.

#### Implementation
```java
// inventory-service/StockLockService.java
private static final String LOCK_PREFIX = "lock:stock:";

public boolean tryLock(Long productId, Duration ttl) {
    return Boolean.TRUE.equals(
        redisTemplate.opsForValue().setIfAbsent(LOCK_PREFIX + productId, "1", ttl));
}
```

Used in `InventoryService.reserveStock()` — acquire lock → check quantity → reserve → release lock.

---

### 8. Bulkhead Pattern

#### Purpose
Isolates resource usage to prevent one component from consuming all resources and affecting others.

#### Implementation
**Resilience4j Bulkhead Configuration**:
```yaml
resilience4j:
  bulkhead:
    configs:
      default:
        max-concurrent-calls: 20
        max-wait-duration: 0
    instances:
      user-service:
        base-config: default
```

**Java Annotation**:
```java
@Bulkhead(name = "user-service", fallbackMethod = "bulkheadFallback")
public UserDto getUserById(Long id) {
    return userService.getUserById(id);
}

public UserDto bulkheadFallback(Long id, Exception exception) {
    log.error("Bulkhead fallback triggered", exception);
    return UserDto.builder().id(id).username("bulkhead-fallback").build();
}
```

#### Benefits
- **Resource Isolation**: Prevents resource exhaustion
- **Fault Isolation**: Failures don't affect other operations
- **Predictable Performance**: Limits concurrent operations
- **Stability**: Prevents cascading failures

#### Trade-offs
- **Complexity**: Additional configuration needed
- **Resource Underutilization**: May limit performance
- **Tuning Required**: Need to configure appropriate limits

---

### 9. Retry Pattern

#### Purpose
Automatically retries failed operations to handle transient failures.

#### Implementation
**Resilience4j Retry Configuration**:
```yaml
resilience4j:
  retry:
    configs:
      default:
        max-attempts: 3
        wait-duration: 1s
        retry-exceptions:
          - java.io.IOException
          - java.util.concurrent.TimeoutException
        ignore-exceptions:
          - java.lang.IllegalArgumentException
    instances:
      user-service:
        base-config: default
```

**Java Annotation**:
```java
@Retry(name = "user-service", fallbackMethod = "retryFallback")
public UserDto getUserById(Long id) {
    return userService.getUserById(id);
}

public UserDto retryFallback(Long id, Exception exception) {
    log.error("All retry attempts failed", exception);
    return UserDto.builder().id(id).username("retry-fallback").build();
}
```

#### Benefits
- **Resilience**: Handles transient failures automatically
- **Improved Success Rate**: Increases likelihood of success
- **User Experience**: Reduces visible failures
- **Simplicity**: Declarative configuration

#### Trade-offs
- **Increased Load**: More requests to failing service
- **Latency**: Adds delay for retries
- **Idempotency**: Operations must be idempotent

---

### 10. Timeout Pattern

#### Purpose
Prevents operations from hanging indefinitely by setting time limits.

#### Implementation
**Resilience4j TimeLimiter Configuration**:
```yaml
resilience4j:
  timelimiter:
    configs:
      default:
        timeout-duration: 3s
        cancel-running-future: true
    instances:
      user-service:
        base-config: default
```

**Java Annotation**:
```java
@TimeLimiter(name = "user-service", fallbackMethod = "timeoutFallback")
public CompletableFuture<UserDto> getUserById(Long id) {
    return userService.getUserById(id);
}

public CompletableFuture<UserDto> timeoutFallback(Long id, Exception exception) {
    log.error("Operation timed out", exception);
    return CompletableFuture.completedFuture(
        UserDto.builder().id(id).username("timeout-fallback").build()
    );
}
```

#### Benefits
- **Resource Management**: Prevents resource blocking
- **Predictable Behavior**: Known maximum response time
- **User Experience**: Fails fast instead of hanging
- **System Stability**: Prevents resource exhaustion

#### Trade-offs
- **False Timeouts**: May timeout on slow but successful operations
- **Configuration**: Need to tune timeout values
- **Error Handling**: Must handle timeout exceptions

---

### 11. Configuration Externalization Pattern

#### Purpose
Separates configuration from code, enabling different configurations for different environments.

#### Implementation
**Kubernetes ConfigMap** (`k8s/configmap.yaml`):
```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: app-config
  namespace: e-commerce
data:
  SPRING_KAFKA_BOOTSTRAP_SERVERS: "kafka:9092"
  SPRING_DATA_REDIS_HOST: "redis"
  SPRING_DATA_REDIS_PORT: "6379"
```

> **Important:** Spring Boot 3.x uses `spring.data.redis.host` (not `spring.redis.host`). The correct environment variable keys are `SPRING_DATA_REDIS_HOST` and `SPRING_DATA_REDIS_PORT`. Using the old keys (`SPRING_REDIS_HOST`) causes Redis connection failures at startup.

**Kubernetes Secret** (`k8s/secret.yaml`):
```yaml
apiVersion: v1
kind: Secret
metadata:
  name: db-secret
  namespace: e-commerce
type: Opaque
data:
  mysql-username: cm9vdA==   # base64("root")
  mysql-password: cm9vdA==   # base64("root")
```

**Application Configuration** (`application.yml` — all services):
```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/user_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC}
    username: ${SPRING_DATASOURCE_USERNAME:root}
    password: ${SPRING_DATASOURCE_PASSWORD:root}
  kafka:
    bootstrap-servers: ${SPRING_KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
  data:
    redis:
      host: ${SPRING_DATA_REDIS_HOST:localhost}
      port: ${SPRING_DATA_REDIS_PORT:6379}
```

#### Benefits
- **Environment Flexibility**: Different configs for dev/staging/prod
- **Security**: Secrets for sensitive data
- **Version Control**: Configuration can be versioned
- **Dynamic Updates**: Can update without redeploying

#### Trade-offs
- **Complexity**: Additional infrastructure needed
- **Security**: Must protect secrets properly
- **Management**: Need to manage multiple configurations

---

### 12. Containerization Pattern

#### Purpose
Packages applications with their dependencies into containers for consistent deployment.

#### Implementation
**Dockerfile**:
```dockerfile
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY build/libs/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
```

**Docker Compose**:
```yaml
services:
  user-service:
    build: ./user-service
    ports:
      - "8081:8081"
    environment:
      - SPRING_DATASOURCE_URL=jdbc:mysql://mysql:3306/user_service
    depends_on:
      - mysql
```

**Kubernetes Deployment** (`k8s/user-service-deployment.yaml`):
```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: user-service
  namespace: e-commerce
spec:
  replicas: 1
  strategy:
    type: Recreate
  selector:
    matchLabels:
      app: user-service
  template:
    spec:
      initContainers:
      - name: wait-for-mysql
        image: busybox:1.28
        command: ['sh', '-c', 'until nc -zv mysql:3306; do echo waiting for mysql; sleep 2; done']
      containers:
      - name: user-service
        image: user-service:1.0.0
        imagePullPolicy: IfNotPresent
        ports:
        - containerPort: 8081
        resources:
          requests:
            memory: "512Mi"
            cpu: "250m"
          limits:
            memory: "1Gi"
            cpu: "500m"
```

> **Note:** All services run `replicas: 1` by default to prevent memory over-commitment on a single-node Minikube cluster. Horizontal scaling is managed by the HPA (`k8s/hpa.yaml`) based on CPU/memory metrics.

#### Benefits
- **Consistency**: Same environment everywhere
- **Isolation**: Services isolated from each other
- **Portability**: Run anywhere Docker/Kubernetes runs
- **Efficiency**: Better resource utilization

#### Trade-offs
- **Complexity**: Additional learning curve
- **Overhead**: Container runtime overhead
- **Image Size**: Large Docker images

---

### 13. Strangler Fig Pattern (Implicit)

#### Purpose
Gradually replaces a monolithic system with microservices by routing traffic incrementally.

#### Implementation
**API Gateway Routing**:
```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: user-service
          uri: lb://user-service
          predicates:
            - Path=/api/users/**
        - id: legacy-system
          uri: lb://legacy-system
          predicates:
            - Path=/api/legacy/**
```

**Gradual Migration**:
- Start with new microservices
- Route specific paths to new services
- Gradually migrate functionality
- Eventually retire legacy system

#### Benefits
- **Incremental Migration**: No big bang rewrite
- **Low Risk**: Can rollback if issues arise
- **Parallel Running**: Old and new systems coexist
- **User Experience**: Minimal disruption

#### Trade-offs
- **Complexity**: Need to manage both systems
- **Data Sync**: May need data synchronization
- **Long Duration**: Migration can take time

---

### 14. Aggregator Pattern

#### Purpose
Combines data from multiple services into a single response for the client.

#### Implementation
**API Gateway Aggregation**:
```java
@RestController
@RequestMapping("/api/aggregated")
public class AggregationController {
    
    @Autowired
    private UserClient userClient;
    
    @Autowired
    private OrderClient orderClient;
    
    @GetMapping("/user/{userId}/orders")
    public AggregatedResponse getUserWithOrders(@PathVariable Long userId) {
        UserDto user = userClient.getUserById(userId);
        List<OrderDto> orders = orderClient.getOrdersByUserId(userId);
        
        return AggregatedResponse.builder()
            .user(user)
            .orders(orders)
            .build();
    }
}
```

#### Benefits
- **Reduced Network Calls**: Single call instead of multiple
- **Better Performance**: Parallel data fetching
- **Simplified Client**: Client gets all data in one response
- **Optimized**: Can cache aggregated results

#### Trade-offs
- **Complexity**: Gateway becomes more complex
- **Tight Coupling**: Gateway needs to know about services
- **Performance**: May increase gateway load
- **Data Freshness**: Aggregated data may be stale

---

### 15. CQRS Pattern (Partial)

#### Purpose
Separates read and write operations for better performance and scalability.

#### Implementation
**Single Repository with Separate Read Methods (implemented)**:
```java
// UserRepository.java — single repository with dedicated read queries
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    // Write operations: inherited from JpaRepository (save, delete, etc.)

    // Read operations: optimized derived queries
    Optional<User> findByUsername(String username);
    Optional<User> findByEmail(String email);
    boolean existsByUsername(String username);
    boolean existsByEmail(String email);
}
```

**Service Layer — Separate Read Path with Caching**:
```java
// UserService.java — read path has @Cacheable to avoid repeated DB hits
@Cacheable(value = "user-cache", key = "#id")
@CircuitBreaker(name = "user-service", fallbackMethod = "getUserFallback")
@Retry(name = "user-service")
@Bulkhead(name = "user-service")
@TimeLimiter(name = "user-service")
public CompletableFuture<UserDto> getUserById(Long id) {
    User user = userRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
    return CompletableFuture.completedFuture(userMapper.toDto(user));
}
```

> **Implementation Status (Partial CQRS):** Read and write operations are separated at the **service method level** with `@Cacheable` on reads and `@CacheEvict` on writes. Both use the **same underlying JPA repository and MySQL database** — there is no separate read database. Full CQRS (separate read store) is listed under [Missing Patterns](#missing-patterns) as a future enhancement.

#### Benefits
- **Performance**: Read operations cached with Resilience4j Cache; repeated reads bypass DB
- **Scalability**: Can scale read and write independently at the service level
- **Flexibility**: Different data models for read/write via DTOs
- **Partial Separation**: Write path uses `@Transactional`, read path uses `@Cacheable`

#### Trade-offs
- **Complexity**: More complex architecture
- **Eventual Consistency**: Cache may serve slightly stale data until evicted
- **No separate read DB**: True CQRS requires a dedicated read store (e.g., Elasticsearch, Redis, read replica)
- **Synchronization**: Full CQRS would need event-driven read model updates

---

### 16. Anti-Corruption Layer Pattern

#### Purpose
Isolates services from external data models by translating between internal and external representations.

#### Implementation
**Internal Entity vs External DTO** (`user-service` example):
```java
// Internal entity — User.java (has password, createdAt, updatedAt — never exposed)
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String username;
    private String email;
    private String password;      // sensitive — never in DTO
    private String firstName;
    private String lastName;
    private Boolean active;
    private LocalDateTime createdAt;   // internal audit — not in DTO
    private LocalDateTime updatedAt;   // internal audit — not in DTO
}

// External DTO — UserDto.java (safe fields only, no password, no raw timestamps)
@Data
public class UserDto {
    private Long id;
    private String username;
    private String email;
    private String firstName;
    private String lastName;
    private String phoneNumber;
    private String address;
    private String city;
    private String state;
    private String postalCode;
    private String country;
    private Boolean active;
}
```

**Custom Mapper** (`UserMapper.java` — hand-written `@Component`, not MapStruct):
```java
@Component
public class UserMapper {

    public UserDto toDto(User user) {
        if (user == null) return null;
        return UserDto.builder()
            .id(user.getId())
            .username(user.getUsername())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .phoneNumber(user.getPhoneNumber())
            .address(user.getAddress())
            .city(user.getCity())
            .state(user.getState())
            .postalCode(user.getPostalCode())
            .country(user.getCountry())
            .active(user.getActive())
            .build();   // password, createdAt, updatedAt are deliberately excluded
    }

    public User toEntity(UserRegistrationDto registrationDto) {
        if (registrationDto == null) return null;
        return User.builder()
            .username(registrationDto.getUsername())
            .email(registrationDto.getEmail())
            .password(registrationDto.getPassword())
            .firstName(registrationDto.getFirstName())
            .lastName(registrationDto.getLastName())
            .active(true)
            .build();   // id, createdAt, updatedAt set by JPA lifecycle callbacks
    }
}
```

> All business services implement this pattern with their own dedicated `*Mapper` class:
> `UserMapper`, `CartMapper`, `OrderMapper`, `PaymentMapper`, `InvoiceMapper`, `ProductMapper`, `DeliveryMapper`.

#### Benefits
- **Decoupling**: Internal model independent of external API contract
- **Security**: Sensitive fields (`password`, audit timestamps) are never exposed
- **Flexibility**: Internal entity can change without breaking the API contract
- **Versioning**: New DTO versions can be added without touching entities

#### Trade-offs
- **Mapping Overhead**: Additional mapping logic in every read/write path
- **Duplication**: DTOs mirror many entity fields
- **Maintenance**: Mapper must be updated whenever entity fields change

---

### 17. Distributed Tracing Pattern

#### Purpose
Tracks requests across service boundaries to debug and monitor distributed systems.

#### Implementation
**Micrometer Tracing Configuration**:
```yaml
management:
  tracing:
    sampling:
      probability: 1.0
  zipkin:
    tracing:
      endpoint: http://zipkin:9411/api/v2/spans
```

**Dependencies**:
```gradle
implementation 'io.micrometer:micrometer-tracing-bridge-brave'
implementation 'io.zipkin.reporter2:zipkin-reporter-brave'
```

**Automatic Tracing**:
```java
@RestController
@RequestMapping("/api/users")
public class UserController {
    
    @GetMapping("/{id}")
    public UserDto getUserById(@PathVariable Long id) {
        // Tracing automatically added
        return userService.getUserById(id);
    }
}
```

#### Benefits
- **Debugging**: Easy to trace requests across services
- **Performance**: Identify slow operations
- **Monitoring**: Track system health
- **Root Cause Analysis**: Find bottlenecks

#### Trade-offs
- **Overhead**: Tracing adds performance overhead
- **Infrastructure**: Need tracing infrastructure (Zipkin, Jaeger)
- **Data Volume**: Generates lots of tracing data
- **Privacy**: May expose sensitive data in traces

---

### 18. Health Check Pattern

#### Purpose
Provides endpoints to monitor service health and readiness.

#### Implementation
**Spring Boot Actuator**:
```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,metrics,prometheus
  endpoint:
    health:
      show-details: always
      probes:
        enabled: true
```

**Custom Health Indicators**:
```java
@Component
public class DatabaseHealthIndicator implements HealthIndicator {
    
    @Autowired
    private DataSource dataSource;
    
    @Override
    public Health health() {
        try {
            Connection connection = dataSource.getConnection();
            if (connection.isValid(1)) {
                return Health.up().withDetail("database", "MySQL").build();
            }
        } catch (SQLException e) {
            return Health.down(e).build();
        }
        return Health.down().build();
    }
}
```

**Kubernetes Probes** (actual values from `k8s/user-service-deployment.yaml`):
```yaml
startupProbe:
  httpGet:
    path: /actuator/health/readiness
    port: 8081
  failureThreshold: 60    # 60 x 10s = 10 min max startup window
  periodSeconds: 10
  timeoutSeconds: 5

livenessProbe:
  httpGet:
    path: /actuator/health/liveness
    port: 8081
  initialDelaySeconds: 180   # Spring Boot JVM needs ~2-3 min to fully start
  periodSeconds: 15
  timeoutSeconds: 5
  failureThreshold: 5

readinessProbe:
  httpGet:
    path: /actuator/health/readiness
    port: 8081
  initialDelaySeconds: 120
  periodSeconds: 10
  timeoutSeconds: 5
  failureThreshold: 5
```

> The generous `initialDelaySeconds` values (120–180s) are intentional for a single-node Minikube environment where JVM startup + Spring context initialization + DB connection establishment takes 2–3 minutes. In a production multi-node cluster with dedicated resources, these values can be reduced significantly (e.g., `initialDelaySeconds: 30` for liveness).

#### Benefits
- **Monitoring**: Easy to monitor service health
- **Self-Healing**: Kubernetes can restart unhealthy pods
- **Load Balancing**: Only route to healthy instances
- **Debugging**: Quick health checks

#### Trade-offs
- **Overhead**: Health checks consume resources
- **False Positives**: May incorrectly mark as unhealthy
- **Complexity**: Need to implement meaningful checks

---

### 19. Horizontal Scaling Pattern

#### Purpose
Scales services horizontally by adding more instances to handle increased load.

#### Implementation
**Kubernetes HPA** (actual values from `k8s/hpa.yaml` — applied for all 8 services):
```yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
metadata:
  name: user-service-hpa
  namespace: e-commerce
spec:
  scaleTargetRef:
    apiVersion: apps/v1
    kind: Deployment
    name: user-service
  minReplicas: 1    # Starts with 1 to conserve Minikube memory
  maxReplicas: 5    # Capped at 5 — fits within single-node resource limits
  metrics:
  - type: Resource
    resource:
      name: cpu
      target:
        type: Utilization
        averageUtilization: 70   # Scale up when CPU > 70%
  - type: Resource
    resource:
      name: memory
      target:
        type: Utilization
        averageUtilization: 80   # Scale up when memory > 80%
```

> HPAs are defined for all 8 services: `api-gateway-hpa`, `user-service-hpa`, `cart-service-hpa`, `order-service-hpa`, `payment-service-hpa`, `invoice-service-hpa`, `inventory-service-hpa`, `delivery-service-hpa`.
>
> **Prerequisite:** `metrics-server` must be running for HPA to function. Enable with: `minikube addons enable metrics-server`

**Manual Scaling**:
```powershell
kubectl scale deployment user-service --replicas=3 -n e-commerce

# Check HPA status
kubectl get hpa -n e-commerce
```

#### Benefits
- **Scalability**: Handle increased load
- **High Availability**: Multiple instances for redundancy
- **Cost Efficiency**: Scale up/down based on demand
- **Fault Tolerance**: Instance failures don't affect system

#### Trade-offs
- **Complexity**: Need to manage scaling
- **Cost**: More instances cost more
- **Coordination**: Need to coordinate across instances
- **State**: Stateful services harder to scale

---

### 20. Sidecar Pattern (Potential)

#### Purpose
Adds cross-cutting concerns as separate containers alongside the main application container.

#### Implementation (Not Currently Implemented, Could Be Added):

```yaml
# Example: Logging sidecar
apiVersion: apps/v1
kind: Deployment
metadata:
  name: user-service
  namespace: e-commerce
spec:
  template:
    spec:
      containers:
      - name: user-service
        image: user-service:1.0.0
        volumeMounts:
        - name: logs
          mountPath: /app/logs
      - name: log-sidecar
        image: fluent/fluentd:v1.14
        volumeMounts:
        - name: logs
          mountPath: /var/log/app
      volumes:
      - name: logs
        emptyDir: {}
```

#### Benefits
- **Separation of Concerns**: Cross-cutting concerns separated
- **Flexibility**: Easy to add/remove sidecars
- **Language Agnostic**: Sidecars can be any language
- **Reusability**: Same sidecar across services

#### Trade-offs
- **Complexity**: More containers to manage
- **Overhead**: Additional resource usage
- **Communication**: Need inter-container communication
- **Debugging**: Harder to debug multi-container pods

---

## Pattern Analysis

### Pattern Categories

#### Communication Patterns
- API Gateway Pattern
- Service Discovery Pattern
- Event-Driven Architecture Pattern
- Aggregator Pattern

#### Resilience Patterns
- Circuit Breaker Pattern
- Retry Pattern
- Timeout Pattern
- Bulkhead Pattern
- Rate Limiting Pattern

#### Data Management Patterns
- Database per Service Pattern
- Saga Pattern (Event-Driven Choreography) — **fully implemented**
- Transactional Outbox Pattern
- Consumer Idempotency (`processed_events`)
- CQRS Pattern (Partial)
- Anti-Corruption Layer Pattern

#### Security Patterns
- OAuth2 / JWT Resource Server Pattern
- Internal API Key Pattern (cluster endpoints)
- JWT Blacklist / Logout (Redis)

#### Deployment Patterns
- Containerization Pattern
- Configuration Externalization Pattern
- Horizontal Scaling Pattern
- Sidecar Pattern (Potential)

#### Observability Patterns
- Distributed Tracing Pattern
- Health Check Pattern

#### Migration Patterns
- Strangler Fig Pattern (Implicit)

### Pattern Interactions

```
┌─────────────────────────────────────────────────────────────┐
│                     API Gateway                              │
│  (Routing, Rate Limiting, Circuit Breaker, Aggregation)      │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│              Service Discovery (Kubernetes DNS)              │
└─────────────────────────────────────────────────────────────┘
                              │
        ┌─────────────────────┼─────────────────────┐
        ▼                     ▼                     ▼
┌──────────────┐    ┌──────────────┐    ┌──────────────┐
│ User Service │    │ Cart Service │    │Order Service │
│              │    │              │    │              │
│ - Circuit    │    │ - Circuit    │    │ - Circuit    │
│ - Retry      │    │ - Retry      │    │ - Retry      │
│ - Timeout    │    │ - Timeout    │    │ - Timeout    │
│ - Bulkhead   │    │ - Bulkhead   │    │ - Bulkhead   │
│ - Rate Limit │    │ - Rate Limit │    │ - Rate Limit │
└──────────────┘    └──────────────┘    └──────────────┘
        │                     │                     │
        └─────────────────────┼─────────────────────┘
                              ▼
                    ┌──────────────────┐
                    │   Kafka Events   │
                    │  Saga + Outbox   │
                    │  Idempotency/DLT │
                    └──────────────────┘
                              │
        ┌─────────────────────┼─────────────────────┐
        ▼                     ▼                     ▼
┌──────────────┐    ┌──────────────┐    ┌──────────────┐
│   MySQL      │    │    Redis     │    │  Monitoring  │
│ (DB per      │    │ (Rate Limit  │    │ (Tracing,    │
│  Service)    │    │  & Cache)    │    │  Health)     │
└──────────────┘    └──────────────┘    └──────────────┘
```

---

## Benefits and Trade-offs Summary

### Overall Benefits

1. **Scalability**: Each service can scale independently
2. **Resilience**: Multiple patterns ensure system stability
3. **Flexibility**: Easy to add/modify services
4. **Technology Freedom**: Each service can use different technologies
5. **Fault Isolation**: Failures don't cascade across services
6. **Team Autonomy**: Teams can work independently
7. **Faster Deployment**: Smaller services deploy faster
8. **Better Monitoring**: Observability patterns provide visibility

### Overall Trade-offs

1. **Complexity**: More complex than monolithic architecture
2. **Operational Overhead**: Managing many services is challenging
3. **Data Consistency**: Eventual consistency requires careful design
4. **Network Latency**: Inter-service communication adds latency
5. **Debugging**: Harder to debug distributed systems
6. **Testing**: Integration testing is more complex
7. **Infrastructure**: Need robust infrastructure (Kubernetes, monitoring)

---

## Missing Patterns

### Patterns Not Implemented (Could Be Added)

#### 1. Service Mesh Pattern
**Purpose**: Provides service-to-service communication features like security, observability, and reliability.

**Implementation**: Could use Istio or Linkerd
```yaml
# Istio sidecar injection
apiVersion: v1
kind: Pod
metadata:
  annotations:
    sidecar.istio.io/inject: "true"
```

**Benefits**: mTLS, traffic management, observability out of the box

#### 2. Backend for Frontend (BFF) Pattern
**Purpose**: Creates separate backend services for different client types (web, mobile).

**Implementation**: The Angular `ecommerce-ui` currently calls the API Gateway directly. A dedicated BFF could aggregate catalog + cart + profile in fewer round trips.

**Benefits**: Optimized responses for each client type

#### 3. Event Sourcing Pattern
**Purpose**: Stores all changes to application state as a sequence of events.

**Implementation**: Use event store instead of database for state

**Benefits**: Complete audit trail, time travel, replay capability

#### 4. CQRS Pattern (Full Implementation)
**Purpose**: Complete separation of read and write models with separate databases.

**Implementation**: Separate read and write databases with synchronization

**Benefits**: Optimal performance for both reads and writes

#### 5. Real Payment Gateway Integration
**Purpose**: Replace simulated payment processing with Stripe/PayPal (or similar).

**Current state:** `PaymentService.processPayment()` returns success/failure based on config flag — suitable for dev/demo only.

#### 6. Server-Side Discovery Pattern
**Purpose**: Services register with a service registry and clients query the registry.

**Implementation**: Use Eureka or Consul for service registration (today: Kubernetes/Docker DNS)

**Benefits**: Dynamic service registration, load balancing

#### 7. Outbox on All Publishers
**Purpose**: Extend transactional outbox to every event publisher.

**Current state:** Outbox on order, payment, invoice, delivery. notification-service publishes directly (acceptable for email side effects).

#### 8. Ambassador Pattern
**Purpose**: Uses helper services to offload common client connectivity features.

**Implementation**: Use sidecar proxies for service communication

**Benefits**: Language-agnostic communication features

---

## Recommendations

### Immediate Improvements

1. **Automated saga E2E tests**
   - Integration tests: place order → assert CONFIRMED + payment + invoice + delivery
   - Compensation tests with `SAGA_SIMULATE_*_FAILURE` flags

2. **Authorization Code + PKCE for UI**
   - Replace password grant in Angular login with browser-safe OAuth2 flow

3. **Real payment gateway**
   - Integrate Stripe/PayPal webhook + idempotent capture/refund

4. **Enhance Monitoring**
   - Grafana dashboards for saga lag (outbox unpublished count, consumer lag, DLT depth)
   - Alert on `saga_instances` stuck in `COMPENSATING`

### Long-term Enhancements

1. **Full CQRS Implementation**
   - Separate read and write databases
   - Materialized views for catalog search

2. **Event Sourcing**
   - Store order state changes as immutable event log

3. **Service Mesh**
   - Istio/Linkerd for mTLS and traffic policies

4. **BFF Pattern**
   - Optional GraphQL or dedicated UI backend for aggregated reads

### Best Practices

1. **Start Simple**: Don't over-engineer, add patterns as needed
2. **Monitor Everything**: Outbox backlog, Kafka lag, saga state, DLT topics
3. **Test saga paths**: Happy path and all three compensation scenarios
4. **Document Decisions**: Keep architecture decision records (see `docs/saga-flow.md`)
5. **Idempotent consumers**: Always dedupe by `eventId` before side effects
6. **Automate Everything**: CI/CD (`.github/workflows/ci.yml`), Docker Compose for local E2E

---

## Conclusion

The e-commerce application implements a comprehensive set of microservices design patterns that address the key challenges of distributed systems. The combination of communication, resilience, data management, deployment, observability, and **production-grade saga** patterns provides a solid foundation for a scalable, reliable, and maintainable system.

**Key Strengths**:
- **Full saga choreography**: Order → Payment → Invoice → Delivery via Kafka with compensation
- **Transactional outbox** on all saga-critical services (order, payment, invoice, delivery)
- **Idempotent consumers** + dead-letter topics across the event chain
- **Compensation with payment refund** on invoice/delivery failures
- Comprehensive resilience patterns (Circuit Breaker, Retry, Timeout, Bulkhead, Rate Limiting)
- OAuth2/JWT security with RBAC and JWT blacklist logout
- Redis distributed locks for inventory concurrency
- Database per service for data isolation
- API Gateway with routing, JWT, rate limiting, and fallbacks
- Angular UI + Docker Compose + Kubernetes manifests

**Areas for Improvement**:
- Real payment gateway (Stripe/PayPal) instead of simulated processing
- Authorization Code + PKCE for browser login
- Service mesh for mTLS between services
- Full CQRS with separate read store
- Automated saga integration tests in CI

The current implementation demonstrates a mature understanding of microservices architecture, distributed transactions via saga, and operational reliability patterns. See [`docs/saga-flow.md`](docs/saga-flow.md) and [`docs/ARCHITECTURE_OVERVIEW.md`](docs/ARCHITECTURE_OVERVIEW.md) for flow-level detail.
