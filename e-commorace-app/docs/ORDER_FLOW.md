# 🛒 Order Flow — Find Item to Order Complete

> **End-to-end guide** for the e-commerce checkout journey: browse products, add to cart, checkout, and saga-driven order completion.

| | |
|---|---|
| 🌐 **Storefront** | http://localhost:4200 |
| 🔌 **API Gateway** | http://localhost:8080 |
| 📦 **Pattern** | Sync HTTP for cart/checkout · Kafka saga for payment → invoice → delivery |

---

## 🗺️ Flow at a Glance

```mermaid
flowchart TB
    subgraph UI["🖥️ Angular UI"]
        A1["1️⃣ Browse catalog"]
        A2["2️⃣ View product"]
        A3["3️⃣ Add to cart"]
        A4["4️⃣ Checkout wizard"]
        A5["5️⃣ Order confirmation"]
    end

    subgraph Sync["⚡ Synchronous HTTP"]
        B1["inventory-service"]
        B2["cart-service"]
        B3["order-service"]
    end

    subgraph Async["📨 Kafka Saga"]
        K1["payment-service"]
        K2["invoice-service"]
        K3["delivery-service"]
        K4["notification-service"]
    end

    A1 --> B1
    A2 --> B1
    A3 --> B2
    A4 --> B3
    B3 -->|ORDER_CREATED| K1
    K1 -->|PAYMENT_COMPLETED| K2
    K1 -->|PAYMENT_COMPLETED| K3
    K2 --> K4
    K3 --> K4
    A4 --> A5
```

---

## 📊 Order Status Timeline

```mermaid
stateDiagram-v2
    [*] --> PENDING: POST /api/orders
    PENDING --> CONFIRMED: PAYMENT_COMPLETED
    PENDING --> CANCELLED: PAYMENT_FAILED
    CONFIRMED --> SHIPPED: Delivery SHIPPED
    SHIPPED --> DELIVERED: Delivery DELIVERED
    CONFIRMED --> CANCELLED: Saga compensation
    DELIVERED --> [*]
    CANCELLED --> [*]
```

| Status | When it happens |
|--------|-----------------|
| 🟡 **PENDING** | Order created at checkout |
| 🟢 **CONFIRMED** | Payment succeeds (Kafka) |
| 🔵 **PROCESSING** | Optional — admin can set manually |
| 🚚 **SHIPPED** | Delivery status updated to SHIPPED |
| ✅ **DELIVERED** | Delivery status updated to DELIVERED |
| 🔴 **CANCELLED** | Payment/invoice/delivery failure (compensation) |

> 💡 **Customer checkout feels "done"** when the order reaches **CONFIRMED** — the UI polls until then, then clears the cart.

---

# 📖 Phase 1 — Browse & Find Items

> 🔓 **No login required** for catalog browsing.

| Step | User action | Route / API | Service |
|:----:|-------------|-------------|---------|
| **1** | Open product catalog | `/catalog` | — |
| | | `GET /api/inventory/products` | **inventory-service** |
| **2** | Search, filter, sort | Same page (client-side filters) | **inventory-service** |
| **3** | Open product detail | `/catalog/:id` | — |
| | | `GET /api/inventory/products/{id}` | **inventory-service** |

### What happens internally

- Products loaded from **MySQL** (`inventory_service`)
- Individual products cached in **Redis**
- No cart or order changes yet

### Splunk

```spl
index=ecommerce container_name="api-gateway" "/api/inventory/products"
```

---

# 🔐 Phase 2 — Add to Cart

> ⚠️ **Login required** from this step onward.

| Step | User action | Route / API | Service |
|:----:|-------------|-------------|---------|
| **4** | Sign in | `/auth/login` | — |
| | | `POST /oauth2/token` | **auth-service** |
| **5** | Click **Add to cart** | Catalog or product page | — |
| | | `POST /api/carts/user/{userId}/items` | **cart-service** |
| **6** | View cart | `/cart` | — |
| | | `GET /api/carts/user/{userId}` | **cart-service** |
| **7** | Update qty / remove (optional) | Cart page | **cart-service** |

### What happens when adding to cart

```mermaid
sequenceDiagram
    participant UI as Angular UI
    participant GW as api-gateway
    participant Cart as cart-service
    participant Inv as inventory-service
    participant DB as MySQL
    participant K as Kafka

    UI->>GW: POST /api/carts/user/{id}/items
    GW->>Cart: forward request
    Cart->>Inv: Feign — product exists? stock OK?
    Inv-->>Cart: product details
    Cart->>DB: save / update cart + items
    Cart->>K: cart-events (ITEM_ADDED)
    Cart-->>UI: updated cart
```

| # | Action |
|---|--------|
| 1 | **Feign** call to inventory — verify product exists and stock is sufficient |
| 2 | Create cart if user has none |
| 3 | Add new line or increase quantity for existing product |
| 4 | Recalculate `totalPrice` and `totalItems` |
| 5 | Save to MySQL (`cart_service`) |
| 6 | Evict Redis `cart-cache` for user |
| 7 | Publish Kafka `cart-events` (`ITEM_ADDED`) |

