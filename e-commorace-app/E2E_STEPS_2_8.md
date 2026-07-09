# E2E Flow — Steps 2 to 8 (Reference)

Reference for the business checkout flow after gateway health (step 1). Matches Postman folder **09 - E2E Flow** in `api-collection.json` and `API_COLLECTION.md`.

---

## Prerequisites

| Item | Value |
|------|--------|
| Cluster namespace | `e-commerce` |
| API base URL | `http://localhost:8080` (gateway) |
| Port-forward | `kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce` |
| Header | `Content-Type: application/json` |
| Postman collection | `api-collection.json` — set variables after each create |

### Collection variables (set from responses)

| Variable | Step | Source field |
|----------|------|----------------|
| `productId` | 2 | Response `id` |
| `userId` | 3 | Response `id` |
| `orderId` | 5 | Response `id` |
| `paymentId` | 6 | Response `id` |
| `invoiceId` | 7 | Response `id` |
| `deliveryId` | 8 | Response `id` |

**Tip:** Use a **unique SKU** and **username** on each full run (e.g. `LAPTOP-E2E-002`, `e2euser2`) to avoid duplicate-key errors.

---

## Flow overview

```mermaid
sequenceDiagram
  participant Client as Postman
  participant GW as API Gateway :8080
  participant Inv as inventory-service
  participant U as user-service
  participant C as cart-service
  participant O as order-service
  participant Pay as payment-service
  participant Inv2 as invoice-service
  participant Del as delivery-service

  Client->>GW: 2 Create product
  GW->>Inv: POST /api/inventory/products
  Client->>GW: 3 Create user
  GW->>U: POST /api/users
  Client->>GW: 4 Add to cart
  GW->>C: POST /api/carts/user/{userId}/items
  Client->>GW: 5 Create order
  GW->>O: POST /api/orders
  Client->>GW: 6 Create payment
  GW->>Pay: POST /api/payments
  Client->>GW: 7 Create invoice
  GW->>Inv2: POST /api/invoices
  Client->>GW: 8 Create delivery
  GW->>Del: POST /api/delivery
```

**Architecture note:** Each Postman step is a **separate HTTP call** with a **local database transaction** in one service. There is **no single distributed transaction** across all databases. In **production checkout**, only `POST /api/orders` is required — Kafka saga consumers drive payment → invoice → delivery (see [`docs/saga-flow.md`](docs/saga-flow.md)). Steps 6–8 remain in this collection for **manual REST testing** and legacy E2E parity.

---

## Step 2 — Create product

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/inventory/products` |
| **Service** | inventory-service (port 8086) |
| **Database** | `inventory_service` → table `products` |
| **Expected status** | `201 Created` |
| **Save variable** | `productId` ← response `id` |

### Request body

```json
{
  "sku": "LAPTOP-E2E-001",
  "name": "Gaming Laptop",
  "description": "E2E test product",
  "category": "Electronics",
  "price": 999.99,
  "quantity": 50,
  "reorderThreshold": 5
}
```

### What happens internally

1. Gateway forwards to inventory-service.
2. Validates SKU is unique.
3. Inserts row into `products` (`@Transactional` in inventory DB only).
4. Publishes Kafka event to topic `inventory-events` (type `STOCK_UPDATED`).
5. Returns `ProductDto` with `id`, `sku`, quantities, `status`.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/inventory/products/{{productId}}` |
| **DB** | `SELECT id, sku, name, available_quantity, total_quantity FROM inventory_service.products WHERE id = <productId>;` |
| **Logs** | `kubectl logs deployment/inventory-service -n e-commerce --tail=30` — "Product created" |

---

## Step 3 — Create user

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/users` |
| **Service** | user-service (port 8081) |
| **Database** | `user_service` → table `users` |
| **Expected status** | `201 Created` |
| **Save variable** | `userId` ← response `id` |

### Request body

```json
{
  "username": "e2euser",
  "email": "e2e@example.com",
  "password": "password123",
  "firstName": "E2E",
  "lastName": "User",
  "phoneNumber": "+91-9000000001",
  "address": "101 MG Road",
  "city": "Bangalore",
  "state": "Karnataka",
  "postalCode": "560001",
  "country": "India"
}
```

**Required:** `username`, `email`, `password` (min 8 chars), `firstName`, `lastName`.

### What happens internally

1. Validates username/email not already registered.
2. Inserts into `users`.
3. Publishes `user-events` (type `CREATED`).
4. Returns user DTO with `id`.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/users/{{userId}}` |
| **DB** | `SELECT id, username, email FROM user_service.users WHERE id = <userId>;` |
| **Logs** | `kubectl logs deployment/user-service -n e-commerce --tail=30` |

---

