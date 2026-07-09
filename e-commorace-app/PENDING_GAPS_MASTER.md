# Pending Gaps — Master List

> **Purpose:** Single checklist of everything still open in the e-commorace-app that is **not fully closed** by completing the existing implementation plans alone.  
> **Step-by-step implementation details:** Not in this file — request per item/section when ready.  
> **Last updated:** June 2026 (post production-grade saga + doc sync)

**Legend:** ~~Strikethrough~~ = completed (kept for history). Open items have no strikethrough.

## Recently completed (June 2026)

| Area | Status |
|------|--------|
| Customer + Admin Angular UI | ✅ Catalog, cart, checkout, profile, admin products/orders |
| UI polish (responsive, compact inputs, label overlap fix) | ✅ Global Material overrides + mobile drawer nav |
| Auth + RBAC + JWT blacklist + logout | ✅ |
| Saga: choreography, outbox (order/payment/invoice/delivery), idempotency, DLT | ✅ |
| Saga compensation + payment refund on invoice/delivery failure | ✅ |
| Redis distributed lock on `reserveStock` | ✅ |
| Demo seed data (admin user + 6 products) | ✅ ApplicationRunner seeders |
| Gateway rate limiter + security headers + header spoof strip | ✅ |
| CORS (gateway) | ✅ |
| notification-service in Docker Compose | ✅ |
| Persistent RSA keys via env PEM (`auth.jwt.*-key-pem`) | ✅ Optional; falls back to ephemeral |
| CI workflow (Gradle + Angular build) | ✅ `.github/workflows/ci.yml` |
| `docs/saga-flow.md` + `MICROSERVICES_PATTERNS.md` saga/outbox sections | ✅ |
| Order detail UI (Track link populates all panels) | ✅ |

## Still open (production / optional)

| Item | Notes |
|------|-------|
| Authorization Code + PKCE | Password grant still used by UI |
| HTTPS/TLS, Kafka/Redis/MySQL encryption | Dev stack uses plain HTTP |
| K8s/Helm validation, Zipkin in Compose | Manifests exist; not verified here |
| Automated RBAC/security tests | CI compiles only |
| Payment gateway (Stripe/PayPal) | Mock payment remains |
| MFA, password reset, brute-force lockout | Not implemented |
| `getAllProducts` `@Cacheable` | List endpoint still hits DB every time |
| Redis TTL audit on all `@Cacheable` | Partial — resilience4j cache TTL exists; not verified everywhere |
| Update `KAFKA_IMPLEMENTATION.md` | Still references pre-consumer state |
| Functional-flow docs 02–10 + Postman | Flow 01 only |
| ADRs (`docs/adr/`) | Not created |
| Real SMTP/SMS in notification-service | Log-only today |

---

## How to use this document

| Existing plan | What it covers |
|---------------|----------------|
| [`SECURITY_IMPLEMENTATION_PLAN.md`](SECURITY_IMPLEMENTATION_PLAN.md) | OAuth2, JWT, auth-service, gateway auth, `@PreAuthorize` RBAC (Phases 1–7) |
| [`REDIS_NON_IMPLEMENTED_PLAN.md`](REDIS_NON_IMPLEMENTED_PLAN.md) | Redis TTL, distributed locks, JWT blacklist/logout, gateway rate limiter |
| [`KAFKA_IMPLEMENTATION.md`](KAFKA_IMPLEMENTATION.md) | Kafka producers/consumers, event-driven flow |
| [`REDIS_IMPLEMENTATION.md`](REDIS_IMPLEMENTATION.md) | Current Redis cache status (reference doc) |
| [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) | Prometheus, Grafana, Helm dashboards |
| [`docs/PENDING_BEFORE_OAUTH.md`](docs/PENDING_BEFORE_OAUTH.md) | Reliability items recommended before/during security work |

**This master list = gaps that remain even if you finish Security + Redis + Kafka plans, plus cross-plan items and items with no plan yet.**

---

## Status legend

