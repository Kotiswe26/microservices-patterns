# CommerceRace Frontend (Angular 17)

Production-ready Angular UI for the e-commerce microservices platform.

## Prerequisites

- Node.js 18+
- npm 9+
- API Gateway running at `http://localhost:8080`

## Quick start

```bash
cd frontend
npm install
npm start
```

Open `http://localhost:4200`.

## Backend integration

| Feature | Service | Gateway path |
|---------|---------|--------------|
| Register / Profile | user-service | `/api/users` |
| Login (OAuth2) | auth-service | `/oauth2/token` |
| Catalog | inventory-service | `/api/inventory/products` |
| Cart | cart-service | `/api/carts` |
| Checkout | order + payment | `/api/orders`, `/api/payments` |
| Order tracking | order, payment, delivery, invoice | `/api/orders`, `/api/payments`, `/api/delivery`, `/api/invoices` |

Demo credentials: `admin` / `admin123`

## Architecture

```
src/app/
├── core/          # Singleton services, guards, interceptors, models
├── shared/        # Layout shell, reusable UI, pipes
└── features/      # auth, catalog, cart, checkout, profile
```

State management uses Angular **Signals** in `AuthService`, `CartService`, `CatalogService`, and `CheckoutService`.

📖 **Full architecture guide:** [FRONTEND_ARCHITECTURE_GUIDE.md](./FRONTEND_ARCHITECTURE_GUIDE.md)