## Step 4 — Add item to cart

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/carts/user/{{userId}}/items` |
| **Service** | cart-service (port 8082) |
| **Database** | `cart_service` → `carts`, `cart_items` |
| **Expected status** | `200 OK` |
| **Uses** | `userId`, `productId` from steps 3 and 2 |

### Request body

```json
{
  "productId": 1,
  "productName": "Gaming Laptop",
  "price": 999.99,
  "quantity": 1
}
```

Replace `productId` with `{{productId}}` in Postman.

### What happens internally

1. Finds or creates `carts` row for `userId`.
2. Adds/updates `cart_items` (does not call inventory to validate product exists).
3. Recalculates cart totals.
4. Evicts Redis cart cache for that user (if cached).
5. Publishes `cart-events` (type `ITEM_ADDED`).

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/carts/user/{{userId}}` — items contain `productId` |
| **DB** | `SELECT c.id, c.user_id, ci.product_id, ci.quantity FROM cart_service.carts c JOIN cart_service.cart_items ci ON ci.cart_id = c.id WHERE c.user_id = <userId>;` |
| **Logs** | `kubectl logs deployment/cart-service -n e-commerce --tail=30` |

**Note:** Cart is **not** cleared automatically when you create an order in step 5.

---

## Step 5 — Create order

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/orders` |
| **Service** | order-service (port 8083) |
| **Database** | `order_service` → `orders`, `order_items` |
| **Expected status** | `201 Created` |
| **Save variable** | `orderId` ← response `id` |

### Request body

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

Use `{{userId}}` and `{{productId}}` in Postman.

### What happens internally

1. Inserts `orders` (generated `orderNumber`, status typically `PENDING`).
2. Inserts `order_items` from request body (snapshot of line items).
3. Updates order `total_amount`.
4. Publishes `order-events` (type `ORDER_CREATED`).

**Does not:** read cart DB, clear cart, reserve inventory stock, or call payment/invoice.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/orders/{{orderId}}` |
| **DB** | `SELECT id, order_number, user_id, status, total_amount FROM order_service.orders WHERE id = <orderId>;` |
| **DB** | `SELECT product_id, quantity, price FROM order_service.order_items WHERE order_id = <orderId>;` |
| **Logs** | `kubectl logs deployment/order-service -n e-commerce --tail=30` |

**Inventory:** Stock in `products` stays unchanged unless you separately call `POST /api/inventory/stock/{productId}/reserve?quantity=1`.

---

## Step 6 — Create payment

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/payments` |
| **Service** | payment-service (port 8084) |
| **Database** | `payment_service` → table `payments` |
| **Expected status** | `201 Created` |
| **Save variable** | `paymentId` ← response `id` |

### Request body

```json
{
  "orderId": 1,
  "userId": 1,
  "amount": 999.99,
  "paymentMethod": "CREDIT_CARD",
  "currency": "INR"
}
```

Use `{{orderId}}` and `{{userId}}`. **paymentMethod:** `CREDIT_CARD`, `DEBIT_CARD`, `PAYPAL`, `BANK_TRANSFER`.

### What happens internally

1. Inserts `payments` row.
2. Runs simulated payment processing → status `COMPLETED` or `FAILED`.
3. Updates payment status in DB.
4. Publishes `payment-events` (`PAYMENT_COMPLETED` or `PAYMENT_FAILED`).

**Does not:** update order status in order-service or verify order exists via HTTP.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/payments/{{paymentId}}` or `GET /api/payments/order/{{orderId}}` |
| **DB** | `SELECT id, order_id, user_id, amount, status, transaction_id FROM payment_service.payments WHERE order_id = <orderId>;` |
| **Logs** | `kubectl logs deployment/payment-service -n e-commerce --tail=30` |

Expect `status = COMPLETED` on successful simulation.

---

## Step 7 — Create invoice

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/invoices` |
| **Service** | invoice-service (port 8085) |
| **Database** | `invoice_service` → table `invoices` |
| **Expected status** | `201 Created` |
| **Save variable** | `invoiceId` ← response `id` |

### Request body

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

### What happens internally

1. Inserts `invoices` (generated `invoiceNumber`).
2. Publishes `invoice-events` (type `INVOICE_CREATED`).

**Does not:** verify payment completed in payment DB.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/invoices/{{invoiceId}}` or `GET /api/invoices/order/{{orderId}}` |
| **DB** | `SELECT id, invoice_number, order_id, user_id, amount, status FROM invoice_service.invoices WHERE order_id = <orderId>;` |
| **Logs** | `kubectl logs deployment/invoice-service -n e-commerce --tail=30` |

---

