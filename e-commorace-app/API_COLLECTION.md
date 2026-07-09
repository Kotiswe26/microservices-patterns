# E-Commerce Platform — API Reference

Complete API reference for all microservices, aligned with controller code and `api-collection.json` (Postman).

---

## Quick start

### 1. Start the cluster and port-forward

```powershell
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
# Or all services: .\port-forward-all.bat
```

### 2. Base URLs

| Usage | URL | When |
|--------|-----|------|
| **Business APIs (recommended)** | `http://localhost:8080` | Through API Gateway |
| Direct service (debug) | `http://localhost:8081` … `8087` | Per-service port-forward |
| Health (per service) | `http://localhost:808X/actuator/health` | Direct port only |

### 3. Postman

Import **`api-collection.json`**. Set variables after each create response:

| Variable | Set from response field |
|----------|-------------------------|
| `userId` | User create → `id` |
| `productId` | Product create → `id` |
| `orderId` | Order create → `id` |
| `paymentId` | Payment create → `id` |
| `invoiceId` | Invoice create → `id` |
| `deliveryId` | Delivery create → `id` |

### 4. Headers

All JSON bodies:

```
Content-Type: application/json
```

---

## Architecture

```mermaid
flowchart LR
  Client[Postman / Browser] --> GW[API Gateway :8080]
  GW --> U[User :8081]
  GW --> C[Cart :8082]
  GW --> O[Order :8083]
  GW --> P[Payment :8084]
  GW --> I[Invoice :8085]
  GW --> Inv[Inventory :8086]
  GW --> D[Delivery :8087]
```

Gateway routes use in-cluster DNS (`http://user-service:8081`, etc.). Circuit breaker fallbacks: `/fallback/{service-name}` → **503** when downstream is unavailable.

---

## Endpoint index (all APIs)

### Business APIs (via gateway `http://localhost:8080`)

| # | Method | Path | Service | Description |
|---|--------|------|---------|-------------|
| **User** |
| 1 | POST | `/api/users` | user | Register user |
| 2 | GET | `/api/users/{id}` | user | Get user by ID |
| 3 | GET | `/api/users/username/{username}` | user | Get user by username |
| 4 | GET | `/api/users` | user | List all users |
| 5 | PUT | `/api/users/{id}` | user | Update user |
| 6 | DELETE | `/api/users/{id}` | user | Delete user |
| **Cart** |
| 7 | GET | `/api/carts/user/{userId}` | cart | Get cart |
| 8 | POST | `/api/carts/user/{userId}/items` | cart | Add item |
| 9 | PUT | `/api/carts/user/{userId}/items/{productId}?quantity=` | cart | Update quantity |
| 10 | DELETE | `/api/carts/user/{userId}/items/{productId}` | cart | Remove item |
| 11 | DELETE | `/api/carts/user/{userId}` | cart | Clear cart |
| **Inventory** |
| 12 | POST | `/api/inventory/products` | inventory | Create product |
| 13 | GET | `/api/inventory/products/{id}` | inventory | Get product by ID |
| 14 | GET | `/api/inventory/products/sku/{sku}` | inventory | Get product by SKU |
| 15 | GET | `/api/inventory/products` | inventory | List products |
| 16 | POST | `/api/inventory/stock` | inventory | Adjust stock |
| 17 | POST | `/api/inventory/stock/{productId}/reserve?quantity=` | inventory | Reserve stock |
| **Order** |
| 18 | POST | `/api/orders` | order | Create order |
| 19 | GET | `/api/orders/{id}` | order | Get order by ID |
| 20 | GET | `/api/orders/number/{orderNumber}` | order | Get by order number |
| 21 | GET | `/api/orders/user/{userId}` | order | List orders for user |
| 22 | PUT | `/api/orders/{id}/status?status=` | order | Update status |
| 23 | POST | `/api/orders/{id}/cancel` | order | Cancel order |
| **Payment** |
| 24 | POST | `/api/payments` | payment | Create payment |
| 25 | GET | `/api/payments/{id}` | payment | Get payment by ID |
| 26 | GET | `/api/payments/transaction/{transactionId}` | payment | Get by transaction ID |
| 27 | GET | `/api/payments/order/{orderId}` | payment | Payments for order |
| 28 | GET | `/api/payments/user/{userId}` | payment | Payments for user |
| 29 | POST | `/api/payments/{id}/refund` | payment | Refund payment |
| **Invoice** |
| 30 | POST | `/api/invoices` | invoice | Create invoice |
| 31 | GET | `/api/invoices/{id}` | invoice | Get invoice by ID |
| 32 | GET | `/api/invoices/number/{invoiceNumber}` | invoice | Get by invoice number |
| 33 | GET | `/api/invoices/order/{orderId}` | invoice | Invoices for order |
| 34 | GET | `/api/invoices/user/{userId}` | invoice | Invoices for user |
| 35 | POST | `/api/invoices/{id}/issue` | invoice | Issue invoice |
| 36 | POST | `/api/invoices/{id}/pay` | invoice | Mark invoice paid |
| **Delivery** |
| 37 | POST | `/api/delivery` | delivery | Create delivery |
| 38 | GET | `/api/delivery/{id}` | delivery | Get delivery by ID |
| 39 | GET | `/api/delivery/tracking/{trackingNumber}` | delivery | Get by tracking number |
| 40 | GET | `/api/delivery/order/{orderId}` | delivery | Deliveries for order |
| 41 | GET | `/api/delivery/user/{userId}` | delivery | Deliveries for user |
| 42 | PUT | `/api/delivery/{id}/status?status=` | delivery | Update delivery status |

