# Pending Work — Platform & Production Readiness

> Originally titled "Before OAuth2 + JWT Security." **OAuth2/JWT is now implemented** (June 2026); this file tracks remaining platform, ops, and production items.  
> **Legend:** ~~Strikethrough~~ = completed (kept for audit trail).

**Last updated:** June 2026

---

## Already completed (reference)

These do **not** need to be redone:

| Area | Status |
|------|--------|
| Feign: cart→inventory, order→user, order→inventory | ✅ Done |
| Kafka consumers (payment, invoice, delivery, order, inventory, notification) | ✅ Done |
| notification-service (Kafka-only, log notifications) | ✅ Done |
| Redis cart `@Cacheable` on `getCartByUserId` | ⬜ Open — `@CacheEvict` on writes only |
| Zipkin distributed tracing | ✅ Done |
| Core business flows (register → cart → order → async payment/invoice/delivery) | ✅ Done |
| ~~Redis distributed lock on `reserveStock`~~ | ✅ `StockLockService` |
| ~~Gateway rate limiter~~ | ✅ `RequestRateLimiter` enabled |
| ~~Payment idempotency~~ | ✅ `processed_events` on payment consumer |
| ~~Kafka DLT on consumers~~ | ✅ `DefaultErrorHandler` → `.DLT` |
| ~~Order `getOrderById` with line items~~ | ✅ `findByIdWithItems` |
| ~~Transactional outbox (saga services)~~ | ✅ order, payment, invoice, delivery |
| ~~Saga compensation + payment refund~~ | ✅ `SagaCompensationService` |
| OAuth2 auth-service + JWT resource servers + `@PreAuthorize` | ✅ Done (PKCE still optional) |
| ~~JWT blacklist / logout~~ | ✅ Redis + filters |
| ~~CORS + security headers (gateway)~~ | ✅ Done |
| Angular UI (catalog, cart, checkout, profile, admin) | ✅ Done |

See [REAL_ECOMMERCE_ARCHITECTURE.md](../REAL_ECOMMERCE_ARCHITECTURE.md) and [PENDING_GAPS_MASTER.md](../PENDING_GAPS_MASTER.md) for full status.

---

## 1. Core application & reliability

| # | Item | Service / area | Priority | Notes |
|---|------|----------------|----------|-------|
| 1a | **Cart `@Cacheable` on `getCartByUserId`** | cart-service | Low | Evict annotations exist; read path uncached |
| 1 | ~~**Redis distributed lock** on `reserveStock`~~ | inventory-service | — | ✅ `lock:stock:{productId}` via Redis |
| 2 | **Redis TTL** on all caches | all services with `@Cacheable` | Medium | resilience4j cache TTL exists; audit all services |
| 3 | **`getAllProducts` `@Cacheable`** | inventory-service | Low | List endpoint still uncached |
| 4 | ~~**Gateway rate limiter** (enable)~~ | api-gateway | — | ✅ Active |
| 5 | ~~**Payment idempotency**~~ | payment-service | — | ✅ `IdempotencyService` + `processed_events` |
| 6 | ~~**Kafka dead-letter queue (DLT)**~~ | all consumer services | — | ✅ Per-service `KafkaConsumerConfig` |
| 7 | ~~**Order `getOrderById` includes line items**~~ | order-service | — | ✅ `findByIdWithItems` |

---

## 2. Operations & observability

| # | Item | Area | Priority | Notes |
|---|------|------|----------|-------|
| 8 | **Grafana + Prometheus dashboards** | K8s / Helm | Low | Compose has Prometheus/Grafana; Helm dashboards TBD |
| 9 | **`events-common` Gradle module** | build / all producers & consumers | Low | Optional shared event DTOs |
| 10 | **kind multi-node cluster** | infra | Low (last) | For HPA / scaling tests |

---

## 3. Quality, testing & UX (recommended before production)