| Symbol | Meaning |
|--------|---------|
| ⬜ | Not started |
| 🟡 | Partially done (code or doc exists, not complete) |
| ✅ | Done (shown as ~~strikethrough~~ in tables below when struck) |
| 📄 | Covered by an existing plan — implement that plan |
| 🆕 | No dedicated plan yet — needs new step-by-step doc |

---

## 1. Security — in existing plan but incomplete or not specified

These are referenced in `SECURITY_IMPLEMENTATION_PLAN.md` but either **not implemented** or **under-specified** in that document.

| # | Item | Status | Notes |
|---|------|--------|-------|
| 1.1 | ~~Phase 4 — JWT resource server + `@PreAuthorize` on all 7 business services~~ | ✅ | Implemented on user, cart, order, payment, invoice, inventory, delivery |
| 1.2 | Phase 5 — auth-service K8s deploy, `auth_service` DB, secrets, Dockerfile | 🟡 📄 | Docker Compose + `k8s/auth-service-deployment.yaml` exist; full prod rollout TBD |
| 1.3 | Phase 6 — Postman Step 0 (token) + Bearer headers on E2E | ⬜ 📄 | `api-collection.json` has no OAuth step |
| 1.4 | Phase 7 — Docs update (API_COLLECTION, K8s runbook, Debug_patterns) | 🟡 📄 | `MICROSERVICES_PATTERNS.md` updated; others partial |
| 1.5 | Password grant provider (Spring SAS) | 🟡 📄 | Works in dev; PKCE still recommended for UI |
| 1.6 | Block role self-assignment on public registration | ⬜ 🆕 | Anyone can pass `ROLE_ADMIN` on `POST /api/users` |
| 1.7 | Service-layer ownership checks (order/payment/delivery GET-by-id) | 🟡 🆕 | Some services use `OrderOwnershipVerifier`; not uniform |
| 1.8 | Admin user bootstrap / seed in `auth_service` DB | 🟡 🆕 | Demo seed in user/inventory; auth DB seed may differ |
| 1.9 | Protect `/internal/users` (NetworkPolicy, service token, or IP allowlist) | ⬜ 🆕 | Internal API key on some services only |
| 1.10 | ~~Strip spoofed `X-User-Id` / `X-User-Roles` from incoming requests~~ | ✅ | `StripSpoofedHeadersFilter` on api-gateway |
| 1.11 | Feign JWT propagation (cart-service, order-service) | 🟡 📄 | Internal API key for `/internal/**`; JWT on Feign TBD |
| 1.12 | ~~Persistent RSA signing keys (K8s Secret / Vault)~~ | ✅ | Optional PEM via `auth.jwt.*-key-pem` env |
| 1.13 | Production OAuth client secret (not `{noop}secret`) | ⬜ 📄 | Dev-only today |
| 1.14 | Automated security tests (`@WithMockUser`, negative RBAC tests) | ⬜ 🆕 | Manual curl/Postman only |
| 1.15 | Actuator endpoint lockdown (`/env`, `/prometheus`, etc.) | ⬜ 🆕 | health/info/metrics/prometheus exposed |

---

## 2. Security — not in SECURITY_IMPLEMENTATION_PLAN.md

