# Flow 01 — User Registration

> **Status:** Coding complete  
> **Postman collection:** [01-user-registration.postman_collection.json](./01-user-registration.postman_collection.json)  
> **Next flow:** Browse Products (generate after you verify this one)

---

## What this flow does

A client registers a new account. `user-service` persists the user in MySQL, publishes a `CREATED` event to Kafka (`user-events`), and `notification-service` consumes that event and logs a welcome email (no real SMTP yet).

```mermaid
sequenceDiagram
    participant C as Client / Postman
    participant GW as api-gateway :8080
    participant US as user-service :8081
    participant DB as MySQL user_service
    participant K as Kafka user-events
    participant NS as notification-service :8088

    C->>GW: POST /api/users
    GW->>US: POST /api/users
    US->>US: validate + uniqueness check
    US->>DB: INSERT users
    US->>K: publish UserEvent CREATED
    US-->>C: 201 Created + UserDto
    K->>NS: UserEventConsumer.handleUserEvent
    NS->>NS: NotificationService.sendEmail (log)
```

---

## Microservices design patterns used

| Pattern | Where in this flow |
|---------|-------------------|
| **Database per service** | `user_service` MySQL schema owned by `user-service` only |
| **Event-driven architecture** | `UserEventProducer` → Kafka → `UserEventConsumer` |
| **Choreography (partial saga)** | No orchestrator; notification reacts to user event independently |
| **API Gateway** | Routes `/api/users/**` → `user-service:8081` |
| **DTO / layering** | `UserRegistrationDto` → `UserMapper` → `User` entity |
| **Resilience4j** | Circuit breaker, retry, bulkhead, time limiter on `UserService.createUser`; rate limiter on controller |
| **Distributed tracing** | Zipkin traceId/spanId in logs (Micrometer) |
| **CQRS (partial)** | Writes go to DB; reads later can use Redis `user-cache` (not used on create) |

**Not used in this flow:** Feign, Redis on write path, OAuth/JWT.

---

## Prerequisites before testing

Run from repo root: **`.\start.ps1`** (or double-click **`start.bat`**) — starts Minikube, deploys all services, and port-forwards everything.

| Dependency | How to reach (after `start.ps1`) |
|------------|----------------------------------|
| user-service | `http://localhost:8081` |
| api-gateway (optional) | `http://localhost:8080` |
| MySQL | `localhost:3307` → DB `user_service`, user `root`/`root` |
| Kafka | Pod healthy; `localhost:9092` if needed for tools |
| notification-service | Running for welcome email logs (no public REST API) |
| Redis | Required by user-service; **not written** on registration |

---

## Step-by-step flow (happy path)

### Step 1 — HTTP request

| Item | Value |
|------|--------|
| **Method** | `POST` |
| **URL (direct)** | `{{userServiceUrl}}/api/users` |
| **URL (via gateway)** | `{{gatewayUrl}}/api/users` |
| **Content-Type** | `application/json` |

**Sample body:**

```json
{
  "username": "john_doe_01",
  "email": "john.doe01@example.com",
  "password": "SecurePass123",
  "firstName": "John",
  "lastName": "Doe",
  "phoneNumber": "+1-555-0100",
  "address": "123 Main St",
  "city": "Austin",
  "state": "TX",
  "postalCode": "78701",
  "country": "US"
}
```

### Step 2 — Controller

| Service | Class | Method |
|---------|-------|--------|
| user-service | `com.key.userservice.controller.UserController` | `createUser(UserRegistrationDto)` |
| user-service | `com.key.userservice.controller.UserController` | `rateLimitFallback` (if rate limited → 429) |

### Step 3 — Service logic

| Service | Class | Method | What happens |
|---------|-------|--------|--------------|
| user-service | `com.key.userservice.service.UserService` | `createUser` | `existsByUsername` / `existsByEmail` checks |
| user-service | `com.key.userservice.mapper.UserMapper` | `toEntity` | Maps DTO → `User` entity |
| user-service | `com.key.userservice.repository.UserRepository` | `save` | Persists to `users` table |
| user-service | `com.key.userservice.service.UserService` | `createUser` | Builds `UserEvent` with `eventType = "CREATED"` |
| user-service | `com.key.userservice.producer.UserEventProducer` | `publishUserEvent` | Sends to topic `user-events`, key = `userId` |

### Step 4 — Async notification

| Service | Class | Method | What happens |
|---------|-------|--------|--------------|
| notification-service | `com.key.notificationservice.consumer.UserEventConsumer` | `handleUserEvent` | Filters `eventType == "CREATED"` |
| notification-service | `com.key.notificationservice.service.NotificationService` | `sendEmail` | Logs welcome email to console |

### Step 5 — HTTP response

| Field | Expected |
|-------|----------|
| Status | `201 Created` |
| Body | `UserDto` with `id`, `username`, `email`, `active: true` (password not returned) |

---

## Classes & methods reference (full map)

