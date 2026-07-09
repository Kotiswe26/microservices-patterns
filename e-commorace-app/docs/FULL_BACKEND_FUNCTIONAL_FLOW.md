# Full Backend Functional Flow

Every backend step from finding an item through dispatch and beyond.

---

## Phase 0 — Infrastructure (every request)

1. **api-gateway** receives HTTP request (JWT validation, rate limit via Redis, route by path)
2. **api-gateway** forwards to the target microservice (circuit breaker + retry on 502/503)

---

## Phase 1 — Browse & find items (no login)

| # | Backend step | Service |
|---|--------------|---------|
| 1 | `GET /api/inventory/products` — list all products from MySQL | **inventory-service** |
| 2 | Optional Redis cache read for product data | **inventory-service** |
| 3 | `GET /api/inventory/products/{id}` — product detail by ID | **inventory-service** |
| 4 | Optional `GET /api/inventory/products/sku/{sku}` — lookup by SKU | **inventory-service** |

---

## Phase 2 — Authentication (required before cart)

| # | Backend step | Service |
|---|--------------|---------|
| 5 | `POST /oauth2/token` — username/password → access token (JWT) | **auth-service** |
| 6 | Validate credentials against auth DB | **auth-service** |
| 7 | Issue OAuth2 access token (+ refresh token if configured) | **auth-service** |
| 8 | *(Optional)* `POST /api/users` — register new customer | **user-service** |
| 9 | Save user to MySQL, publish `user-events` (`CREATED`) | **user-service** |
| 10 | **notification-service** consumes `user-events` → welcome email | **notification-service** |

---

## Phase 3 — Add to cart

| # | Backend step | Service |
|---|--------------|---------|
| 11 | `POST /api/carts/user/{userId}/items` | **cart-service** |
| 12 | Feign → `GET /api/inventory/products/{id}` — product exists? | **cart-service** → **inventory-service** |
| 13 | Check `availableQuantity >= requested quantity` | **cart-service** |
| 14 | Find or create cart row in MySQL | **cart-service** |
| 15 | Add new line OR increase quantity on existing line | **cart-service** |
| 16 | Recalculate cart totals (`totalPrice`, `totalItems`) | **cart-service** |
| 17 | Save to `cart_service` DB | **cart-service** |
| 18 | Evict Redis `cart-cache` for user | **cart-service** |
| 19 | Publish Kafka `cart-events` (`ITEM_ADDED`) | **cart-service** |

---

## Phase 4 — Manage cart (optional)

| # | Backend step | Service |
|---|--------------|---------|
| 20 | `GET /api/carts/user/{userId}` — fetch cart (create empty if none) | **cart-service** |
| 21 | `PUT /api/carts/user/{userId}/items/{productId}?quantity=N` — update qty | **cart-service** |
| 22 | Recalculate totals, save, evict cache, publish cart event | **cart-service** |
| 23 | `DELETE /api/carts/user/{userId}/items/{productId}` — remove line | **cart-service** |
| 24 | `DELETE /api/carts/user/{userId}` — clear entire cart | **cart-service** |

> Cart does **not** reserve stock — only checks availability at add time.

---

## Phase 5 — Place order (synchronous checkout)

| # | Backend step | Service |
|---|--------------|---------|
| 25 | `POST /api/orders` — UI sends cart items + shipping address | **order-service** |
| 26 | Feign → user-service — user exists and `active=true` | **order-service** → **user-service** |
| 27 | Feign → inventory-service — stock available per line item | **order-service** → **inventory-service** |
| 28 | Feign → inventory-service — **reserve stock** (`availableQty--`, `reservedQty++`) per line | **order-service** → **inventory-service** |
| 29 | Save order (`status=PENDING`) + order items to MySQL | **order-service** |
| 30 | Enqueue `ORDER_CREATED` in transactional **outbox** (same DB transaction) | **order-service** |
| 31 | `SagaOrchestratorService.onOrderCreated()` — saga `IN_PROGRESS` | **order-service** |
| 32 | Return **201 Created** to UI immediately | **order-service** |
| 33 | Outbox scheduler publishes `ORDER_CREATED` → Kafka topic `order-events` | **order-service** |