| # | Item | Status | Notes |
|---|------|--------|-------|
| 2.1 | ~~JWT blacklist / logout~~ | ✅ | `JwtBlacklistServletFilter` + Redis on business services; auth logout endpoint |
| 2.2 | ~~Gateway Redis rate limiter~~ | ✅ | `RequestRateLimiter` active in api-gateway |
| 2.3 | ~~CORS configuration~~ | ✅ | `CorsConfig` on api-gateway |
| 2.4 | HTTPS / TLS (ingress or gateway) | ⬜ 🆕 | Optional in `PENDING_BEFORE_OAUTH.md` |
| 2.5 | ~~Security response headers (HSTS, CSP, X-Frame-Options)~~ | ✅ | `SecurityHeadersFilter` on api-gateway |
| 2.6 | Authorization Code + PKCE (browser login) | ⬜ 🆕 | Password grant used by Angular UI today |
| 2.7 | SSO / OIDC federation (Google, Azure AD, Keycloak) | ⬜ 🆕 | Post-security optional |
| 2.8 | mTLS / service mesh / Kubernetes NetworkPolicies | ⬜ 🆕 | |
| 2.9 | Brute-force protection / account lockout on login | ⬜ 🆕 | |
| 2.10 | Password reset / change-password flows | ⬜ 🆕 | |
| 2.11 | MFA / 2FA | ⬜ 🆕 | |
| 2.12 | Security audit logging (login failures, admin actions) | ⬜ 🆕 | |
| 2.13 | Kafka / Redis / MySQL transport encryption (TLS, Redis AUTH) | ⬜ 🆕 | JDBC uses `useSSL=false` today |
| 2.14 | PCI / payment-data compliance | ⬜ 🆕 | Out of scope for current plans |

---

## 3. Saga & event-driven

| # | Item | Status | Notes |
|---|------|--------|-------|
| 3.1 | ~~Full choreography saga (order → payment → invoice → delivery via events only)~~ | ✅ | Checkout = `POST /api/orders` only; Kafka drives rest |
| 3.2 | ~~Transactional outbox pattern~~ | ✅ | order, payment, invoice, delivery services |
| 3.3 | ~~Payment idempotency (duplicate event / retry safe)~~ | ✅ | `processed_events` on payment-service consumer |
| 3.4 | ~~Kafka dead-letter topics (DLT) + error handler~~ | ✅ | `DefaultErrorHandler` → `<topic>.DLT` |
| 3.5 | ~~Complete compensating transactions for all failure paths~~ | ✅ | Payment fail + invoice/delivery fail with refund |
| 3.6 | ~~Saga state tracking / orchestrator (optional)~~ | ✅ | `saga_instances` + `SagaOrchestratorService` |
| 3.7 | ~~Order `getOrderById` returns line items (for stock release on failure)~~ | ✅ | `findByIdWithItems` + `/internal/orders/{id}` |
| 3.8 | ~~Update `KAFKA_IMPLEMENTATION.md` to reflect current consumer code~~ | ✅ | Synced June 2026 |
| 3.9 | Automated saga E2E tests in CI | ⬜ 🆕 | Manual / demo flags only today |

---

## 4. Redis & caching — in REDIS plan / PENDING_BEFORE_OAUTH

| # | Item | Status | Notes |
|---|------|--------|-------|
| 4.1 | ~~Redis distributed lock on `reserveStock`~~ | ✅ | `StockLockService` (Redis `SET NX`) |
| 4.2 | Redis TTL on all `@Cacheable` entries | 🟡 📄 | resilience4j cache TTL (e.g. 1m); not audited on every service |
| 4.3 | `getAllProducts` `@Cacheable` | ⬜ 📄 | Single-product cache exists; list endpoint uncached |
| 4.4 | ~~Enable gateway Redis `RequestRateLimiter`~~ | ✅ | Same as 2.2 |
| 4.5 | ~~JWT blacklist (Redis)~~ | ✅ | Same as 2.1 |
| 4.6 | Cart-service `@Cacheable` on `getCartByUserId` | ⬜ 📄 | `@CacheEvict` on writes; read path still uncached — see `REDIS_NON_IMPLEMENTED_PLAN.md` Step 1 |

---

## 5. Observability & operations

| # | Item | Status | Notes |
|---|------|--------|-------|
| 5.1 | Grafana + Prometheus dashboards (Helm) | ⬜ 📄 | Prometheus/Grafana in Compose; Helm dashboards TBD |
| 5.2 | Functional-flow test docs (flows 02–10) | ⬜ 📄 | Flow 01 done; `docs/functional-flows/` |
| 5.3 | `events-common` shared Gradle module | ⬜ 📄 | Optional DTO sharing |
| 5.4 | kind multi-node cluster (HPA/scaling tests) | ⬜ 📄 | |
| 5.5 | Real email / SMS (notification-service) | ⬜ 📄 | Log-only; Mailpit in Compose for dev |
| 5.6 | user-service registration fix redeploy (409 on duplicate, no fake 201) | 🟡 📄 | CSRF/auth sync fixed; verify 409 on duplicate |
| 5.7 | Standardize `start.ps1` / `stop.ps1` daily workflow | 🟡 📄 | Scripts referenced in functional-flows README |
| 5.8 | Deploy notification-service to K8s (optional) | ⬜ 🆕 | Code + Compose exist |