```
user-service
├── controller/UserController.java
│   └── createUser()
├── service/UserService.java
│   └── createUser()
│   └── createUserFallback()
├── mapper/UserMapper.java
│   └── toEntity(), toDto()
├── repository/UserRepository.java
│   └── existsByUsername(), existsByEmail(), save()
├── entity/User.java
├── dto/UserRegistrationDto.java
├── event/UserEvent.java
├── producer/UserEventProducer.java
│   └── publishUserEvent()
└── exception/GlobalExceptionHandler.java
    └── handleValidationException() → 400
    └── handleGenericException() → 500 (includes duplicate user)

notification-service
├── consumer/UserEventConsumer.java
│   └── handleUserEvent()
├── event/UserEvent.java
└── service/NotificationService.java
    └── sendEmail()

api-gateway
└── application.yml route: Path=/api/users/** → user-service:8081
```

---

## Postman test cases

Import **`01-user-registration.postman_collection.json`**.

Collection variables (edit for your environment):

| Variable | Example |
|----------|---------|
| `gatewayUrl` | `http://localhost:8080` |
| `userServiceUrl` | `http://localhost:8081` |
| `testUsername` | unique per run, e.g. `user_{{$timestamp}}` |
| `testEmail` | `user_{{$timestamp}}@test.com` |

### Positive cases

| # | Request name | Expected |
|---|--------------|----------|
| P1 | Register User (Direct — user-service) | `201`, body contains `id`, `username`, `email` |
| P2 | Register User (Via Gateway) | `201`, same as P1 |
| P3 | Get User By ID (verify persistence) | `200`, `id` matches P1; run after P1, set `userId` from response |
| P4 | Get User By Username | `200`, username matches registration |

### Negative cases

| # | Request name | Expected | Reason |
|---|--------------|----------|--------|
| N1 | Missing username | `400` | `@NotBlank` validation |
| N2 | Invalid email format | `400` | `@Email` validation |
| N3 | Password too short (< 8) | `400` | `@Size(min=8)` |
| N4 | Duplicate username | `409 Conflict` | `IllegalArgumentException` — username already exists |
| N5 | Duplicate email | `409 Conflict` | Same as N4 |
| N6 | Empty JSON body | `400` | Validation / malformed request |
| N7 | Get User — not found | `404` | `ResourceNotFoundException` on `GET /api/users/999999` |

> **Tip for N4/N5:** Run P1 first with fixed username/email, then run N4/N5 with the same values.

---

## Verification queries

### MySQL (DBeaver / CLI)

```sql
USE user_service;

SELECT id, username, email, active, created_at
FROM users
WHERE username = 'john_doe_01';

SELECT COUNT(*) AS cnt FROM users WHERE email = 'john.doe01@example.com';
```

### Kafka

**Topic:** `user-events`  
**Message key:** `userId` (string)  
**Event type:** `CREATED` (not `USER_CREATED`)

```bash
# List topics (inside Kafka pod or with kafka tools)
kubectl exec -it deploy/kafka -- kafka-topics.sh --bootstrap-server localhost:9092 --list

# Consume last messages (adjust pod name)
kubectl exec -it deploy/kafka -- kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 \
  --topic user-events \
  --from-beginning \
  --max-messages 5
```

**Expected JSON fields:** `eventId`, `eventType`, `userId`, `username`, `email`, `timestamp`

### Redis

Registration **does not** write Redis. After **P3 Get User By ID**, a cache entry may appear:

```bash
redis-cli KEYS "user-cache::*"
redis-cli GET "user-cache::<userId>"
```

Second `GET /api/users/{id}` should hit cache (fewer DB queries in logs: no `select` from Hibernate on hit).

### Logs

**user-service:**

```bash
kubectl logs -f deploy/user-service | findstr /i "Creating new user Publishing user event User created"
```

**notification-service:**

```bash
kubectl logs -f deploy/notification-service | findstr /i "User event received EMAIL NOTIFICATION Welcome"
```

Expected notification log block:

```
User event received: type=CREATED, userId=...
========== EMAIL NOTIFICATION ==========
To: john.doe01@example.com
Subject: Welcome to E-Commerce
```

### Zipkin (optional)

Search trace for `POST /api/users` — spans should include `user-service` and, if gateway used, `api-gateway`.

---

## End-to-end manual test script

1. Port-forward MySQL, user-service (or gateway), ensure Kafka + notification-service pods are `Running`.
2. Import Postman collection → run **P1 Register (Direct)**.
3. Copy `id` from response → set collection variable `userId`.
4. Run **P3 Get User By ID** → confirm `200`.
5. Check MySQL row exists.
6. Check notification-service logs for welcome email.
7. (Optional) Consume `user-events` from Kafka.
8. Run **N4** with same username → confirm `500` (document if you later fix to `409 Conflict`).

---

## Troubleshooting

| Symptom | Likely cause |
|---------|----------------|
| `201` but no welcome email | notification-service down or Kafka consumer lag |
| `500` on create with valid body | Kafka publish failed, or duplicate user |
| Connection refused | Port-forward not active or wrong `userServiceUrl` |
| Gateway 503 | user-service pod not ready |
| Kafka `InconsistentClusterIdException` | Restart Kafka + Zookeeper pods (see ops notes) |

---

## Flow completion checklist

- [ ] `POST /api/users` returns `201` with `id`
- [ ] Row exists in `user_service.users`
- [ ] Message on `user-events` with `eventType: CREATED`
- [ ] notification-service logs welcome email
- [ ] Negative cases N1–N3 return `400`
- [ ] Duplicate user N4/N5 return `500` (current implementation)

---

*Reply **ok** when verified — next document: **Flow 02 — Browse Products**.*