### Gateway fallbacks (circuit breaker open)

| Method | Path | Status | Body |
|--------|------|--------|------|
| Any | `/fallback/user-service` | 503 | `{ "status":"error", "message":"...", "service":"user-service" }` |
| Any | `/fallback/cart-service` | 503 | same pattern |
| Any | `/fallback/order-service` | 503 | same pattern |
| Any | `/fallback/payment-service` | 503 | same pattern |
| Any | `/fallback/invoice-service` | 503 | same pattern |
| Any | `/fallback/inventory-service` | 503 | same pattern |
| Any | `/fallback/delivery-service` | 503 | same pattern |

### Health & actuator (direct port per service)

| Service | Port | Paths |
|---------|------|--------|
| api-gateway | 8080 | `/actuator`, `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info` |
| user-service | 8081 | `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` |
| cart-service | 8082 | same |
| order-service | 8083 | same |
| payment-service | 8084 | same |
| invoice-service | 8085 | same |
| inventory-service | 8086 | same |
| delivery-service | 8087 | same |

Gateway health: `GET http://localhost:8080/actuator/health` only proves the gateway is up, not all microservices.

---

## E2E checkout flow (recommended order)

See **`E2E_STEPS_2_8.md`** for step-by-step reference (steps 2–8): request bodies, internal behavior, DB checks, and verification SQL.

Run via Postman folder **09 - E2E Flow** or manually:

| Step | API | Save variable |
|------|-----|---------------|
| 1 | `GET /actuator/health` (gateway) | — |
| 2 | `POST /api/inventory/products` | `productId` ← `id` |
| 3 | `POST /api/users` | `userId` ← `id` |
| 4 | `POST /api/carts/user/{userId}/items` | — |
| 5 | `POST /api/orders` | `orderId` ← `id` |
| 6 | `POST /api/payments` | `paymentId` ← `id` |
| 7 | `POST /api/invoices` | `invoiceId` ← `id` |
| 8 | `POST /api/delivery` | `deliveryId` ← `id` |

Use a **unique SKU** and **username** on each full test run to avoid duplicate-key errors.

---

## User Service

**Base path:** `/api/users`  
**Direct port:** 8081  
**Rate limiter:** Resilience4j on controller (`10` req/s default in `application.yml`)

### POST `/api/users` — Create user

**Status:** `201 Created`

**Required body fields:** `username`, `email`, `password` (min 8 chars), `firstName`, `lastName`