> 💡 **Why Feign (sync)?** The user is waiting on screen — we must know stock is available **before** saving the cart line.

### Splunk

```spl
index=ecommerce container_name="cart-service" "Adding item to cart"
index=ecommerce container_name="inventory-service"
```

---

# 💳 Phase 3 — Checkout Wizard

**Route:** `/checkout` · **3 steps**

| Step | Tab | What the user does |
|:----:|-----|-------------------|
| **8a** | 📍 **Shipping** | Enter address (or **Prefill from profile**) |
| **8b** | 💳 **Payment** | Select method + enter card details |
| **8c** | 📋 **Review** | Review items and totals → **Place order** |

### Payment methods (UI)

`CREDIT_CARD` · `DEBIT_CARD` · `PAYPAL` · `BANK_TRANSFER`

> ⚠️ **Note:** Card details on the checkout page are **mock UI only**. Real payment processing is triggered automatically by Kafka after the order is created.

---

# 📦 Phase 4 — Place Order

| Step | API | Service |
|:----:|-----|---------|
| **9** | `POST /api/orders` | **order-service** |

The UI builds the request from **cart items** + **shipping address**.

### Request shape (example)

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

### What order-service does

```mermaid
sequenceDiagram
    participant UI as Angular UI
    participant OS as order-service
    participant User as user-service
    participant Inv as inventory-service
    participant DB as MySQL
    participant OB as outbox

    UI->>OS: POST /api/orders
    OS->>User: Feign — user active?
    OS->>Inv: Feign — stock available?
    OS->>Inv: Feign — reserve stock
    OS->>DB: save order (PENDING) + items
    OS->>OB: enqueue ORDER_CREATED
    OS-->>UI: 201 Created
```

| # | Action |
|---|--------|
| 1 | Validate user exists and is **active** (Feign → user-service) |
| 2 | Validate stock for each line item (Feign → inventory-service) |
| 3 | **Reserve stock** for each item (`availableQty--`, `reservedQty++`) |
| 4 | Save order with status **`PENDING`** + order line items |
| 5 | Enqueue **`ORDER_CREATED`** via transactional **outbox** |
| 6 | Start saga → status **`IN_PROGRESS`** |
| 7 | Return `201` to the UI immediately |

**Order status after this step:** 🟡 `PENDING`

### Splunk

```spl
index=ecommerce container_name="order-service" "Creating new order"
index=ecommerce container_name="order-service" "Order created successfully"
```

---

# 📨 Phase 5 — Background Saga (Automatic)

> 🎯 The UI makes **one** HTTP call (`POST /api/orders`). Everything below runs via **Kafka** — no further clicks from the customer.

## Saga overview

```mermaid
sequenceDiagram
    participant OS as order-service
    participant K as Kafka
    participant PS as payment-service
    participant IS as invoice-service
    participant DS as delivery-service
    participant NS as notification-service

    OS->>K: ORDER_CREATED
    K->>PS: consume
    PS->>PS: process payment
    PS->>K: PAYMENT_COMPLETED

    par Payment path
        K->>OS: order → CONFIRMED
    and Invoice path
        K->>IS: create invoice
        IS->>K: INVOICE_CREATED
        K->>OS: saga invoice done
    and Delivery path
        K->>DS: create delivery
        DS->>K: DELIVERY_CREATED
        K->>OS: saga delivery done
    end

    OS->>OS: saga COMPLETED
    K->>NS: emails at each step
```

---

## 5a — 💰 Payment

| Kafka event | Consumer | Result |
|-------------|----------|--------|
| `ORDER_CREATED` | **payment-service** | Auto-creates payment, simulates gateway |
| `PAYMENT_COMPLETED` | **order-service** | Order → 🟢 **`CONFIRMED`** |
| `PAYMENT_FAILED` | **order-service** | Saga compensation → 🔴 **`CANCELLED`**, stock released |

```spl
index=ecommerce container_name="payment-service" "Order event received"
index=ecommerce container_name="order-service" "Payment event received"
```

---

## 5b — 🧾 Invoice

| Kafka event | Consumer | Result |
|-------------|----------|--------|
| `PAYMENT_COMPLETED` | **invoice-service** | Creates invoice |
| `INVOICE_CREATED` | **order-service** | Saga marks invoice complete |

```spl
index=ecommerce container_name="invoice-service" "Payment event received"
```

---

## 5c — 🚚 Delivery

| Kafka event | Consumer | Result |
|-------------|----------|--------|
| `PAYMENT_COMPLETED` | **delivery-service** | Creates delivery (`PENDING`) |
| `DELIVERY_CREATED` | **order-service** | Saga marks delivery complete |

When **payment + invoice + delivery** all succeed → saga **`COMPLETED`**.

```spl
index=ecommerce container_name="delivery-service" "Payment event received"
index=ecommerce container_name="delivery-service" "Delivery created successfully"
```

---