## Step 8 — Create delivery

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/api/delivery` |
| **Service** | delivery-service (port 8087) |
| **Database** | `delivery_service` → table `deliveries` |
| **Expected status** | `201 Created` |
| **Save variable** | `deliveryId` ← response `id` |

### Request body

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

### What happens internally

1. Inserts `deliveries` (generated `trackingNumber`).
2. Publishes `delivery-events` (type `DELIVERY_CREATED`).

**Does not:** verify invoice paid or order shipped.

### Verify

| Where | Check |
|-------|--------|
| **API** | `GET /api/delivery/{{deliveryId}}` or `GET /api/delivery/order/{{orderId}}` |
| **DB** | `SELECT id, tracking_number, order_id, user_id, status, carrier FROM delivery_service.deliveries WHERE order_id = <orderId>;` |
| **Logs** | `kubectl logs deployment/delivery-service -n e-commerce --tail=30` |

---

## Database verification (all steps)

### Connect to MySQL

```powershell
kubectl port-forward svc/mysql 3306:3306 -n e-commerce
mysql -h 127.0.0.1 -u root -p
```

Use credentials from `k8s/secret.yaml` (often `root` / `root`).

### Cross-service consistency checklist

After a successful E2E run, confirm manually (no cross-DB foreign keys):

| Check | Expected |
|-------|----------|
| Same `userId` | `users`, `carts`, `orders`, `payments`, `invoices`, `deliveries` |
| Same `orderId` | `orders`, `payments`, `invoices`, `deliveries` |
| Same `productId` | `products`, `cart_items`, `order_items` |
| Amounts | Order total ≈ payment `amount` ≈ invoice `amount` (tax extra on invoice) |
| Payment | `payments.status` = `COMPLETED` (if simulation succeeded) |
| Inventory | Product quantity **unchanged** unless you ran reserve API separately |
| Cart | Items **still present** (not auto-cleared on order) |

### One-shot SQL template

Replace `<productId>`, `<userId>`, `<orderId>` with your run’s IDs.

```sql
USE inventory_service;
SELECT id, sku, available_quantity FROM products WHERE id = <productId>;

USE user_service;
SELECT id, username, email FROM users WHERE id = <userId>;

USE cart_service;
SELECT c.user_id, ci.product_id, ci.quantity
FROM carts c JOIN cart_items ci ON ci.cart_id = c.id WHERE c.user_id = <userId>;

USE order_service;
SELECT id, order_number, user_id, status, total_amount FROM orders WHERE id = <orderId>;
SELECT product_id, quantity FROM order_items WHERE order_id = <orderId>;

USE payment_service;
SELECT id, order_id, status, amount FROM payments WHERE order_id = <orderId>;

USE invoice_service;
SELECT id, order_id, invoice_number, amount FROM invoices WHERE order_id = <orderId>;

USE delivery_service;
SELECT id, order_id, tracking_number, status FROM deliveries WHERE order_id = <orderId>;
```

---

## Kafka topics (optional)

Events are produced per step; **Kafka consumers are implemented** for the order saga (see [`KAFKA_IMPLEMENTATION.md`](KAFKA_IMPLEMENTATION.md)). Steps 6–8 can still be triggered manually via REST for Postman testing, but checkout uses saga-only flow.

| Step | Topic (default) | Event type (typical) |
|------|-----------------|----------------------|
| 2 | `inventory-events` | `STOCK_UPDATED` |
| 3 | `user-events` | `CREATED` |
| 4 | `cart-events` | `ITEM_ADDED` |
| 5 | `order-events` | `ORDER_CREATED` |
| 6 | `payment-events` | `PAYMENT_COMPLETED` / `PAYMENT_FAILED` |
| 7 | `invoice-events` | `INVOICE_CREATED` |
| 8 | `delivery-events` | `DELIVERY_CREATED` |

---

## Quick reference table

| Step | API | Service | DB | Variable |
|------|-----|---------|-----|----------|
| 2 | `POST /api/inventory/products` | inventory | `inventory_service.products` | `productId` |
| 3 | `POST /api/users` | user | `user_service.users` | `userId` |
| 4 | `POST /api/carts/user/{userId}/items` | cart | `cart_service.carts`, `cart_items` | — |
| 5 | `POST /api/orders` | order | `order_service.orders`, `order_items` | `orderId` |
| 6 | `POST /api/payments` | payment | `payment_service.payments` | `paymentId` |
| 7 | `POST /api/invoices` | invoice | `invoice_service.invoices` | `invoiceId` |
| 8 | `POST /api/delivery` | delivery | `delivery_service.deliveries` | `deliveryId` |

---

## Related docs

| File | Purpose |
|------|---------|
| `api-collection.json` | Postman requests (folder 09) |
| `API_COLLECTION.md` | Full API reference |
| `KUBERNETES_DEPLOYMENT_STEPS.md` | Deploy + port-forward + E2E checklist |
| `Debug_patterns.md` | Extended demo and patterns |

**Step 1 (gateway health):** `GET {{baseUrl}}/actuator/health` — not covered in this file; run before step 2.
