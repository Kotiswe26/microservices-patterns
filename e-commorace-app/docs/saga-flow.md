# Saga Flow — Hybrid Saga (Orchestrator + Choreography)

> Distributed checkout orchestration for the e-commerce platform.  
> **Related:** end-user journey in [`docs/ORDER_FLOW.md`](ORDER_FLOW.md).

---

## Pattern

**Strict hybrid saga:**

| Layer | Style | Where |
|-------|--------|--------|
| **Saga steps** (payment → invoice → delivery) | **Orchestrator** | `order-service` — commands on `saga-commands`, replies on domain event topics |
| **Side effects** (email, alerts) | **Choreography** | `notification-service` listens to domain events independently |
| **Stock release on cancel** | **Choreography** | `inventory-service` on `ORDER_CANCELLED` |

| Concept | Implementation |
|---------|----------------|
| **Orchestrator** | `SagaOrchestratorService`, `SagaCommandPublisher`, `OrderCreatedOrchestratorConsumer`, reply consumers in order-service |
| **Saga commands** | `PROCESS_PAYMENT`, `CREATE_INVOICE`, `CREATE_DELIVERY` → topic **`saga-commands`** |
| **Saga replies** | Domain events: `payment-events`, `invoice-events`, `delivery-events` |
| **Progress tracking** | `saga_instances` table |
| **Failure handling** | `SagaCompensationService` — refund (if needed), cancel order, release stock |
| **Reliable publish** | Transactional **outbox** for domain events; commands via `SagaCommandPublisher` |
| **Duplicate safety** | `processed_events` on every consumer |
| **Dead letters** | Failed messages → `<topic>.DLT` after **3 retries** (1s backoff) |

### Orchestrator flow (saga steps)

```
ORDER_CREATED (order-events)
  → OrderCreatedOrchestratorConsumer
  → saga-commands: PROCESS_PAYMENT
  → payment-service: PaymentSagaCommandConsumer
  → payment-events: PAYMENT_COMPLETED
  → order-service PaymentEventConsumer (orchestrator)
  → saga-commands: CREATE_INVOICE + CREATE_DELIVERY (parallel)
  → invoice/delivery saga command consumers
  → invoice-events / delivery-events (replies)
  → order-service Invoice/DeliveryEventConsumer → saga COMPLETED
```

### Choreography flow (side effects — unchanged)

```
order-events, payment-events, invoice-events, delivery-events, user-events, inventory-events
  → notification-service (emails)

ORDER_CANCELLED (order-events)
  → inventory-service (release stock)
  → order-service OrderSagaEventConsumer (saga COMPENSATED)
```

Participants **do not** chain saga steps themselves:
- payment-service **does not** listen to `ORDER_CREATED` for saga
- invoice/delivery **do not** listen to `PAYMENT_COMPLETED` for saga

---

## Two status models (do not confuse)

### Order status (`orders.status`) — customer-visible

| Status | Set by |
|--------|--------|
| `PENDING` | `POST /api/orders` (default) |
| `CONFIRMED` | `PaymentEventConsumer` on `PAYMENT_COMPLETED` |
| `SHIPPED` | `DeliveryEventConsumer` on `DELIVERY_SHIPPED` |
| `DELIVERED` | `DeliveryEventConsumer` on `DELIVERY_DELIVERED` |
| `CANCELLED` | Compensation, user cancel, or admin |
| `PROCESSING` | Admin manual update only (not set by saga) |

### Saga status (`saga_instances.status`) — internal orchestration

| Status | Meaning |
|--------|---------|
| `IN_PROGRESS` | Happy path in flight |
| `COMPLETED` | Payment + invoice + delivery steps all recorded |
| `COMPENSATING` | Failure detected, rollback started |
| `COMPENSATED` | Cancel processed; stock release flow acknowledged |

> Saga **`COMPLETED`** means payment, invoice, and delivery **records/events** succeeded.  
> Order **`DELIVERED`** is a separate step via delivery status update (`DELIVERY_SHIPPED` / `DELIVERY_DELIVERED`).

---

## Kafka topics