| # | Item | Area | Priority | Notes |
|---|------|------|----------|-------|
| 11 | **Functional-flow test docs + Postman** | `docs/functional-flows/` | Medium | Flow **01** done. Flows **02–10** still pending |
| 12 | **Real email / SMS** | notification-service | Low | Log-only; Mailpit in Compose for dev |
| 13 | **Redeploy user-service registration fix** | user-service | Medium | Verify **409** on duplicate; auth CSRF sync fixed |
| 14 | **`start.ps1` / `stop.ps1` in daily workflow** | repo root | Low | Referenced in functional-flows README |

---

## 4. Completed via SECURITY_IMPLEMENTATION_PLAN (was deferred)

Track originally in security plan — **now implemented** in code:

| Item | Status |
|------|--------|
| ~~auth-service (Spring Authorization Server)~~ | ✅ |
| ~~OAuth2 login + JWT issuance~~ | ✅ (password grant; PKCE TBD) |
| ~~API Gateway JWT validation~~ | ✅ |
| ~~`@PreAuthorize` on business APIs~~ | ✅ |
| ~~JWT blacklist / logout~~ | ✅ |
| BCrypt passwords + roles sync to auth-service | 🟡 Partial |

---

## 5. Optional enhancements (not blocking production demo)

| Item | Notes |
|------|-------|
| **HTTPS / TLS** | Ingress or gateway TLS + certs |
| **Authorization Code + PKCE** | Replace password grant in Angular UI |
| **SSO (Google / Azure AD / Keycloak)** | OIDC on top of auth-service |
| **Stripe / PayPal** | Replace mock payment processor |
| **Automated saga E2E tests** | CI integration tests |

---

## Recommended implementation order (updated)

```mermaid
flowchart TD
    A["~~5 Payment idempotency~~ ✅"] --> B
    B["~~1 Redis lock~~ ✅"] --> C
    C["2 Redis TTL audit"] --> D
    D["~~4 Gateway rate limiter~~ ✅"] --> E
    E["~~6 Kafka DLT~~ ✅"] --> F
    F["3 getAllProducts cache"] --> G
    G["~~7 Order API with items~~ ✅"] --> H
    H["11 Functional-flow docs 02-10"] --> I
    I["8 Grafana / Prometheus Helm"] --> J
    J["PKCE + Stripe + saga E2E tests"]
```

**Next practical focus:** **2 → 3 → 11 → PKCE → payment gateway**

---

## Related documents

| Document | Purpose |
|----------|---------|
| [REAL_ECOMMERCE_ARCHITECTURE.md](../REAL_ECOMMERCE_ARCHITECTURE.md) | Full architecture; done vs pending table |
| [PENDING_GAPS_MASTER.md](../PENDING_GAPS_MASTER.md) | Master gap list with strikethrough |
| [SECURITY_IMPLEMENTATION_PLAN.md](../SECURITY_IMPLEMENTATION_PLAN.md) | OAuth2 + JWT + roles |
| [docs/saga-flow.md](./saga-flow.md) | Saga flow (complete) |
| [docs/functional-flows/README.md](./functional-flows/README.md) | Postman E2E per flow |
| [docs/functional-flows/01-user-registration.md](./functional-flows/01-user-registration.md) | Flow 01 — complete |

---

## Checklist (copy for tracking)

- [x] ~~1. Redis distributed lock — `reserveStock`~~
- [ ] 2. Redis TTL — all caches (audit)
- [ ] 3. `getAllProducts` cache
- [x] ~~4. Gateway rate limiter enabled~~
- [x] ~~5. Payment idempotency~~
- [x] ~~6. Kafka DLT on consumers~~
- [x] ~~7. Order `getOrderById` with items~~
- [ ] 8. Grafana + Prometheus (Helm dashboards)
- [ ] 9. `events-common` module (optional)
- [ ] 10. kind multi-node (optional)
- [ ] 11. Functional flows 02–10 docs + Postman
- [ ] 12. Real SMTP / SMS (optional)
- [ ] 13. User registration 409 on duplicate (verify deployed)
- [x] ~~OAuth2 + JWT + RBAC + blacklist~~ (PKCE still open)
- [ ] → **PKCE, Stripe, saga E2E tests, TLS**