---

## Phase 6 — Saga step 1: Payment (async, Kafka)

| # | Backend step | Service |
|---|--------------|---------|
| 34 | Consume `ORDER_CREATED` from `order-events` | **payment-service** |
| 35 | Idempotency check (`processed_events`) | **payment-service** |
| 36 | Skip if payment already exists for order | **payment-service** |
| 37 | `createPayment()` — save payment record | **payment-service** |
| 38 | `processPayment()` — mock gateway (success/fail) | **payment-service** |
| 39 | Enqueue `PAYMENT_COMPLETED` or `PAYMENT_FAILED` to outbox | **payment-service** |
| 40 | Outbox publishes → Kafka topic `payment-events` | **payment-service** |
| 41 | **notification-service** consumes `ORDER_CREATED` → email customer + admin | **notification-service** |

### If payment succeeds (`PAYMENT_COMPLETED`)

| # | Backend step | Service |
|---|--------------|---------|
| 42 | Consume `PAYMENT_COMPLETED` | **order-service** |
| 43 | `updateOrderStatus(CONFIRMED)` | **order-service** |
| 44 | `SagaOrchestratorService.onPaymentCompleted()` — `paymentCompleted=true` | **order-service** |
| 45 | **notification-service** → payment success email | **notification-service** |

### If payment fails (`PAYMENT_FAILED`)

| # | Backend step | Service |
|---|--------------|---------|
| 46 | Saga → `COMPENSATING` | **order-service** |
| 47 | `SagaCompensationService.compensate(..., refund=false)` | **order-service** |
| 48 | Cancel order → `CANCELLED`, outbox `ORDER_CANCELLED` | **order-service** |
| 49 | inventory consumes `ORDER_CANCELLED` → **release stock** per line | **inventory-service** |
| 50 | `OrderSagaEventConsumer` → saga `COMPENSATED` | **order-service** |

---

## Phase 7 — Saga step 2: Invoice (async, parallel with delivery)

| # | Backend step | Service |
|---|--------------|---------|
| 51 | Consume `PAYMENT_COMPLETED` from `payment-events` | **invoice-service** |
| 52 | Idempotency check | **invoice-service** |
| 53 | `createInvoice()` — save invoice to MySQL | **invoice-service** |
| 54 | Enqueue `INVOICE_CREATED` to outbox → Kafka `invoice-events` | **invoice-service** |
| 55 | order-service consumes `INVOICE_CREATED` → `invoiceCompleted=true` | **order-service** |
| 56 | **notification-service** → invoice email | **notification-service** |

### If invoice fails (`INVOICE_FAILED`)

| # | Backend step | Service |
|---|--------------|---------|
| 57 | Saga → `COMPENSATING` | **order-service** |
| 58 | Refund payment (Feign internal API) | **order-service** → **payment-service** |
| 59 | Cancel order → `ORDER_CANCELLED` | **order-service** |
| 60 | Release stock | **inventory-service** |
| 61 | Saga → `COMPENSATED` | **order-service** |

---

## Phase 8 — Saga step 3: Delivery record (async, parallel with invoice)

| # | Backend step | Service |
|---|--------------|---------|
| 62 | Consume `PAYMENT_COMPLETED` from `payment-events` | **delivery-service** |
| 63 | Idempotency check | **delivery-service** |
| 64 | `createDelivery()` — save delivery (`status=PENDING`) | **delivery-service** |
| 65 | Enqueue `DELIVERY_CREATED` to outbox → Kafka `delivery-events` | **delivery-service** |
| 66 | order-service consumes `DELIVERY_CREATED` → `deliveryCompleted=true` | **order-service** |
| 67 | When all 3 flags true → saga `COMPLETED` | **order-service** |
| 68 | **notification-service** → delivery created email | **notification-service** |

### If delivery creation fails (`DELIVERY_FAILED`)