| Topic | Published by | Consumed by |
|-------|--------------|-------------|
| **`saga-commands`** | order-service (orchestrator) | payment, invoice, delivery (saga command consumers) |
| `order-events` | order-service (outbox) | orchestrator (`ORDER_CREATED`), notification, inventory (`ORDER_CANCELLED`) |
| `payment-events` | payment-service (outbox) | order-service (orchestrator replies), notification-service |
| `invoice-events` | invoice-service (outbox) | order-service (orchestrator replies), notification-service |
| `delivery-events` | delivery-service (outbox) | order-service (orchestrator replies + ship/deliver), notification-service |

Outbox publishers run on a scheduler (`saga.outbox.poll-interval-ms`, default **3000 ms**).

---

## Happy path

### 1. Synchronous order creation (before saga)

```
UI  →  POST /api/orders  →  order-service
```

| Step | Action |
|------|--------|
| 1 | Feign → **user-service**: user exists and is active |
| 2 | Feign → **inventory-service**: stock available per line |
| 3 | Feign → **inventory-service**: **reserve stock** (`availableQty--`, `reservedQty++`) |
| 4 | Save order (`PENDING`) + order items in MySQL |
| 5 | Enqueue `ORDER_CREATED` in **outbox** (same transaction) |
| 6 | `SagaOrchestratorService.onOrderCreated` → saga `IN_PROGRESS` |
| 7 | Return `201` to UI immediately |

> Stock is reserved **before** Kafka — not after payment.

### 2. Async saga (after `ORDER_CREATED` is published)

```mermaid
sequenceDiagram
    participant UI as Angular UI
    participant OS as order-service
    participant OB as outbox
    participant K as Kafka
    participant PS as payment-service
    participant IS as invoice-service
    participant DS as delivery-service
    participant NS as notification-service

    UI->>OS: POST /api/orders
    OS->>OS: validate user, reserve stock, save PENDING
    OS->>OB: ORDER_CREATED
    OS->>OS: saga IN_PROGRESS
    OB->>K: publish ORDER_CREATED

    K->>PS: ORDER_CREATED
    PS->>PS: simulate payment gateway
    PS->>OB: PAYMENT_COMPLETED
    OB->>K: publish PAYMENT_COMPLETED

    par After payment
        K->>OS: order → CONFIRMED, saga paymentCompleted
        K->>IS: create invoice
        IS->>OB: INVOICE_CREATED
        OB->>K: publish INVOICE_CREATED
        K->>OS: saga invoiceCompleted
    and
        K->>DS: create delivery
        DS->>OB: DELIVERY_CREATED
        OB->>K: publish DELIVERY_CREATED
        K->>OS: saga deliveryCompleted
    end

    OS->>OS: saga COMPLETED (all three flags true)
    K->>NS: emails on each event
```

| Event | Handler | Result |
|-------|---------|--------|
| `ORDER_CREATED` | payment-service | Auto `createPayment` (always `CREDIT_CARD` from Kafka path) |
| `PAYMENT_COMPLETED` | order-service | Order → **`CONFIRMED`**, saga `paymentCompleted` |
| `PAYMENT_COMPLETED` | invoice-service | `createInvoice` → `INVOICE_CREATED` |
| `PAYMENT_COMPLETED` | delivery-service | `createDelivery` → `DELIVERY_CREATED` |
| `INVOICE_CREATED` | order-service | saga `invoiceCompleted` |
| `DELIVERY_CREATED` | order-service | saga `deliveryCompleted` |
| All three flags | order-service | saga → **`COMPLETED`** |

Invoice and delivery run **in parallel** after payment — not sequentially.

### 3. Post-saga fulfillment (optional)

When delivery status is updated via API (e.g. admin / `PUT /api/delivery/{id}/status`):

| Delivery event | Order status |
|----------------|--------------|
| `DELIVERY_SHIPPED` | `SHIPPED` |
| `DELIVERY_DELIVERED` | `DELIVERED` |

These are handled by `DeliveryEventConsumer` in order-service and are **outside** saga `COMPLETED`.

---

## Frontend checkout

The UI submits **only** `POST /api/orders`. Payment, invoice, and delivery are **not** separate REST calls from checkout.

