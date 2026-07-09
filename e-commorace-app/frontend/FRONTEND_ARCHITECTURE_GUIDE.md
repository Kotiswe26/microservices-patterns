# CommerceRace Frontend Architecture Guide

> **Angular 17 · Standalone Components · Signals · Material Design · TailwindCSS**  
> Production-ready UI aligned with the e-commerce microservices platform.

---

## Table of Contents

1. [Overview](#overview)
2. [Directory Structure](#directory-structure)
3. [Architecture Patterns](#architecture-patterns)
4. [Backend Service Mapping](#backend-service-mapping)
5. [Core State Services](#core-state-services)
6. [HTTP Interceptors & Route Guards](#http-interceptors--route-guards)
7. [End-to-End User Journeys](#end-to-end-user-journeys)
8. [Type Definitions & DTOs](#type-definitions--dtos)
9. [Getting Started](#getting-started)
10. [Environment & Proxy Configuration](#environment--proxy-configuration)

---

## Overview

The **CommerceRace** frontend is an enterprise Angular 17 application that consumes all backend APIs through the **API Gateway** at port `8080`. It covers the complete e-commerce lifecycle:

| Phase | Feature |
|-------|---------|
| 🔐 Auth | Register, OAuth2 login, session restore |
| 🛍️ Browse | Product catalog with filters, sort, infinite scroll |
| 🛒 Cart | Signal-based state, optimistic UI updates |
| 💳 Checkout | Multi-step Material Stepper, mock payment gateway |
| 👤 Profile | User profile edit, order history, tracking |

```mermaid
flowchart LR
    subgraph UI["Angular 17 UI :4200"]
        A[Auth] --> B[Catalog]
        B --> C[Cart]
        C --> D[Checkout]
        D --> E[Profile / Orders]
    end

    subgraph GW["API Gateway :8080"]
        G1[/api/users]
        G2[/oauth2/token]
        G3[/api/inventory]
        G4[/api/carts]
        G5[/api/orders]
        G6[/api/payments]
    end

    UI --> GW
    G1 --> US[user-service]
    G2 --> AS[auth-service]
    G3 --> IS[inventory-service]
    G4 --> CS[cart-service]
    G5 --> OS[order-service]
    G6 --> PS[payment-service]
```

---

## Directory Structure

```
frontend/
├── 📄 angular.json
├── 📄 package.json
├── 📄 proxy.conf.json              ← Dev proxy → API Gateway (avoids CORS)
├── 📄 tailwind.config.js
├── 📄 FRONTEND_ARCHITECTURE_GUIDE.md
└── src/
    ├── environments/
    │   ├── environment.ts          ← Dev: relative URLs via proxy
    │   └── environment.prod.ts
    ├── styles.scss                 ← Tailwind + Material theme tokens
    └── app/
        ├── app.config.ts           ← HTTP interceptors, session bootstrap
        ├── app.routes.ts           ← Lazy-loaded routes + guards
        │
        ├── core/                   ← Singleton services, guards, models
        │   ├── models/index.ts
        │   ├── tokens/api.tokens.ts
        │   ├── services/
        │   │   ├── auth.service.ts
        │   │   ├── cart.service.ts
        │   │   ├── catalog.service.ts
        │   │   ├── checkout.service.ts
        │   │   ├── order.service.ts
        │   │   └── notification.service.ts
        │   ├── interceptors/
        │   │   ├── auth.interceptor.ts
        │   │   └── error.interceptor.ts
        │   └── guards/auth.guard.ts
        │
        ├── shared/                 ← Reusable layout & UI
        │   ├── layout/shell/
        │   ├── components/product-card/
        │   └── pipes/
        │
        └── features/               ← Lazy-loaded feature areas
            ├── auth/               login, register
            ├── catalog/            list, filters, product detail
            ├── cart/
            ├── checkout/           Material Stepper (3 steps)
            └── profile/            profile, orders, order tracking
```

### Layer Responsibilities

| Layer | Purpose | Examples |
|-------|---------|----------|
| **Core** | App-wide singletons, no UI | `AuthService`, interceptors, guards, DTO models |
| **Shared** | Reusable presentational pieces | `ShellComponent`, `ProductCardComponent`, pipes |
| **Features** | Business domains, lazy-loaded | `catalog-list`, `checkout-page`, `orders-page` |

---

## Architecture Patterns

| Concern | Implementation |
|---------|----------------|
| **Components** | Standalone only (Angular 17) — no NgModules |
| **Templates** | New control flow: `@if`, `@for`, `@else` |
| **State** | Angular **Signals** + `computed()` for derived state |
| **Styling** | TailwindCSS utilities + Angular Material components |
| **Icons** | Google **Material Symbols Outlined** |
| **Routing** | Lazy `loadComponent()` + functional guards |
| **HTTP** | Functional interceptors (`HttpInterceptorFn`) |
| **API** | All calls via gateway; DTOs match Java backend |

### Signal-Based State Flow

```mermaid
flowchart TD
    A[User Action] --> B{Service}
    B --> C[Update Signal]
    C --> D[computed signals]
    D --> E[Template auto-updates]
    B --> F[HTTP API]
    F --> G{Success?}
    G -->|Yes| C
    G -->|No| H[Rollback / reload]
    H --> C
```

---

## Backend Service Mapping

All requests go through the **API Gateway** at `http://localhost:8080`.

| UI Feature | Microservice | Gateway Endpoint | Auth Required |
|------------|--------------|------------------|---------------|
| 🔐 Register | user-service | `POST /api/users` | ❌ Public |
| 🔐 Login | auth-service | `POST /oauth2/token` | ❌ Public |
| 👤 Profile | user-service | `GET/PUT /api/users/{id}` | ✅ JWT |
| 🛍️ Catalog | inventory-service | `GET /api/inventory/products` | ❌ Public |
| 📦 Product detail | inventory-service | `GET /api/inventory/products/{id}` | ✅ JWT* |
| 🛒 Cart | cart-service | `/api/carts/user/{userId}` | ✅ JWT |
| 📋 Place order | order-service | `POST /api/orders` | ✅ JWT |
| 💳 Payment | payment-service | `POST /api/payments` | ✅ JWT |
| 📜 Order history | order-service | `GET /api/orders/user/{userId}` | ✅ JWT |
| 🚚 Tracking | delivery-service | `GET /api/delivery/order/{orderId}` | ✅ JWT |
| 🧾 Invoice | invoice-service | `GET /api/invoices/order/{orderId}` | ✅ JWT |

> *Product list is public; single product GET may require JWT depending on gateway rules.

### OAuth2 Login Flow

```mermaid
sequenceDiagram
    participant UI as Angular UI
    participant GW as API Gateway
    participant Auth as auth-service
    participant User as user-service

    UI->>GW: POST /oauth2/token (password grant)
    GW->>Auth: Forward token request
    Auth-->>UI: access_token + refresh_token

    UI->>GW: GET /api/users/username/{username}
    Note over UI,GW: Authorization: Bearer {token}
    GW->>User: Forward with X-User-Id header
    User-->>UI: UserDto (id, profile, roles)

    UI->>GW: GET /api/carts/user/{userId}
    GW-->>UI: CartDto
```

**Demo credentials:** `admin` / `admin123`

**OAuth client (dev):**
- Client ID: `ecommerce-client`
- Client Secret: `secret`
- Scope: `openid read write`

---

## Core State Services

### AuthService — OAuth2 + Session Signals

**File:** `src/app/core/services/auth.service.ts`

| Signal / Computed | Type | Description |
|-------------------|------|-------------|
| `authState` | `StoredAuth \| null` | Token, expiry, username in localStorage |
| `userProfile` | `User \| null` | Full profile from user-service |
| `isAuthenticated` | `computed` | Token exists and not expired |
| `currentUser` | `computed` | Active user profile |
| `accessToken` | `computed` | Bearer token for interceptors |

**Key methods:**
- `register()` → `POST /api/users`
- `login()` → `POST /oauth2/token` → `loadProfile()`
- `restoreSession()` → called on app init via `provideAppInitializer`
- `logout()` → clears signals + localStorage

```typescript
readonly isAuthenticated = computed(() => {
  const auth = this.authState();
  return !!auth && auth.expiresAt > Date.now();
});

login(username: string, password: string) {
  return this.http.post<OAuthTokenResponse>(this.oauth.tokenUrl, body, { headers }).pipe(
    tap((token) => this.persistToken(username, token)),
    switchMap(() => this.loadProfile(username))
  );
}
```

---

### CartService — Optimistic UI with Rollback

**File:** `src/app/core/services/cart.service.ts`

| Signal | Description |
|--------|-------------|
| `cart` | Current `CartDto` from cart-service |
| `itemCount` | `computed` — total items badge |
| `totalPrice` | `computed` — cart total |
| `isEmpty` | `computed` — empty state check |

**Optimistic update pattern:**

```typescript
async addProduct(product: Product, quantity = 1): Promise<void> {
  this.applyOptimisticAdd(payload);          // 1. Update UI immediately
  try {
    const cart = await firstValueFrom(
      this.http.post<Cart>(`.../items`, payload)
    );
    this.cartSignal.set(cart);               // 2. Confirm with server
  } catch (error) {
    await this.loadCart();                   // 3. Rollback on failure
    throw error;
  }
}
```

---

### CatalogService — Filter, Sort & Infinite Scroll

**File:** `src/app/core/services/catalog.service.ts`

| Signal | Description |
|--------|-------------|
| `allProducts` | Full list from `GET /api/inventory/products` |
| `filters` | Search, category, price range, in-stock, sort |
| `filteredProducts` | `computed` — client-side filtered + sorted |
| `visibleProducts` | `computed` — paginated slice for infinite scroll |
| `hasMore` | `computed` — more items to load |

**Filter options:**
- 🔍 Search (name, SKU, description)
- 🏷️ Category dropdown
- 💰 Min / max price
- ✅ In-stock only toggle
- ↕️ Sort: name, price asc/desc, stock level

---

### CheckoutService — Order + Payment Orchestration

**File:** `src/app/core/services/checkout.service.ts`

Orchestrates the checkout pipeline:

```mermaid
flowchart LR
    A[Cart items] --> B[CreateOrderDto]
    B --> C[POST /api/orders]
    C --> D[CreatePaymentDto]
    D --> E[POST /api/payments]
    E --> F[Clear cart]
    F --> G[Navigate to order detail]
```

---

## HTTP Interceptors & Route Guards

### Auth Interceptor

**File:** `src/app/core/interceptors/auth.interceptor.ts`

Attaches `Authorization: Bearer {token}` to all requests except `/oauth2/token`.

```typescript
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const token = inject(AuthService).accessToken();
  if (!token || req.url.includes('/oauth2/token')) return next(req);
  return next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }));
};
```

### Error Interceptor

**File:** `src/app/core/interceptors/error.interceptor.ts`

| HTTP Status | Behavior |
|-------------|----------|
| `401` | Logout + redirect to login |
| `503` | SnackBar: service unavailable (circuit breaker) |
| `429` | SnackBar: rate limit exceeded |
| `400` | Show validation errors from `ErrorResponse` |
| Other | Generic error SnackBar |

### Route Guards

**File:** `src/app/core/guards/auth.guard.ts`

| Guard | Used On | Behavior |
|-------|---------|----------|
| `authGuard` | `/cart`, `/checkout`, `/profile/*` | Redirect to login with `returnUrl` |
| `guestGuard` | `/auth/*` | Redirect authenticated users to catalog |

---

## End-to-End User Journeys

### 1. Product Catalog

```mermaid
flowchart TD
    A[Load /catalog] --> B[GET /api/inventory/products]
    B --> C[Apply filters & sort]
    C --> D[Render product grid]
    D --> E{Scroll near bottom?}
    E -->|Yes| F[Load more items]
    F --> D
    E -->|No| G[User clicks product]
    G --> H[Product detail /catalog/:id]
    H --> I[Add to cart]
```

**Components:**
- `CatalogListComponent` — grid + infinite scroll
- `CatalogFiltersComponent` — sidebar filters (sticky on desktop)
- `ProductDetailComponent` — quantity selector + add to cart

---

### 2. Shopping Cart

**Route:** `/cart` (protected)

- Material **Table** with inline quantity controls
- Optimistic add / update / remove via Signals
- Order summary sidebar (sticky)
- **Proceed to checkout** button

---

### 3. Checkout — Material Stepper

**Route:** `/checkout` (protected)

| Step | Label | Content |
|------|-------|---------|
| 1️⃣ | **Shipping** | Address form, profile prefill, validation |
| 2️⃣ | **Payment** | Method selector + mock card form (client-side only) |
| 3️⃣ | **Review** | Order summary → Place order & pay |

> **Note:** Card data is validated client-side only. Only `CreatePaymentDto` is sent to the payment-service.

**On submit:**
1. `POST /api/orders` with `CreateOrderDto`
2. `POST /api/payments` with `CreatePaymentDto`
3. Clear cart via `DELETE /api/carts/user/{userId}`
4. Navigate to `/profile/orders/{orderId}`

---

### 4. Profile & Order History

| Route | Feature |
|-------|---------|
| `/profile` | Edit user profile (`PUT /api/users/{id}`) |
| `/profile/orders` | Order history table with status chips |
| `/profile/orders/:id` | Aggregated tracking view |

**Order detail aggregates data from:**

```typescript
getOrderTracking(orderId) {
  // Parallel fetch:
  // - GET /api/orders/{id}
  // - GET /api/payments/order/{orderId}
  // - GET /api/delivery/order/{orderId}
  // - GET /api/invoices/order/{orderId}
}
```

**Status chip colors:**

| Status | Color |
|--------|-------|
| `PENDING` | 🟡 Amber |
| `CONFIRMED` | 🔵 Blue |
| `PROCESSING` | 🟣 Indigo |
| `SHIPPED` | 🩵 Cyan |
| `DELIVERED` | 🟢 Green |
| `CANCELLED` | 🔴 Red |

---

## Type Definitions & DTOs

**File:** `src/app/core/models/index.ts`

All interfaces mirror Java backend DTOs:

| Interface | Backend DTO | Key Fields |
|-----------|-------------|------------|
| `User` | `UserDto` | id, username, email, firstName, lastName, address fields |
| `UserRegistration` | `UserRegistrationDto` | username, email, password, name, address |
| `Product` | `ProductDto` | id, sku, name, price, availableQuantity, status |
| `Cart` / `CartItem` | `CartDto` / `CartItemDto` | userId, items[], totalPrice |
| `Order` / `CreateOrder` | `OrderDto` / `CreateOrderDto` | orderNumber, status, shipping, items |
| `Payment` / `CreatePayment` | `PaymentDto` / `CreatePaymentDto` | transactionId, paymentMethod, amount |
| `Delivery` | `DeliveryDto` | trackingNumber, carrier, status |
| `Invoice` | `InvoiceDto` | invoiceNumber, totalAmount, status |

**Enums:**

```typescript
type OrderStatus = 'PENDING' | 'CONFIRMED' | 'PROCESSING' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';
type PaymentMethod = 'CREDIT_CARD' | 'DEBIT_CARD' | 'PAYPAL' | 'BANK_TRANSFER';
type PaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REFUNDED';
type DeliveryStatus = 'PENDING' | 'SHIPPED' | 'IN_TRANSIT' | 'DELIVERED' | 'CANCELLED';
type ProductStatus = 'ACTIVE' | 'INACTIVE' | 'OUT_OF_STOCK';
```

---

## Getting Started

### Prerequisites

| Tool | Version |
|------|---------|
| Node.js | 18+ |
| npm | 9+ |
| API Gateway | Running on port 8080 |

### Install & Run

```bash
cd frontend
npm install
npm start
```

| URL | Service |
|-----|---------|
| `http://localhost:4200` | Angular dev server |
| `http://localhost:8080` | API Gateway (backend) |

### Port-forward (Kubernetes)

```bash
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
```

### Build for Production

```bash
npm run build
# Output: dist/ecommerce-ui/
```

---

## Environment & Proxy Configuration

### Development (`environment.ts`)

Uses **relative URLs** — the Angular dev server proxies to the gateway:

```typescript
export const environment = {
  production: false,
  apiBaseUrl: '',                    // Relative → proxied
  oauthTokenUrl: '/oauth2/token',
  oauthClientId: 'ecommerce-client',
  oauthClientSecret: 'secret',
  oauthScope: 'openid read write'
};
```

### Proxy (`proxy.conf.json`)

```json
{
  "/api":  { "target": "http://localhost:8080", "secure": false, "changeOrigin": true },
  "/oauth2": { "target": "http://localhost:8080", "secure": false, "changeOrigin": true }
}
```

> Avoids CORS issues during local development.

### Production (`environment.prod.ts`)

Set `apiBaseUrl` to your deployed gateway URL (e.g. `https://api.yourdomain.com`).

---

## UI Theme & Styling

Custom CSS variables in `src/styles.scss`:

```scss
:root {
  --brand-primary: #4f46e5;    /* Indigo */
  --brand-accent:  #f59e0b;    /* Amber  */
  --surface-muted: #f8fafc;    /* Slate  */
}
```

**SnackBar panel classes:**

| Class | Color | Use |
|-------|-------|-----|
| `.snackbar-success` | Green | Cart add, order placed |
| `.snackbar-error` | Red | API errors, session expired |
| `.snackbar-info` | Blue | Informational messages |

---

## Route Map

| Path | Component | Guard |
|------|-----------|-------|
| `/` | → redirect to `/catalog` | — |
| `/catalog` | CatalogListComponent | — |
| `/catalog/:id` | ProductDetailComponent | — |
| `/cart` | CartPageComponent | `authGuard` |
| `/checkout` | CheckoutPageComponent | `authGuard` |
| `/profile` | ProfilePageComponent | `authGuard` |
| `/profile/orders` | OrdersPageComponent | `authGuard` |
| `/profile/orders/:id` | OrderDetailPageComponent | `authGuard` |
| `/auth/login` | LoginComponent | `guestGuard` |
| `/auth/register` | RegisterComponent | `guestGuard` |

---

## Quick Reference — API Checklist

```bash
# 1. Register (public)
POST /api/users

# 2. Login
POST /oauth2/token
  grant_type=password&username=admin&password=admin123&scope=openid

# 3. Browse catalog (public)
GET /api/inventory/products

# 4. Add to cart (JWT)
POST /api/carts/user/{userId}/items

# 5. Checkout (JWT)
POST /api/orders
POST /api/payments

# 6. Track order (JWT)
GET /api/orders/{id}
GET /api/payments/order/{orderId}
GET /api/delivery/order/{orderId}
```

---

*CommerceRace Frontend · Angular 17 · Enterprise E-Commerce UI · 2026*