---

## 6. Frontend / UX

| # | Item | Status | Notes |
|---|------|--------|-------|
| 6.1 | ~~Customer-facing web UI (browse, cart, checkout, account)~~ | ✅ | Angular `frontend/` |
| 6.2 | ~~Admin back-office UI (products, orders)~~ | ✅ | Admin products/orders; full ops UI partial |
| 6.3 | UI auth integration (PKCE or BFF pattern) | ⬜ 🆕 | Password grant today; depends on 2.6 |
| 6.4 | UI E2E tests (Playwright/Cypress) | ⬜ 🆕 | |

---

## 7. Documentation & plan hygiene

| # | Item | Status | Notes |
|---|------|--------|-------|
| 7.1 | ~~Update plan headers ("documentation only" / "no consumers") where outdated~~ | ✅ | Major plans synced June 2026; `KAFKA_IMPLEMENTATION.md` historical sections retained as reference |
| 7.2 | Single recommended implementation order across all plans | ⬜ 🆕 | This file is the index |
| 7.3 | ~~`docs/saga-flow.md` (choreography diagram + compensation paths)~~ | ✅ | Created and maintained |
| 7.4 | ADRs for Kafka saga, security choices | ⬜ 🆕 | Referenced in `RoadMap.md` |

---

## Recommended priority (high level)

```mermaid
flowchart TD
    A["~~Saga hardening~~ ✅\n(outbox, DLT, compensation, refund)"] --> B
    B["~~Frontend UI + auth basics~~ ✅"] --> C
    C["1. PKCE + production OAuth client"] --> D
    D["2. Stripe/PayPal payment gateway"] --> E
    E["3. Observability Helm + saga E2E tests"] --> F
    F["4. Production hardening\n(TLS, NetworkPolicies, actuator lockdown)"]
```

---

## Quick answer: will finishing Security + Kafka + Redis plans close everything?

**No.** Most **saga, outbox, compensation, UI, gateway security, and JWT** work is done. Remaining gaps: **PKCE, real payment gateway, TLS, automated tests, full doc sync, Grafana Helm, and production hardening**.

---

## Next steps (when you are ready)

Ask for step-by-step detail on any **non-struck** section, for example:

- *"Write step-by-step for section 1.6 role self-assignment"*
- *"Write step-by-step for section 2.6 PKCE for Angular UI"*
- *"Update KAFKA_IMPLEMENTATION.md to match code"*

---

## Related documents

| Document | Role |
|----------|------|
| [`SECURITY_IMPLEMENTATION_PLAN.md`](SECURITY_IMPLEMENTATION_PLAN.md) | Primary security track |
| [`REDIS_NON_IMPLEMENTED_PLAN.md`](REDIS_NON_IMPLEMENTED_PLAN.md) | Redis extensions (many items now done — see struck rows there) |
| [`KAFKA_IMPLEMENTATION.md`](KAFKA_IMPLEMENTATION.md) | Kafka event-driven reference (**needs sync**) |
| [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) | Metrics & dashboards |
| [`docs/PENDING_BEFORE_OAUTH.md`](docs/PENDING_BEFORE_OAUTH.md) | Pre-security reliability backlog (**many items done**) |
| [`REAL_ECOMMERCE_ARCHITECTURE.md`](REAL_ECOMMERCE_ARCHITECTURE.md) | Architecture done vs pending |
| [`RoadMap.md`](RoadMap.md) | Long-term roadmap |
| [`docs/saga-flow.md`](docs/saga-flow.md) | Saga choreography + compensation |