## 5d — 📧 Notifications

| Kafka events | Consumer | Action |
|--------------|----------|--------|
| `ORDER_CREATED`, `PAYMENT_*`, `INVOICE_*`, `DELIVERY_*` | **notification-service** | Email customer + admin |

> 📬 **Dev:** emails appear in **Mailpit** → http://localhost:8025

---

## 5e — 🖥️ UI completion

After `POST /api/orders`, the Angular **CheckoutService**:

| # | Action |
|---|--------|
| 1 | Polls `GET /api/orders/{id}` every **2 seconds** (up to ~30s) |
| 2 | Waits for `CONFIRMED`, `PROCESSING`, `SHIPPED`, or `DELIVERED` |
| 3 | If `CANCELLED` → shows *"Payment failed — order was cancelled"* |
| 4 | Clears cart |
| 5 | Redirects to **`/profile/orders/{id}`** |

---

# 🚛 Phase 6 — Shipped & Delivered (Post-checkout)

> These steps are **not automatic** in the default demo flow. They require a **delivery status update** (admin or API).

| Action | API | Order status |
|--------|-----|--------------|
| Mark delivery **SHIPPED** | `PUT /api/delivery/{id}/status?status=SHIPPED` | 🚚 **SHIPPED** |
| Mark delivery **DELIVERED** | `PUT /api/delivery/{id}/status?status=DELIVERED` | ✅ **DELIVERED** |

Or use **Admin → Orders** to update order status directly.

```spl
index=ecommerce container_name="delivery-service" "Updating delivery status"
index=ecommerce container_name="order-service" "Delivery event received"
```

---

# ❌ Failure & Compensation

If payment, invoice, or delivery fails, the saga runs **compensation**:

```mermaid
flowchart LR
    F[Failure detected] --> R{Payment charged?}
    R -->|Yes| RF[Refund payment]
    R -->|No| C[Cancel order]
    RF --> C
    C --> S[Release stock]
    S --> D[Saga COMPENSATED]
```

| Failure | Refund? | Cancel order | Release stock |
|---------|---------|--------------|---------------|
| `PAYMENT_FAILED` | No | ✅ | ✅ (on `ORDER_CANCELLED`) |
| `INVOICE_FAILED` | ✅ | ✅ | ✅ |
| `DELIVERY_FAILED` | ✅ | ✅ | ✅ |

---

# 🏗️ Services Involved

| Phase | Microservices | Infrastructure |
|-------|---------------|----------------|
| Browse | api-gateway, inventory-service | MySQL, Redis |
| Cart | api-gateway, cart-service, inventory-service | MySQL, Redis, Kafka |
| Checkout | api-gateway, order-service, user-service, inventory-service | MySQL, Kafka (outbox) |
| Saga | order-service, payment-service, invoice-service, delivery-service, notification-service | Kafka, MySQL |
| All | api-gateway | Zipkin (traces), Splunk (logs) |

---

# 🔍 Splunk — Trace the Full Flow

Run these in **Search & Reporting** (time range: **Last 24 hours**):

```spl
index=ecommerce container_name="api-gateway" ("Incoming Request" OR "Outgoing Response")
```

```spl
index=ecommerce (
  container_name="cart-service" OR
  container_name="order-service" OR
  container_name="payment-service" OR
  container_name="invoice-service" OR
  container_name="delivery-service"
)
```

```spl
index=ecommerce container_name="order-service" "Creating new order"
| sort - _time
```

```spl
index=ecommerce level=ERROR (container_name="order-service" OR container_name="payment-service")
```

> 📖 Splunk setup: see [`docs/SPLUNK_SETUP_GUIDE.md`](SPLUNK_SETUP_GUIDE.md)

---

# 🧪 Manual E2E Test Checklist

- [ ] Open http://localhost:4200/catalog
- [ ] Sign in (`admin` / `admin123`)
- [ ] Add a product to cart
- [ ] Open cart — verify items and total
- [ ] Go to checkout — complete shipping + payment steps
- [ ] Click **Place order**
- [ ] Land on order detail page with status **CONFIRMED**
- [ ] Check Mailpit http://localhost:8025 for notification emails
- [ ] Search Splunk: `index=ecommerce container_name="order-service"`

---

# 📁 Related Documentation

| Document | Description |
|----------|-------------|
| [`docs/saga-flow.md`](saga-flow.md) | Saga choreography, compensation, outbox |
| [`docs/ARCHITECTURE_OVERVIEW.md`](ARCHITECTURE_OVERVIEW.md) | Full platform architecture |
| [`E2E_STEPS_2_8.md`](../E2E_STEPS_2_8.md) | Postman / API-level E2E steps |
| [`docs/SPLUNK_SETUP_GUIDE.md`](SPLUNK_SETUP_GUIDE.md) | Centralized logging setup |

---

> ✨ **Happy path in one line:**  
> **Catalog** → **Add to cart** → **Checkout** → `POST /api/orders` → Kafka pays → invoices → delivers → **CONFIRMED** → cart cleared → order detail page