```json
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

**Response:** `UserDto` with `id`, `username`, `email`, names, address fields, `active`.

### GET `/api/users/{id}` — Get by ID

**Status:** `200 OK` | `404` if not found

### GET `/api/users/username/{username}` — Get by username

**Status:** `200 OK`

### GET `/api/users` — List all users

**Status:** `200 OK` — array of `UserDto`

### PUT `/api/users/{id}` — Update user

**Status:** `200 OK` — body is `UserDto` (no password field)

```json
{
  "username": "johndoe",
  "email": "john.updated@example.com",
  "firstName": "John",
  "lastName": "Doe",
  "phoneNumber": "+91-9876543210",
  "address": "101 MG Road",
  "city": "Bangalore",
  "state": "Karnataka",
  "postalCode": "560001",
  "country": "India",
  "active": true
}
```

### DELETE `/api/users/{id}` — Delete user

**Status:** `204 No Content`

---

## Cart Service

**Base path:** `/api/carts`  
**Direct port:** 8082

### GET `/api/carts/user/{userId}` — Get cart

**Status:** `200 OK` — `CartDto` with `id`, `userId`, `items[]`, totals

### POST `/api/carts/user/{userId}/items` — Add item

**Status:** `200 OK`

**Required body:** `productId`, `productName`, `price`, `quantity` (min 1)

```json
{
  "productId": 1,
  "productName": "Gaming Laptop",
  "price": 999.99,
  "quantity": 1
}
```

### PUT `/api/carts/user/{userId}/items/{productId}?quantity=2` — Update quantity

**Query:** `quantity` (Integer, required)  
**Status:** `200 OK`

### DELETE `/api/carts/user/{userId}/items/{productId}` — Remove item

**Status:** `200 OK`

### DELETE `/api/carts/user/{userId}` — Clear cart

**Status:** `200 OK`

---

## Inventory Service

**Base path:** `/api/inventory`  
**Direct port:** 8086  
**Note:** Field is `quantity`, not `availableQuantity`, on create.

### POST `/api/inventory/products` — Create product

**Status:** `201 Created`

```json
{
  "sku": "LAPTOP-001",
  "name": "Gaming Laptop",
  "description": "High performance laptop",
  "category": "Electronics",
  "price": 999.99,
  "quantity": 50,
  "reorderThreshold": 5
}
```

**Response:** `ProductDto` — `id`, `sku`, `name`, `price`, `availableQuantity`, `reservedQuantity`, `totalQuantity`, `reorderThreshold`, `status` (`ACTIVE`)

### GET `/api/inventory/products/{id}`

**Status:** `200 OK`

### GET `/api/inventory/products/sku/{sku}`

**Status:** `200 OK` — example SKU: `LAPTOP-001`

### GET `/api/inventory/products`

**Status:** `200 OK` — list of products

### POST `/api/inventory/stock` — Update stock

**Status:** `200 OK` — positive `quantity` adds stock; negative removes

```json
{
  "productId": 1,
  "quantity": 10
}
```

### POST `/api/inventory/stock/{productId}/reserve?quantity=1`

**Query:** `quantity` (Integer)  
**Status:** `200 OK` — reserves stock for an order

---

## Order Service

**Base path:** `/api/orders`  
**Direct port:** 8083  
**Kafka:** Publishes order events on create (producer only).

### POST `/api/orders` — Create order

**Status:** `201 Created`

```json
{
  "userId": 1,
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

**Response:** `OrderDto` — includes `id`, `orderNumber`, `userId`, `status`, line items, totals.

### GET `/api/orders/{id}`

**Status:** `200 OK`

### GET `/api/orders/number/{orderNumber}`

**Status:** `200 OK` — use `orderNumber` from create response (e.g. `ORD-...`)

### GET `/api/orders/user/{userId}`

**Status:** `200 OK` — array of orders

### PUT `/api/orders/{id}/status?status=CONFIRMED`

**Query:** `status` — enum: `PENDING`, `CONFIRMED`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELLED`  
**Status:** `200 OK`

### POST `/api/orders/{id}/cancel`

**Status:** `200 OK`

---

## Payment Service

**Base path:** `/api/payments`  
**Direct port:** 8084

### POST `/api/payments` — Create payment

**Status:** `201 Created`

```json
{
  "orderId": 1,
  "userId": 1,
  "amount": 999.99,
  "paymentMethod": "CREDIT_CARD",
  "currency": "INR",
  "description": "Payment for order 1"
}
```

**paymentMethod enum:** `CREDIT_CARD`, `DEBIT_CARD`, `PAYPAL`, `BANK_TRANSFER`

**Response:** includes `id`, `transactionId` (use for GET by transaction).

### GET `/api/payments/{id}`

### GET `/api/payments/transaction/{transactionId}`

### GET `/api/payments/order/{orderId}`

### GET `/api/payments/user/{userId}`

### POST `/api/payments/{id}/refund`

**Status:** `200 OK`

---

## Invoice Service

**Base path:** `/api/invoices`  
**Direct port:** 8085

### POST `/api/invoices` — Create invoice

**Status:** `201 Created`

```json
{
  "orderId": 1,
  "userId": 1,
  "amount": 999.99,
  "taxAmount": 179.99,
  "billingAddress": "101 MG Road",
  "billingCity": "Bangalore",
  "billingState": "Karnataka",
  "billingPostalCode": "560001",
  "billingCountry": "India"
}
```

Optional: `dueDate` (ISO datetime).

### GET `/api/invoices/{id}`

### GET `/api/invoices/number/{invoiceNumber}`

### GET `/api/invoices/order/{orderId}`

### GET `/api/invoices/user/{userId}`

### POST `/api/invoices/{id}/issue`

**Status:** `200 OK` — transitions invoice to issued state

### POST `/api/invoices/{id}/pay`

**Status:** `200 OK` — mark as paid

---

## Delivery Service

**Base path:** `/api/delivery` (singular, not `/api/deliveries`)  
**Direct port:** 8087

### POST `/api/delivery` — Create delivery

**Status:** `201 Created`

```json
{
  "orderId": 1,
  "userId": 1,
  "deliveryAddress": "101 MG Road",
  "deliveryCity": "Bangalore",
  "deliveryState": "Karnataka",
  "deliveryPostalCode": "560001",
  "deliveryCountry": "India",
  "carrier": "BlueDart"
}
```

Optional: `estimatedDeliveryDate` (ISO datetime).

**Response:** includes `id`, `trackingNumber` (for GET by tracking).

### GET `/api/delivery/{id}`

### GET `/api/delivery/tracking/{trackingNumber}`

### GET `/api/delivery/order/{orderId}`

### GET `/api/delivery/user/{userId}`

### PUT `/api/delivery/{id}/status?status=IN_TRANSIT`

**Query:** `status` — enum: `PENDING`, `SHIPPED`, `IN_TRANSIT`, `DELIVERED`, `CANCELLED`  
**Status:** `200 OK`

---

## Health & actuator

### Gateway (port 8080)

```bash
curl http://localhost:8080/actuator/health
curl http://localhost:8080/actuator/health/liveness
curl http://localhost:8080/actuator/health/readiness
curl http://localhost:8080/actuator/info
```

### Microservices (direct ports 8081–8087)

```bash
curl http://localhost:8086/actuator/health
curl http://localhost:8086/actuator/health/liveness
curl http://localhost:8086/actuator/health/readiness
```

Typical UP response:

```json
{
  "status": "UP",
  "components": {
    "db": { "status": "UP" },
    "redis": { "status": "UP" },
    "ping": { "status": "UP" }
  }
}
```

---

## Gateway resilience (for testers)

| Feature | Status in code |
|---------|----------------|
| Circuit breaker per route | Enabled → fallback `/fallback/*` |
| Retry | 3x on `502`, `503` (methods vary per route) |
| Gateway `RequestRateLimiter` | **Enabled** on all routes in `application.yml` (Redis token bucket per IP) |
| Service `@RateLimiter` | Enabled on controllers (returns `429`) |

If a downstream service is down, you may see **503** from fallback (not 405). If inventory POST returns 405, see [KUBERNETES_FIXES_APPLIED.md](KUBERNETES_FIXES_APPLIED.md) Fix #15.

---

## Common responses & errors

| Code | When |
|------|------|
| `200` | Successful GET/PUT/POST (non-create) |
| `201` | Resource created |
| `204` | Delete user (no body) |
| `400` | Validation failed — check field messages |
| `404` | Resource not found |
| `429` | Resilience4j rate limit on service controller |
| `503` | Gateway circuit breaker fallback |
| `500` | Unhandled server error |

**Validation error shape** (example):

```json
{
  "timestamp": "2026-05-21T08:00:00",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "errors": {
    "username": "Username is required"
  }
}
```

**Duplicate SKU / username:** often `400` with business message, not `404`.

---

## Direct port map

| Service | Port | Gateway path prefix |
|---------|------|---------------------|
| api-gateway | 8080 | `/api/*`, `/actuator/*`, `/fallback/*` |
| user-service | 8081 | `/api/users` |
| cart-service | 8082 | `/api/carts` |
| order-service | 8083 | `/api/orders` |
| payment-service | 8084 | `/api/payments` |
| invoice-service | 8085 | `/api/invoices` |
| inventory-service | 8086 | `/api/inventory` |
| delivery-service | 8087 | `/api/delivery` |

---

## Related files

| File | Purpose |
|------|---------|
| `api-collection.json` | Import into Postman (folders 00–09) |
| [MICROSERVICES_PATTERNS.md](MICROSERVICES_PATTERNS.md) | Pattern verification |
| [Debug_patterns.md](Debug_patterns.md) | Hands-on pattern debugging |
| [KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md) | Deploy & port-forward |

---

## cURL examples

**Create product (gateway):**
```bash
curl -X POST http://localhost:8080/api/inventory/products \
  -H "Content-Type: application/json" \
  -d '{"sku":"CURL-001","name":"Test","price":99.99,"quantity":10,"reorderThreshold":2}'
```

**Create user:**
```bash
curl -X POST http://localhost:8080/api/users \
  -H "Content-Type: application/json" \
  -d '{"username":"curluser","email":"curl@test.com","password":"password123","firstName":"C","lastName":"U"}'
```

**Health:**
```bash
curl http://localhost:8080/actuator/health
```

---

*Last verified against controllers in `user-service`, `cart-service`, `order-service`, `payment-service`, `invoice-service`, `inventory-service`, `delivery-service`, and `api-gateway`.*