```typescript
// checkout.service.ts — simplified
const order = await createOrder(cart + shipping);
await waitForOrderStatus(order.id, ['CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED']);
await clearCart();
```

| Behavior | Detail |
|----------|--------|
| Poll interval | Every **2 seconds**, up to **15 attempts** (~30s) |
| Success | Order reaches `CONFIRMED` (or later status) |
| Failure | Order `CANCELLED` → error shown, cart not cleared on error path |
| Payment UI | Card form is **mock**; Kafka payment-service processes the charge |

---

## Compensation paths

| Failure event | Refund payment? | Cancel order | Release stock |
|---------------|-----------------|--------------|---------------|
| `PAYMENT_FAILED` | No (never charged) | Yes → `ORDER_CANCELLED` | Yes (on `ORDER_CANCELLED`) |
| `INVOICE_FAILED` | Yes (`POST /internal/payments/order/{id}/refund`) | Yes | Yes |
| `DELIVERY_FAILED` | Yes | Yes | Yes |

### Compensation sequence

```mermaid
flowchart TD
    F[Failure event] --> SC[SagaCompensationService.compensate]
    SC --> R{refundPayment?}
    R -->|Yes| RF[PaymentClient.refundByOrderId]
    R -->|No| C[cancelOrderForCompensation]
    RF --> C
    C --> OB[Outbox: ORDER_CANCELLED]
    OB --> K[Kafka order-events]
    K --> INV[inventory-service: releaseStock per line]
    K --> OSG[order-service OrderSagaEventConsumer]
    OSG --> S[saga COMPENSATED]
```

1. `PaymentEventConsumer` / `InvoiceEventConsumer` / `DeliveryEventConsumer` detects failure
2. `SagaOrchestratorService` sets saga → `COMPENSATING`
3. `SagaCompensationService.compensate(orderId, reason, refundPayment)`
   - Optional refund via **`POST /internal/payments/order/{orderId}/refund`** (idempotent, `INTERNAL_API_KEY`)
   - `cancelOrderForCompensation` → order **`CANCELLED`** (skips if already terminal)
4. `ORDER_CANCELLED` enqueued in outbox → published to `order-events`
5. **inventory-service** consumes `ORDER_CANCELLED` → `releaseStock` for each order line (Feign loads order items)
6. **order-service** `OrderSagaEventConsumer` consumes `ORDER_CANCELLED` → `onCompensationCompleted` → saga **`COMPENSATED`**

> Stock is **not** released on `PAYMENT_FAILED` directly — only on **`ORDER_CANCELLED`** to avoid double release.

---

## Saga instance fields

Table: `saga_instances` (order-service)

| Column | Purpose |
|--------|---------|
| `orderId` | Unique link to order |
| `currentStep` | Last step (`ORDER_CREATED`, `PAYMENT_COMPLETED`, `SAGA_COMPLETED`, …) |
| `status` | `IN_PROGRESS` \| `COMPLETED` \| `COMPENSATING` \| `COMPENSATED` |
| `paymentCompleted` | Flag — set on `PAYMENT_COMPLETED` handling |
| `invoiceCompleted` | Flag — set on `INVOICE_CREATED` |
| `deliveryCompleted` | Flag — set on `DELIVERY_CREATED` |

`tryMarkCompleted()` sets saga `COMPLETED` only when **all three flags** are `true`.

---

## Key consumers (order-service)

| Class | Topic | Group | Handles |
|-------|-------|-------|---------|
| `PaymentEventConsumer` | `payment-events` | `order-service-group` | `PAYMENT_COMPLETED` → CONFIRMED; `PAYMENT_FAILED` → compensate |
| `InvoiceEventConsumer` | `invoice-events` | `order-service-saga-group` | `INVOICE_CREATED` / `INVOICE_FAILED` |
| `DeliveryEventConsumer` | `delivery-events` | `order-service-group` | `DELIVERY_CREATED` / `DELIVERY_FAILED` / `DELIVERY_SHIPPED` / `DELIVERY_DELIVERED` |
| `OrderSagaEventConsumer` | `order-events` | `order-service-saga-order-group` | `ORDER_CANCELLED` → `COMPENSATED` |

