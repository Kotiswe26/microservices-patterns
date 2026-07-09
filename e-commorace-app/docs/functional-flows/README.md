# Functional Flow Testing

**Start cluster + port-forwards:** `.\start.ps1` or `start.bat` from repo root  
**Stop port-forwards:** `.\stop.ps1` or `stop.bat` (add `-Minikube` to stop cluster)

Postman collections and step-by-step guides for each **coding-complete** flow.

> **Platform status (June 2026):** OAuth2/JWT, Kafka saga (outbox + compensation), and Angular UI are implemented. Flow docs below are still being added one at a time; only flow 01 has a full Postman collection today.

| # | Flow | Doc | Postman collection | Status |
|---|------|-----|-------------------|--------|
| 01 | User Registration | [01-user-registration.md](./01-user-registration.md) | [01-user-registration.postman_collection.json](./01-user-registration.postman_collection.json) | ✅ Ready for review |
| 02 | Browse Products | — | — | Pending |
| 03 | Shopping Cart | — | — | Pending |
| 04 | Checkout / Place Order | — | — | Pending |
| 05 | Auto Payment | — | — | Pending |
| 06 | Payment Succeeded | — | — | Pending |
| 07 | Payment Failed | — | — | Pending |
| 08 | Delivery Lifecycle | — | — | Pending |
| 09 | Low Stock Alert | — | — | Pending |
| 10 | Event-driven Notifications | — | — | Pending |

Generate one flow at a time; confirm with **ok** before the next.
