# Microservices Patterns — Debug & Testing Guide

> **Your step-by-step reference** to reproduce and verify every microservices pattern
> implemented in this e-commerce application using Postman, kubectl, and the IDE debugger.

---

## Table of Contents

1. [Prerequisites & Environment Setup](#0-prerequisites--environment-setup)
2. [Pattern 1 — API Gateway Routing](#pattern-1--api-gateway-routing)
3. [Pattern 2 — Service Discovery](#pattern-2--service-discovery)
4. [Pattern 3 — Circuit Breaker (Gateway)](#pattern-3--circuit-breaker-gateway-level)
5. [Pattern 4 — Circuit Breaker (Service)](#pattern-4--circuit-breaker-service-level)
6. [Pattern 5 — Retry (Gateway)](#pattern-5--retry-gateway-level)
7. [Pattern 6 — Rate Limiting (Service)](#pattern-6--rate-limiting-service-level)
8. [Pattern 7 — Bulkhead](#pattern-7--bulkhead)
9. [Pattern 8 — Timeout (TimeLimiter)](#pattern-8--timeout-timelimiter)
10. [Pattern 9 — Database per Service](#pattern-9--database-per-service)
11. [Pattern 10 — Saga / Event-Driven (Kafka Producer)](#pattern-10--saga--event-driven-kafka-producer)
12. [Pattern 11 — Anti-Corruption Layer (DTO + Mapper)](#pattern-11--anti-corruption-layer-dto--mapper)
13. [Pattern 12 — Configuration Externalization](#pattern-12--configuration-externalization)
14. [Pattern 13 — Health Check](#pattern-13--health-check)
15. [Pattern 14 — Horizontal Scaling (HPA)](#pattern-14--horizontal-scaling-hpa)
16. [Pattern 15 — Containerization](#pattern-15--containerization)
17. [Pattern 16 — Distributed Tracing](#pattern-16--distributed-tracing)
18. [Pattern 17 — Caching (@Cacheable)](#pattern-17--caching-cacheable)
19. [Full E2E Flow: User → Cart → Order → Payment → Invoice → Delivery](#full-end-to-end-flow)
20. [Quick Reference: All API Endpoints](#quick-reference--all-api-endpoints)

---

## 0. Prerequisites & Environment Setup

### Step 1 — Start Docker Desktop
Make sure Docker Desktop is running before any other step.

### Step 2 — Start everything
```powershell
# From the workspace root
.\START.ps1
```
Wait until you see all pods `Running` in the output.

### Step 3 — Start port-forward (run in a separate terminal, keep it open)
```powershell
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
```

### Step 4 — Verify all pods are healthy
```powershell
kubectl get pods -n e-commerce
```
Expected output — all pods `1/1 Running`, `RESTARTS` should be 0 or low:
```
NAME                                READY   STATUS    RESTARTS
api-gateway-xxx                     1/1     Running   0
user-service-xxx                    1/1     Running   0
cart-service-xxx                    1/1     Running   0
order-service-xxx                   1/1     Running   0
payment-service-xxx                 1/1     Running   0
invoice-service-xxx                 1/1     Running   0
inventory-service-xxx               1/1     Running   0
delivery-service-xxx                1/1     Running   0
mysql-xxx                           1/1     Running   0
redis-xxx                           1/1     Running   0
kafka-xxx                           1/1     Running   0
zookeeper-xxx                       1/1     Running   0
```

### Service Port Reference (for direct debugging via port-forward)
| Service | Port | Port-forward command |
|---------|------|---------------------|
| api-gateway | 8080 | `kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce` |
| user-service | 8081 | `kubectl port-forward svc/user-service 8081:8081 -n e-commerce` |
| cart-service | 8082 | `kubectl port-forward svc/cart-service 8082:8082 -n e-commerce` |
| order-service | 8083 | `kubectl port-forward svc/order-service 8083:8083 -n e-commerce` |
| payment-service | 8084 | `kubectl port-forward svc/payment-service 8084:8084 -n e-commerce` |
| invoice-service | 8085 | `kubectl port-forward svc/invoice-service 8085:8085 -n e-commerce` |
| inventory-service | 8086 | `kubectl port-forward svc/inventory-service 8086:8086 -n e-commerce` |
| delivery-service | 8087 | `kubectl port-forward svc/delivery-service 8087:8087 -n e-commerce` |

---

## Pattern 1 — API Gateway Routing

**What it does:** All requests enter through a single point (port 8080). The gateway routes to the correct microservice based on path prefix.

**Code location:** `api-gateway/src/main/resources/application.yml` — routes section

### Postman Test Steps

#### Test 1A — Verify routing works via gateway

Send these requests and confirm each returns 200 (or 404 if no data, not 502):

```
GET http://localhost:8080/api/users
GET http://localhost:8080/api/carts/user/1
GET http://localhost:8080/api/orders
GET http://localhost:8080/api/inventory/products
```

#### Test 1B — Prove gateway is doing the routing (not direct service call)

1. Open two Postman tabs:
   - Tab A: `GET http://localhost:8080/api/users`  ← via gateway (port 8080)
   - Tab B: `GET http://localhost:8081/api/users`  ← direct to user-service (port 8081, needs separate port-forward)
2. Both should return the same response body
3. This proves the gateway transparently proxied the request

#### Test 1C — Verify fallback route exists
```
GET http://localhost:8080/fallback/user-service
```
Expected response:
```json
{
  "status": "error",
  "message": "User Service is currently unavailable. Please try again later.",
  "service": "user-service"
}
```

**What to observe in logs:**
```powershell
kubectl logs deployment/api-gateway -n e-commerce --tail=30
```
Look for lines like: `RoutePredicateHandlerMapping - Mapping [GET /api/users]`

---

## Pattern 2 — Service Discovery

**What it does:** Services talk to each other by DNS name (e.g., `mysql`, `kafka`, `redis`) — not hardcoded IPs. Kubernetes DNS resolves these names automatically.

**Code location:** All `application.yml` files — datasource, kafka, redis sections

### Steps to verify

#### Step 2A — Verify Kubernetes DNS resolves service names
```powershell
# Exec into any running pod and ping services by DNS name
kubectl exec -it deployment/user-service -n e-commerce -- sh

# Inside the pod:
nslookup mysql
nslookup redis
nslookup kafka
nslookup user-service
```
Expected: Each lookup returns a ClusterIP address — not an error.

#### Step 2B — Verify services are registered
```powershell
kubectl get endpoints -n e-commerce
```
Expected: Every service has at least one endpoint IP (not `<none>`).

#### Step 2C — Postman indirect verification
If `GET http://localhost:8080/api/users` returns data from MySQL, discovery is working — because user-service resolved `mysql` DNS to connect to the database.

---

## Pattern 3 — Circuit Breaker (Gateway Level)

**What it does:** When a downstream service fails, the gateway stops forwarding requests and returns a fallback response. Prevents cascading failures.

**Code location:**
- `api-gateway/src/main/resources/application.yml` — `CircuitBreaker` filter per route
- `api-gateway/src/main/java/com/key/gateway/controller/FallbackController.java`

**Configuration:** `failureRateThreshold: 50%`, `waitDuration: 5s`, `slidingWindowSize: 10`

### Steps to reproduce

#### Step 3-1 — Confirm service works normally
```
GET http://localhost:8080/api/users
```
Note: Should return 200 (or 404 if no users yet — that is still a success from gateway's perspective, not a failure).

#### Step 3-2 — Kill the user-service
```powershell
kubectl scale deployment user-service --replicas=0 -n e-commerce
```

#### Step 3-3 — Send requests (trigger circuit breaker)
In Postman, send:
```
GET http://localhost:8080/api/users
```
Expected response (fallback body, HTTP 200 from gateway):
```json
{
  "status": "error",
  "message": "User Service is currently unavailable. Please try again later.",
  "service": "user-service"
}
```
> The gateway routes to `/fallback/user-service` instead of calling the dead service.

#### Step 3-4 — Verify circuit is open
Send the same request 10+ times. It should immediately return the fallback without any delay (circuit is fully open, not even trying).

#### Step 3-5 — Restore user-service
```powershell
kubectl scale deployment user-service --replicas=1 -n e-commerce
```
Wait ~30 seconds for the pod to start, then send the request again — it should return real data.

**Repeat for other services:**
- Replace `user-service` with `cart-service`, `order-service`, etc.
- Replace the URL path accordingly

---

## Pattern 4 — Circuit Breaker (Service Level)

**What it does:** Inside each service, Resilience4j annotations protect service methods — if the internal DB call or downstream call fails repeatedly, the circuit opens and a local fallback is returned.

**Code location:**
- `user-service/src/main/java/com/key/userservice/service/UserService.java`
- Method annotations: `@CircuitBreaker(name = "user-service", fallbackMethod = "createUserFallback")`

**Configuration in `application.yml`:**
```yaml
resilience4j:
  circuitbreaker:
    configs:
      default:
        sliding-window-size: 10
        minimum-number-of-calls: 5
        failure-rate-threshold: 50        # Opens after 50% failures
        wait-duration-in-open-state: 5s   # Stays open for 5 seconds
```

### IDE Debugger Steps

#### Step 4-1 — Set breakpoints in UserService
Open `UserService.java` and add breakpoints on:
- Line: `public CompletableFuture<UserDto> createUser(...)` — entry
- Line: `User savedUser = userRepository.save(user)` — DB call
- Line: `public CompletableFuture<UserDto> createUserFallback(...)` — fallback entry

#### Step 4-2 — Set breakpoint in fallback
```java
// UserService.java
public CompletableFuture<UserDto> createUserFallback(UserRegistrationDto registrationDto, Exception exception) {
    log.error("Fallback triggered for user creation: {}", exception.getMessage()); // ← BREAKPOINT HERE
    ...
}
```

#### Step 4-3 — Send a valid request (verify happy path)
```
POST http://localhost:8081/api/users
Content-Type: application/json

{
  "username": "testuser1",
  "email": "test1@example.com",
  "password": "password123",
  "firstName": "Test",
  "lastName": "User"
}
```
Debugger should pause at `createUser` entry → DB save → return DTO (fallback NOT hit).

#### Step 4-4 — Trigger the fallback (force circuit open)
To observe fallback without changing code:
1. Stop MySQL: `kubectl scale deployment mysql --replicas=0 -n e-commerce`
2. Send the same POST request via Postman
3. Debugger pauses in `createUserFallback` — exception will be a DB connection error
4. Resume MySQL: `kubectl scale deployment mysql --replicas=1 -n e-commerce`

---

## Pattern 5 — Retry (Gateway Level)

**What it does:** If a service returns `502 BAD_GATEWAY` or `503 SERVICE_UNAVAILABLE`, the gateway retries the request up to 3 times before giving up.

**Code location:** `api-gateway/src/main/resources/application.yml` — `Retry` filter in each route

**Configuration:**
```yaml
- name: Retry
  args:
    retries: 3
    statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE
    methods: GET,POST
    backoff:
      firstBackoff: 10ms
      maxBackoff: 50ms
      factor: 2
```

### Steps to observe

#### Step 5-1 — Watch gateway logs in real time
```powershell
kubectl logs -f deployment/api-gateway -n e-commerce
```

#### Step 5-2 — Cause a transient failure
Restart a service pod (it will briefly return 503 during restart):
```powershell
kubectl rollout restart deployment/cart-service -n e-commerce
```

#### Step 5-3 — Immediately send requests
While the pod is restarting, in Postman:
```
GET http://localhost:8080/api/carts/user/1
```

**Watch in gateway logs:** You will see retry attempts logged as multiple requests arriving at the service within milliseconds.

> **Note:** Retry only fires on `502`/`503`. For normal `404` or `500`, no retry occurs — it is returned immediately.

---

## Pattern 6 — Rate Limiting (Service Level)

**What it does:** Each service controller has `@RateLimiter` — allows only 10 requests/second per instance. The 11th request in the same second gets HTTP 429.

**Code location:**
- All controllers: `@RateLimiter(name = "user-service", fallbackMethod = "rateLimitFallback")`
- Config: `resilience4j.ratelimiter.configs.default.limit-for-period: 10`

### Postman Steps

#### Step 6-1 — Set up a Collection Runner test

1. Create a Postman collection with one request:
   ```
   GET http://localhost:8080/api/users
   ```

2. In Postman, click **Run collection**
3. Set: **Iterations = 20**, **Delay = 0ms** (zero delay = fire as fast as possible)
4. Click **Run**

#### Step 6-2 — Observe results
- Requests 1–10: `200 OK`
- Requests 11–20: `429 Too Many Requests` with body:
  ```
  Rate limit exceeded. Please try again later.
  ```

#### Step 6-3 — Wait 1 second and retry
After 1 second (the `limit-refresh-period`), the counter resets. Send 10 more — all should return 200 again.

#### Step 6-4 — Debugger verification
In `UserController.java`, set breakpoint in `rateLimitFallback`:
```java
public ResponseEntity<String> rateLimitFallback(Exception exception) {
    log.warn("Rate limit exceeded: {}", exception.getMessage()); // ← BREAKPOINT
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)...
}
```
When 429 fires, debugger pauses here showing the exception type is `RequestNotPermitted`.

> **Note:** Gateway-level `RequestRateLimiter` (Redis-backed) is **enabled** on api-gateway. Service-level Resilience4j rate limiters (10 req/sec) provide a second layer.

---

## Pattern 7 — Bulkhead

**What it does:** Limits the number of **concurrent** calls into a service to 10 at a time. If 11 threads try to call the same method simultaneously, the 11th waits up to 1 second, then fails with a bulkhead exception.

**Code location:** `UserService.java` — `@Bulkhead(name = "user-service")` stacked on each method

**Configuration:**
```yaml
resilience4j:
  bulkhead:
    configs:
      default:
        max-concurrent-calls: 10
        max-wait-duration: 1s
```

### Steps to reproduce (requires parallel requests)

#### Step 7-1 — Use Postman Collection Runner (parallel)
Postman's runner is sequential, not parallel. To truly test bulkhead:

**Option A — Multiple Postman windows**
Open 12 Postman windows and click Send simultaneously.

**Option B — Use curl in multiple PowerShell windows**
```powershell
# Run this in 12 separate PowerShell tabs simultaneously
for ($i = 1; $i -le 12; $i++) {
    Invoke-WebRequest -Uri "http://localhost:8080/api/users" -Method GET
}
```

**Option C — IDE debugger (easier to see)**
1. Set a breakpoint inside `getUserById` in `UserService.java` at the DB call line
2. Send 12 requests rapidly via Postman Collection Runner (the debugger will hold 10 suspended threads)
3. The 11th/12th requests will get a bulkhead exception and fall to fallback

#### Step 7-2 — What to observe
- First 10 concurrent calls: proceed
- 11th+ concurrent calls: `BulkheadFullException` → falls to the service-level fallback method returning null/error

---

## Pattern 8 — Timeout (TimeLimiter)

**What it does:** If a service method takes longer than 3 seconds, it is automatically cancelled and the timeout fallback is invoked.

**Code location:** `UserService.java` — `@TimeLimiter(name = "user-service")` on all service methods

**Configuration:**
```yaml
resilience4j:
  timelimiter:
    configs:
      default:
        timeout-duration: 3s
        cancel-running-future: true
```

### Debugger Steps (only reliable way to reproduce this)

#### Step 8-1 — Set a slow breakpoint
In `UserService.java`, find `getUserById`:
```java
public CompletableFuture<UserDto> getUserById(Long id) {
    User user = userRepository.findById(id)  // ← BREAKPOINT HERE
        .orElseThrow(...);
    return CompletableFuture.completedFuture(userMapper.toDto(user));
}
```

#### Step 8-2 — Pause execution for >3 seconds
1. Send: `GET http://localhost:8081/api/users/1`
2. Debugger pauses at the breakpoint
3. Wait **4+ seconds** without resuming
4. Resume the debugger

#### Step 8-3 — Observe result
- Postman receives: `TimeoutException` → fallback `getUserFallback` is called → returns `null` body
- Debugger should also pause at the `getUserFallback` method if you add a breakpoint there

---

## Pattern 9 — Database per Service

**What it does:** Each microservice has its own isolated database schema. No service can access another service's data directly.

**Code location:** Each service's `application.yml` datasource URL points to its own schema.

### Verification Steps

#### Step 9-1 — Access MySQL and list all schemas
```powershell
kubectl exec -it deployment/mysql -n e-commerce -- mysql -u root -proot -e "SHOW DATABASES;"
```
Expected output (8 separate schemas):
```
+--------------------+
| Database           |
+--------------------+
| user_service       |
| cart_service       |
| order_service      |
| payment_service    |
| invoice_service    |
| inventory_service  |
| delivery_service   |
+--------------------+
```

#### Step 9-2 — Verify tables are isolated
```powershell
# user_service schema only has user tables
kubectl exec -it deployment/mysql -n e-commerce -- mysql -u root -proot -e "USE user_service; SHOW TABLES;"

# order_service schema only has order tables
kubectl exec -it deployment/mysql -n e-commerce -- mysql -u root -proot -e "USE order_service; SHOW TABLES;"
```

#### Step 9-3 — Create a user and verify it is only in user_service
```
POST http://localhost:8080/api/users
Content-Type: application/json

{
  "username": "alice",
  "email": "alice@example.com",
  "password": "password123",
  "firstName": "Alice",
  "lastName": "Smith"
}
```
Then verify:
```powershell
# User exists in user_service
kubectl exec -it deployment/mysql -n e-commerce -- mysql -u root -proot -e "SELECT * FROM user_service.users;"

# User does NOT exist in order_service (shows no rows or no such table)
kubectl exec -it deployment/mysql -n e-commerce -- mysql -u root -proot -e "SELECT * FROM order_service.orders;"
```

---

## Pattern 10 — Saga / Event-Driven (Kafka Producer)

**What it does:** When an order, payment, or other business event happens, the service publishes an event to a Kafka topic. Other services can consume these events to complete the distributed transaction chain.

**Code location:**
- `order-service/src/main/java/com/key/orderservice/producer/OrderEventProducer.java`
- Same pattern in: `UserEventProducer`, `CartEventProducer`, `PaymentEventProducer`, `InvoiceEventProducer`, `InventoryEventProducer`, `DeliveryEventProducer`

> **Current status:** Producer and consumer sides **fully implemented** for saga (outbox, idempotency, DLT, compensation). See [`KAFKA_IMPLEMENTATION.md`](KAFKA_IMPLEMENTATION.md) and [`docs/saga-flow.md`](docs/saga-flow.md).

### Steps to reproduce (Kafka producer)

#### Step 10-1 — Create an order (triggers event publish)
```
POST http://localhost:8080/api/orders
Content-Type: application/json

{
  "userId": 1,
  "shippingAddress": "123 Main St",
  "shippingCity": "Mumbai",
  "shippingState": "MH",
  "shippingPostalCode": "400001",
  "shippingCountry": "India",
  "items": [
    {
      "productId": 1,
      "productName": "Laptop",
      "price": 999.99,
      "quantity": 1
    }
  ]
}
```

#### Step 10-2 — Check order-service logs for Kafka publish
```powershell
kubectl logs deployment/order-service -n e-commerce --tail=30
```
Look for: `Publishing order event: OrderEvent[orderId=1, ...]`

#### Step 10-3 — Verify the message arrived in Kafka (consume from topic)
```powershell
kubectl exec -it deployment/kafka -n e-commerce -- bash -c "kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic orders --from-beginning --max-messages 5"
```
You should see the serialized event JSON appear in the output.

#### Step 10-4 — Debugger verification
In `OrderEventProducer.java`, set breakpoint on:
```java
kafkaTemplate.send(orderEventsTopic, event.getOrderId().toString(), event);
```
When `POST /api/orders` executes, the debugger will pause here, and you can inspect the full event object before it is published.

---

## Pattern 11 — Anti-Corruption Layer (DTO + Mapper)

**What it does:** The API exposes DTOs (Data Transfer Objects), not raw JPA entities. An internal mapper class translates between entity ↔ DTO. This isolates the internal data model from the external API contract.

**Code location:**
- `user-service/src/main/java/com/key/userservice/mapper/UserMapper.java`
- `user-service/src/main/java/com/key/userservice/entity/User.java` (internal)
- `user-service/src/main/java/com/key/userservice/dto/UserDto.java` (external)

### Debugger Steps

#### Step 11-1 — Set breakpoints in UserMapper
Open `UserMapper.java` and set breakpoints on `toDto()` and `toEntity()` methods.

#### Step 11-2 — Send a GET user request
```
GET http://localhost:8081/api/users/1
```
Debugger pauses in `toDto()`. Inspect:
- `user` parameter: raw JPA entity with all internal fields
- Return value `UserDto`: only the fields appropriate for the API response

#### Step 11-3 — Send a POST user request
```
POST http://localhost:8081/api/users
Content-Type: application/json

{
  "username": "bob",
  "email": "bob@example.com",
  "password": "password123",
  "firstName": "Bob",
  "lastName": "Jones"
}
```
Debugger pauses in `toEntity()`. Observe that the raw `User` entity has fields like `createdAt`, `updatedAt`, `id` that the DTO never exposed to the caller.

#### Step 11-4 — Postman verification
The API response for a user should NOT include raw database fields like internal audit timestamps unless mapped explicitly. Compare the `UserDto` fields to the `User` entity fields in the code.

---

## Pattern 12 — Configuration Externalization

**What it does:** All environment-specific configuration (database URLs, Kafka brokers, Redis host) is injected via Kubernetes ConfigMaps and Secrets — not hardcoded in application code.

**Code location:**
- `k8s/configmap.yaml` — non-sensitive config
- `k8s/secret.yaml` — sensitive credentials (Base64 encoded)

### Verification Steps

#### Step 12-1 — View the ConfigMap
```powershell
kubectl get configmap app-config -n e-commerce -o yaml
```
You will see keys like `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `SPRING_DATA_REDIS_HOST`.

#### Step 12-2 — View the Secret (decoded)
```powershell
kubectl get secret db-secret -n e-commerce -o yaml
```
The values are Base64 — to decode:
```powershell
[System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String("cm9vdA=="))
# Output: root
```

#### Step 12-3 — Verify env vars injected into pod
```powershell
kubectl exec -it deployment/user-service -n e-commerce -- env | findstr SPRING
```
You should see:
```
SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092
SPRING_DATA_REDIS_HOST=redis
SPRING_DATA_REDIS_PORT=6379
SPRING_DATASOURCE_URL=jdbc:mysql://mysql:3306/user_service
```

#### Step 12-4 — Change-proof test
The app uses `${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/user_service}` in `application.yml` — the part after `:` is the local fallback default. The K8s env var overrides it at runtime.

---

## Pattern 13 — Health Check

**What it does:** Spring Boot Actuator exposes health endpoints. Kubernetes uses liveness and readiness probes hitting these endpoints to decide if a pod should receive traffic.

**Code location:**
- All services expose: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`
- K8s probes configured in all `*-deployment.yaml` files

### Postman Steps

#### Step 13-1 — Gateway health
```
GET http://localhost:8080/actuator/health
```
Expected:
```json
{"status": "UP"}
```

#### Step 13-2 — All actuator links on gateway
```
GET http://localhost:8080/actuator
```
Returns a JSON map of all available actuator endpoint URLs.

#### Step 13-3 — Direct service health (needs port-forward per service)
```powershell
kubectl port-forward svc/user-service 8081:8081 -n e-commerce
```
Then in Postman:
```
GET http://localhost:8081/actuator/health
```
Expected (detailed view):
```json
{
  "status": "UP",
  "components": {
    "db": { "status": "UP" },
    "diskSpace": { "status": "UP" },
    "redis": { "status": "UP" }
  }
}
```

#### Step 13-4 — Kubernetes probe verification
```powershell
kubectl describe pod <user-service-pod-name> -n e-commerce
```
Scroll to the `Conditions` and `Events` section. Liveness and readiness probe successes are logged here.

#### Step 13-5 — Simulate failed liveness probe
```powershell
# Scale MySQL down — user-service DB health check will fail
kubectl scale deployment mysql --replicas=0 -n e-commerce
# Wait 30 seconds, then check health
```
```
GET http://localhost:8081/actuator/health
```
Expected: `db` component shows `DOWN`. If this persists, Kubernetes may restart the pod.
```powershell
# Restore MySQL
kubectl scale deployment mysql --replicas=1 -n e-commerce
```

---

## Pattern 14 — Horizontal Scaling (HPA)

**What it does:** Kubernetes automatically scales service replicas up/down based on CPU and memory utilization.

**Code location:** `k8s/hpa.yaml` — HPA for all 8 services

**Configuration (per service):**
- `minReplicas: 1`, `maxReplicas: 5`
- Scale up at: `CPU > 70%` or `Memory > 80%`

### Verification Steps

#### Step 14-1 — Check HPA status
```powershell
kubectl get hpa -n e-commerce
```
Expected:
```
NAME                    REFERENCE              TARGETS         MINPODS   MAXPODS   REPLICAS
api-gateway-hpa         Deployment/api-gateway 10%/70%         1         5         1
user-service-hpa        Deployment/user-service 15%/70%        1         5         1
...
```
> If `TARGETS` shows `<unknown>/70%`, metrics-server is not running. Fix with:
> `minikube addons enable metrics-server`

#### Step 14-2 — Manually scale and watch HPA respond
```powershell
# Scale up manually
kubectl scale deployment user-service --replicas=3 -n e-commerce

# Watch pods
kubectl get pods -n e-commerce -w
```
After a few minutes with low CPU, HPA will scale back down to `minReplicas: 1`.

#### Step 14-3 — Watch HPA decisions
```powershell
kubectl describe hpa user-service-hpa -n e-commerce
```
Shows the current metrics and scale decisions in the `Events` section.

---

## Pattern 15 — Containerization

**What it does:** Each service is packaged into a Docker image based on a `Dockerfile`. The image is run as a Kubernetes pod.

**Code location:** Each service folder has a `Dockerfile` at its root (8 total).

### Verification Steps

#### Step 15-1 — List all built images in Minikube
```powershell
minikube image list
```
You should see all 8 service images listed (e.g., `user-service:1.0.0`, `api-gateway:1.0.1`).

#### Step 15-2 — Inspect a Dockerfile
```
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY build/libs/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
```

#### Step 15-3 — Rebuild an image (if you make code changes)
```powershell
# From the service directory
cd user-service
.\gradlew clean bootJar

# Build Docker image
docker build -t user-service:1.0.2 .

# Load into Minikube
minikube image load user-service:1.0.2

# Update the deployment to use new tag
kubectl set image deployment/user-service user-service=user-service:1.0.2 -n e-commerce
```

---

## Pattern 16 — Distributed Tracing

**What it does:** Every request is assigned a `traceId` and `spanId`. These IDs propagate across service calls, allowing you to trace a request end-to-end.

**Code location:**
- All `application.yml` files: `management.tracing.sampling.probability: 1.0`
- Log pattern includes `[traceId, spanId]` in each log line

> **Current status:** Tracing data is generated and logged. No Zipkin/Jaeger deployed — you cannot view traces in a UI yet.

### Verification Steps

#### Step 16-1 — Make a request and check the logs
```
GET http://localhost:8080/api/users/1
```

#### Step 16-2 — Check the logs for trace IDs
```powershell
kubectl logs deployment/api-gateway -n e-commerce --tail=20
kubectl logs deployment/user-service -n e-commerce --tail=20
```
Look for log lines containing a traceId, for example:
```
2026-05-20 17:00:01 INFO [user-service,abc123def456,abc123def456] ...
                              ^^^^ traceId  ^^^^ spanId
```
The same `traceId` should appear in both the gateway log and the user-service log for the same request.

#### Step 16-3 — (Future) Add Zipkin for UI visualization
To enable the tracing UI in the future, deploy Zipkin:
```powershell
kubectl run zipkin --image=openzipkin/zipkin --port=9411 -n e-commerce
kubectl expose pod zipkin --port=9411 --type=ClusterIP -n e-commerce
kubectl port-forward svc/zipkin 9411:9411 -n e-commerce
```
Then open `http://localhost:9411` in your browser to see the full trace UI.

---

## Pattern 17 — Caching (@Cacheable)

**What it does:** `GET` operations in services are annotated with `@Cacheable` — the first call hits the database, subsequent calls return cached data from memory, making them significantly faster.

**Code location:**
```java
// UserService.java
@Cacheable(value = "user-cache", key = "#id")
public CompletableFuture<UserDto> getUserById(Long id) { ... }
```

### Debugger Steps

#### Step 17-1 — Set breakpoints
In `UserService.java`, set breakpoints on:
- `User user = userRepository.findById(id)` — DB call line
- The `@Cacheable` method entry line

#### Step 17-2 — First request (cache miss — DB is called)
```
GET http://localhost:8081/api/users/1
```
Debugger pauses at DB call → user fetched from MySQL. Watch the log:
```
INFO Fetching user by ID: 1
```

#### Step 17-3 — Second request (cache hit — DB is NOT called)
Send the same request again:
```
GET http://localhost:8081/api/users/1
```
Debugger does NOT pause at the DB line — it was skipped because the result was returned from cache. The DB log line (`Fetching user by ID: 1`) also does not appear the second time.

#### Step 17-4 — Verify via response time in Postman
The second identical GET request should be noticeably faster (milliseconds vs tens of milliseconds for DB).

---

## Full End-to-End Flow

This reproduces a complete e-commerce purchase journey across all 7 services in order.

### Pre-requisite: Create a product in inventory

```
POST http://localhost:8080/api/inventory/products
Content-Type: application/json

{
  "sku": "LAPTOP-001",
  "name": "Gaming Laptop",
  "description": "High performance gaming laptop",
  "category": "Electronics",
  "price": 999.99,
  "quantity": 50,
  "reorderThreshold": 5
}
```
**Save the returned `id` as `{productId}`**

---

### Step 1 — Register a user

```
POST http://localhost:8080/api/users
Content-Type: application/json

{
  "username": "johndoe",
  "email": "john@example.com",
  "password": "password123",
  "firstName": "John",
  "lastName": "Doe",
  "phoneNumber": "+91-9876543210",
  "address": "101 MG Road",
  "city": "Bangalore",
  "state": "Karnataka",
  "postalCode": "560001",
  "country": "India"
}
```
**Save the returned `id` as `{userId}`**

---

### Step 2 — Add item to cart

```
POST http://localhost:8080/api/carts/user/{userId}/items
Content-Type: application/json

{
  "productId": 1,
  "productName": "Gaming Laptop",
  "price": 999.99,
  "quantity": 1
}
```

---

### Step 3 — Get cart (verify item added)

```
GET http://localhost:8080/api/carts/user/{userId}
```

---

### Step 4 — Place order

```
POST http://localhost:8080/api/orders
Content-Type: application/json

{
  "userId": {userId},
  "shippingAddress": "101 MG Road",
  "shippingCity": "Bangalore",
  "shippingState": "Karnataka",
  "shippingPostalCode": "560001",
  "shippingCountry": "India",
  "items": [
    {
      "productId": 1,
      "productName": "Gaming Laptop",
      "price": 999.99,
      "quantity": 1
    }
  ]
}
```
**Save the returned `id` as `{orderId}`**
After this request, check order-service logs for Kafka publish.

---

### Step 5 — Process payment

```
POST http://localhost:8080/api/payments
Content-Type: application/json

{
  "orderId": {orderId},
  "userId": {userId},
  "amount": 999.99,
  "paymentMethod": "CREDIT_CARD",
  "currency": "INR",
  "description": "Payment for order {orderId}"
}
```
**Save the returned `id` as `{paymentId}`**

---

### Step 6 — Create invoice

```
POST http://localhost:8080/api/invoices
Content-Type: application/json

{
  "orderId": {orderId},
  "userId": {userId},
  "amount": 999.99,
  "taxAmount": 179.99,
  "billingAddress": "101 MG Road",
  "billingCity": "Bangalore",
  "billingState": "Karnataka",
  "billingPostalCode": "560001",
  "billingCountry": "India"
}
```
**Save the returned `id` as `{invoiceId}`**

---

### Step 7 — Issue and pay invoice

```
POST http://localhost:8080/api/invoices/{invoiceId}/issue

POST http://localhost:8080/api/invoices/{invoiceId}/pay
```

---

### Step 8 — Create delivery

```
POST http://localhost:8080/api/delivery
Content-Type: application/json

{
  "orderId": {orderId},
  "userId": {userId},
  "deliveryAddress": "101 MG Road",
  "deliveryCity": "Bangalore",
  "deliveryState": "Karnataka",
  "deliveryPostalCode": "560001",
  "deliveryCountry": "India",
  "carrier": "BlueDart"
}
```

---

### Step 9 — Update delivery status

```
PUT http://localhost:8080/api/delivery/{deliveryId}/status?status=IN_TRANSIT
PUT http://localhost:8080/api/delivery/{deliveryId}/status?status=DELIVERED
```

---

### Step 10 — Update order status to COMPLETED

```
PUT http://localhost:8080/api/orders/{orderId}/status?status=COMPLETED
```

---

### Step 11 — Verify final state across services

```
GET http://localhost:8080/api/users/{userId}
GET http://localhost:8080/api/orders/user/{userId}
GET http://localhost:8080/api/payments/user/{userId}
GET http://localhost:8080/api/invoices/user/{userId}
GET http://localhost:8080/api/delivery/user/{userId}
```

---

## Quick Reference — All API Endpoints

### User Service (`/api/users`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/users` | Register user |
| GET | `/api/users` | Get all users |
| GET | `/api/users/{id}` | Get user by ID |
| GET | `/api/users/username/{username}` | Get user by username |
| PUT | `/api/users/{id}` | Update user |
| DELETE | `/api/users/{id}` | Delete user |

### Cart Service (`/api/carts`)
| Method | URL | Description |
|--------|-----|-------------|
| GET | `/api/carts/user/{userId}` | Get cart for user |
| POST | `/api/carts/user/{userId}/items` | Add item to cart |
| PUT | `/api/carts/user/{userId}/items/{productId}?quantity=N` | Update item quantity |
| DELETE | `/api/carts/user/{userId}/items/{productId}` | Remove item |
| DELETE | `/api/carts/user/{userId}` | Clear cart |

### Order Service (`/api/orders`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/orders` | Create order |
| GET | `/api/orders/{id}` | Get order by ID |
| GET | `/api/orders/number/{orderNumber}` | Get by order number |
| GET | `/api/orders/user/{userId}` | Get all orders for user |
| PUT | `/api/orders/{id}/status?status=COMPLETED` | Update order status |
| POST | `/api/orders/{id}/cancel` | Cancel order |

**Order status values:** `PENDING`, `CONFIRMED`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELLED`, `COMPLETED`

### Payment Service (`/api/payments`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/payments` | Create payment |
| GET | `/api/payments/{id}` | Get payment by ID |
| GET | `/api/payments/transaction/{transactionId}` | Get by transaction ID |
| GET | `/api/payments/order/{orderId}` | Get payments for order |
| GET | `/api/payments/user/{userId}` | Get payments for user |
| POST | `/api/payments/{id}/refund` | Refund payment |

**Payment methods:** `CREDIT_CARD`, `DEBIT_CARD`, `PAYPAL`, `BANK_TRANSFER`

### Invoice Service (`/api/invoices`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/invoices` | Create invoice |
| GET | `/api/invoices/{id}` | Get invoice by ID |
| GET | `/api/invoices/number/{invoiceNumber}` | Get by invoice number |
| GET | `/api/invoices/order/{orderId}` | Get invoices for order |
| GET | `/api/invoices/user/{userId}` | Get invoices for user |
| POST | `/api/invoices/{id}/issue` | Issue invoice |
| POST | `/api/invoices/{id}/pay` | Mark as paid |

### Inventory Service (`/api/inventory`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/inventory/products` | Create product |
| GET | `/api/inventory/products` | Get all products |
| GET | `/api/inventory/products/{id}` | Get product by ID |
| GET | `/api/inventory/products/sku/{sku}` | Get product by SKU |
| POST | `/api/inventory/stock` | Update stock |
| POST | `/api/inventory/stock/{productId}/reserve?quantity=N` | Reserve stock |

### Delivery Service (`/api/delivery`)
| Method | URL | Description |
|--------|-----|-------------|
| POST | `/api/delivery` | Create delivery |
| GET | `/api/delivery/{id}` | Get delivery by ID |
| GET | `/api/delivery/tracking/{trackingNumber}` | Get by tracking number |
| GET | `/api/delivery/order/{orderId}` | Get deliveries for order |
| GET | `/api/delivery/user/{userId}` | Get deliveries for user |
| PUT | `/api/delivery/{id}/status?status=IN_TRANSIT` | Update status |

**Delivery status values:** `PENDING`, `PROCESSING`, `SHIPPED`, `IN_TRANSIT`, `OUT_FOR_DELIVERY`, `DELIVERED`, `FAILED`, `RETURNED`

### Gateway Fallback Endpoints (direct test)
| Method | URL |
|--------|-----|
| GET | `/fallback/user-service` |
| GET | `/fallback/cart-service` |
| GET | `/fallback/order-service` |
| GET | `/fallback/payment-service` |
| GET | `/fallback/invoice-service` |
| GET | `/fallback/inventory-service` |
| GET | `/fallback/delivery-service` |

### Actuator Endpoints (health checks)
| URL | Description |
|-----|-------------|
| `/actuator` | All actuator links |
| `/actuator/health` | Overall health |
| `/actuator/health/liveness` | Liveness probe status |
| `/actuator/health/readiness` | Readiness probe status |
| `/actuator/metrics` | All metrics list |
| `/actuator/info` | Service info |

---

## Pattern Testing Summary

| Pattern | Primary Tool | Time to Test |
|---------|-------------|--------------|
| API Gateway Routing | Postman | 2 min |
| Service Discovery | kubectl | 2 min |
| Circuit Breaker (Gateway) | Postman + kubectl scale | 5 min |
| Circuit Breaker (Service) | Debugger + kubectl scale MySQL | 5 min |
| Retry | kubectl logs + pod restart | 3 min |
| Rate Limiter | Postman Collection Runner | 3 min |
| Bulkhead | Debugger (pause 10 threads) | 5 min |
| Timeout | Debugger (pause 4+ sec) | 3 min |
| Database per Service | kubectl exec MySQL | 3 min |
| Saga / Kafka Producer | Postman + kubectl exec Kafka | 5 min |
| Anti-Corruption Layer | Debugger in Mapper | 3 min |
| Config Externalization | kubectl get configmap/secret | 2 min |
| Health Check | Postman | 1 min |
| Horizontal Scaling | kubectl + HPA | 5 min |
| Containerization | minikube image list | 1 min |
| Distributed Tracing | kubectl logs (trace IDs) | 2 min |
| Caching | Debugger + timing | 3 min |

---

*Total estimated time to run all patterns end-to-end: ~60 minutes*