---

## Reliability

| Mechanism | Where |
|-----------|--------|
| Transactional outbox | order, payment, invoice, delivery services |
| Outbox publisher | `@Scheduled` — `OutboxPublisher` per service |
| Idempotency (`processed_events`) | All saga-related Kafka consumers |
| Dead letter topics | `<topic>.DLT` after 3 retries (`FixedBackOff` 1s) |
| Internal API key | `/internal/**` (payment refund, order lookup for inventory) |
| Idempotent cancel | `cancelOrderForCompensation` skips if already `CANCELLED` or `DELIVERED` |
| Duplicate payment guard | payment-service skips if payment already exists for order |

---

## Notifications (side effect)

**notification-service** listens to order, payment, invoice, and delivery events and sends email via Mailpit (dev).

Not part of saga completion logic — failures here do **not** trigger compensation.

---

## Demo: simulate failures

Set environment variables (Docker Compose or `application.yml`):

```yaml
# payment-service — application.yml: saga.simulate-payment-failure
SAGA_SIMULATE_PAYMENT_FAILURE: true

# invoice-service — saga.simulate-invoice-failure
SAGA_SIMULATE_INVOICE_FAILURE: true

# delivery-service — saga.simulate-delivery-failure
SAGA_SIMULATE_DELIVERY_FAILURE: true
```

| Flag | Effect |
|------|--------|
| `SAGA_SIMULATE_PAYMENT_FAILURE` | `PaymentService.processPayment` returns false → `PAYMENT_FAILED` |
| `SAGA_SIMULATE_INVOICE_FAILURE` | invoice consumer publishes `INVOICE_FAILED` without creating invoice |
| `SAGA_SIMULATE_DELIVERY_FAILURE` | delivery consumer publishes `DELIVERY_FAILED` without creating delivery |

---

## Admin / manual flows (outside saga)

| Action | Path | Notes |
|--------|------|-------|
| Change order status | `/admin/orders` → status dropdown | Direct `PUT /api/orders/{id}/status` — does not drive saga |
| Cancel order | Admin or customer order detail | Publishes `ORDER_CANCELLED` → releases stock |
| Update delivery status | `PUT /api/delivery/{id}/status` | Publishes `DELIVERY_SHIPPED` / `DELIVERY_DELIVERED` |

---

## Source files

| Path | Purpose |
|------|---------|
| `order-service/.../saga/SagaOrchestratorService.java` | Saga state transitions |
| `order-service/.../saga/SagaCompensationService.java` | Refund + cancel |
| `order-service/.../consumer/PaymentEventConsumer.java` | Payment → order CONFIRMED |
| `order-service/.../consumer/InvoiceEventConsumer.java` | Invoice saga steps |
| `order-service/.../consumer/DeliveryEventConsumer.java` | Delivery saga + SHIPPED/DELIVERED |
| `order-service/.../consumer/OrderSagaEventConsumer.java` | `ORDER_CANCELLED` → COMPENSATED |
| `order-service/.../outbox/` | Order event outbox + publisher |
| `payment-service/.../consumer/OrderEventConsumer.java` | `ORDER_CREATED` → payment |
| `invoice-service/.../consumer/PaymentEventConsumer.java` | `PAYMENT_COMPLETED` → invoice |
| `delivery-service/.../consumer/PaymentEventConsumer.java` | `PAYMENT_COMPLETED` → delivery |
| `inventory-service/.../consumer/OrderEventConsumer.java` | `ORDER_CANCELLED` → release stock |
| `frontend/.../checkout.service.ts` | UI poll + cart clear |

---

## Splunk — trace the saga

```spl
index=ecommerce container_name="order-service" ("Creating new order" OR "Payment event received" OR "Invoice event received" OR "Delivery event received" OR "Saga orderId")
index=ecommerce container_name="payment-service" "Order event received"
index=ecommerce container_name="invoice-service" "Payment event received"
index=ecommerce container_name="delivery-service" "Payment event received"
index=ecommerce level=ERROR container_name="order-service" compensate
```