| # | Backend step | Service |
|---|--------------|---------|
| 69 | Refund + cancel order + release stock (same as invoice fail) | **order-service**, **payment-service**, **inventory-service** |

---

## Phase 9 — UI waits for confirmation (sync polling)

| # | Backend step | Service |
|---|--------------|---------|
| 70 | `GET /api/orders/{id}` every 2s (up to ~30s) | **order-service** |
| 71 | UI succeeds when status = `CONFIRMED` (or later) | — |
| 72 | UI fails if status = `CANCELLED` | — |
| 73 | `DELETE /api/carts/user/{userId}` — clear cart after success | **cart-service** |

---

## Phase 10 — Dispatch / ship / deliver (post-saga, manual or admin)

| # | Backend step | Service |
|---|--------------|---------|
| 74 | `PUT /api/delivery/{id}/status?status=SHIPPED` | **delivery-service** |
| 75 | Update delivery record in MySQL | **delivery-service** |
| 76 | Publish `DELIVERY_SHIPPED` → Kafka `delivery-events` | **delivery-service** |
| 77 | order-service consumes event → order `SHIPPED` | **order-service** |
| 78 | **notification-service** → shipped email | **notification-service** |
| 79 | `PUT /api/delivery/{id}/status?status=DELIVERED` | **delivery-service** |
| 80 | Publish `DELIVERY_DELIVERED` | **delivery-service** |
| 81 | order-service consumes event → order `DELIVERED` | **order-service** |
| 82 | Set `deliveredDate` on delivery record | **delivery-service** |
| 83 | **notification-service** → delivered email | **notification-service** |

---

## Phase 11 — Admin / manual flows (outside saga)

| # | Backend step | Service |
|---|--------------|---------|
| 84 | `PUT /api/orders/{id}/status` — admin sets `PROCESSING`, etc. | **order-service** |
| 85 | Publish `ORDER_*` event to Kafka | **order-service** |
| 86 | Customer/admin `cancelOrder` → `CANCELLED` + `ORDER_CANCELLED` | **order-service** |
| 87 | inventory releases stock on `ORDER_CANCELLED` | **inventory-service** |
| 88 | `GET /api/orders`, `GET /api/orders/user/{userId}` — list orders | **order-service** |
| 89 | `GET /api/payments/order/{orderId}` — view payment | **payment-service** |
| 90 | `GET /api/invoices/order/{orderId}` — view invoice | **invoice-service** |
| 91 | `GET /api/delivery/order/{orderId}` — view delivery/tracking | **delivery-service** |

---

## Phase 12 — Side effects (parallel, not saga-critical)

| # | Backend step | Service |
|---|--------------|---------|
| 92 | Low-stock `inventory-events` → admin alert email | **notification-service** |
| 93 | All services emit traces → Zipkin | all services |
| 94 | Logs → Splunk via Fluent Bit | observability stack |
| 95 | Prometheus scrape `/actuator/prometheus` on each service | all services |

---

## One-line status timeline (order)

```
PENDING → CONFIRMED → SHIPPED → DELIVERED
   ↓
CANCELLED (on payment/invoice/delivery failure or manual cancel)
```

---

## Services touched per phase

| Phase | Services |
|-------|----------|
| Browse | api-gateway, inventory-service |
| Auth | api-gateway, auth-service, user-service |
| Cart | api-gateway, cart-service, inventory-service, Kafka |
| Checkout | api-gateway, order-service, user-service, inventory-service, Kafka |
| Saga | order-service, payment-service, invoice-service, delivery-service, inventory-service, notification-service, Kafka |
| Dispatch | delivery-service, order-service, notification-service, Kafka |
| Admin | order-service, inventory-service |

**Happy path in 10 backend beats:**  
Browse (inventory) → Login (auth) → Add cart (cart + inventory check) → `POST /api/orders` (reserve stock) → Kafka payment → Kafka invoice + delivery in parallel → order `CONFIRMED` → admin ships → `SHIPPED` → `DELIVERED`.
