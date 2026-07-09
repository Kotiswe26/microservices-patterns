# E-Commerce Platform — Lead-Level Roadmap

> **Audience:** Engineers targeting **lead / principal / 10+ years** roles who already have this Spring Boot + Kafka + Kubernetes microservices stack running locally.
>
> **Companion docs:** [MICROSERVICES_PATTERNS.md](./MICROSERVICES_PATTERNS.md) · [Debug_patterns.md](./Debug_patterns.md) · [KUBERNETES_FIXES_APPLIED.md](./KUBERNETES_FIXES_APPLIED.md)
>
> **Security:** OAuth2/JWT implemented in parallel with Phases 1–2 — see [`SECURITY_IMPLEMENTATION_PLAN.md`](SECURITY_IMPLEMENTATION_PLAN.md).

---

## Table of Contents

1. [Current State Summary](#current-state-summary)
2. [Lead-Level Expectations](#lead-level-expectations)
3. [90-Day Roadmap Overview](#90-day-roadmap-overview)
4. [Phase 1 — Foundation & Production Mindset (Weeks 1–4)](#phase-1--foundation--production-mindset-weeks-14)
5. [Phase 2 — Async, Data & Reliability (Weeks 5–8)](#phase-2--async-data--reliability-weeks-58)
6. [Phase 3 — Platform, Scale & Leadership Artifacts (Weeks 9–12)](#phase-3--platform-scale--leadership-artifacts-weeks-912)
7. [Security Track (Parallel)](#security-track-parallel)
8. [Interview Preparation](#interview-preparation)
9. [Hands-On Job Readiness Checklist](#hands-on-job-readiness-checklist)
10. [What to Defer (Lead Judgment)](#what-to-defer-lead-judgment)
11. [Success Metrics](#success-metrics)

---

## Current State Summary

### What you already have (strong foundation)

| Area | Status | Evidence in repo |
|------|--------|------------------|
| Service decomposition | ✅ Complete | 8 services + API gateway |
| API Gateway | ✅ Complete | Routing, CircuitBreaker, Retry, fallbacks |
| Resilience4j | ✅ Complete | Circuit breaker, retry, bulkhead, timeout, rate limit |
| Database per service | ✅ Complete | 8 MySQL schemas |
| Anti-corruption (DTO/Mapper) | ✅ Complete | `*Mapper` in all services |
| Kafka producers | ✅ Complete | `*EventProducer` in all 7 business services |
| K8s deployment | ✅ Complete | Deployments, Services, ConfigMap, Secret, HPA, probes |
| Health & metrics | ✅ Partial | Actuator, Prometheus export, trace IDs in logs |
| Documentation | ✅ Good | Patterns doc, debug guide, K8s fixes |

### Known gaps (honest baseline)

| Area | Gap | Impact at lead interviews |
|------|-----|-------------------------|
| ~~Kafka consumers / Saga~~ | ~~No `@KafkaListener`~~ | ✅ Full choreography + compensation — demo via checkout |
| ~~Gateway rate limiting~~ | ~~Commented out~~ | ✅ Redis `RequestRateLimiter` active |
| ~~Distributed tracing UI~~ | ~~No Zipkin~~ | ✅ Zipkin configured (Compose/K8s optional) |
| ~~CI/CD~~ | ~~Scripts only~~ | ✅ `.github/workflows/ci.yml` (Gradle + Angular) |
| Cloud K8s | Minikube only | Limited production ops narrative |
| ~~Transactional outbox~~ | ~~Not implemented~~ | ✅ All saga services use outbox |
| Load / chaos testing | Not documented | No capacity or failure evidence |
| ADRs / runbooks | Partial (`saga-flow.md` only) | Missing full ADR set |
| PKCE / Stripe | Password grant + mock payment | Production auth/payment story |

---

## Lead-Level Expectations

At **10+ years / lead**, you are evaluated on:

1. **System design** — trade-offs, boundaries, sync vs async, consistency models
2. **Production operations** — deploy, observe, alert, incident response, rollback
3. **Data & messaging** — Kafka depth, saga, idempotency, outbox
4. **Platform engineering** — K8s beyond `kubectl apply`, environments, GitOps
5. **Engineering excellence** — ADRs, standards, testing strategy, quality gates
6. **Leadership** — roadmap prioritization, mentoring, stakeholder communication, postmortems

> **Goal of this roadmap:** Close the gap between “working lab project” and “lead can own this in production.”

---

## 90-Day Roadmap Overview

```
Week  1-4   Phase 1  Foundation & Production Mindset
Week  5-8   Phase 2  Async, Data & Reliability
Week  9-12  Phase 3  Platform, Scale & Leadership Artifacts
Parallel       Security  OAuth2 / JWT (your plan)
```

| Phase | Theme | Primary deliverables |
|-------|--------|----------------------|
| 1 | Operate what you built | Observability stack, CI/CD smoke deploy, ADRs, runbooks |
| 2 | ~~Complete the architecture~~ | ~~Kafka consumers, saga, outbox~~ ✅; schema/versioning, E2E tests remain |
| 3 | Scale & lead | Load test report, cloud/minikube-prod parity, chaos drill, portfolio narrative |

---

## Phase 1 — Foundation & Production Mindset (Weeks 1–4)

### Week 1 — Master the existing system

| Task | Action | Repo reference |
|------|--------|----------------|
| Run full stack | `.\START.ps1` + port-forward | `START.ps1` |
| E2E API flow | User → Cart → Order → Payment → Invoice → Delivery | `Debug_patterns.md` |
| Pattern debugging | Circuit breaker, rate limit, health | `Debug_patterns.md` |
| Document baseline | Note p95 latency, pod memory at rest | Your notes |

**Outcome:** You can demo the system end-to-end without looking at docs.

---

### Week 2 — Observability as a system

| Task | Implementation target | Files to add/change |
|------|----------------------|---------------------|
| Deploy Prometheus | Scrape actuator `/actuator/prometheus` on all services | `k8s/prometheus.yaml` (new) |
| Deploy Grafana | Dashboard: RED metrics per service | `k8s/grafana.yaml`, `grafana/dashboards/` (new) |
| Deploy Zipkin or Jaeger | Trace UI for gateway → service calls | `k8s/zipkin.yaml` (new) |
| Define one SLO | e.g. `POST /api/orders` p95 &lt; 2s, error rate &lt; 1% | `docs/slo-checkout.md` (new) |
| Alert rules | Pod restart, error rate spike, Kafka broker down | `prometheus/alerts.yml` (new) |

**Lead interview talking point:**
> “We defined SLIs on rate, errors, and duration for the checkout path, with Grafana dashboards and Alertmanager rules for pod restarts and 5xx spikes.”

**Verification:**
```powershell
kubectl get pods -n e-commerce
# Open Grafana → confirm metrics from user-service, order-service, api-gateway
# Open Zipkin → trace one POST /api/orders through gateway → order-service
```

---

### Week 3 — CI/CD and environment discipline

| Task | Implementation target |
|------|----------------------|
| GitHub Actions (or Jenkins) pipeline | Build JAR → Docker image → `minikube image load` → `kubectl apply` |
| Smoke test stage | `curl` gateway `/actuator/health` after deploy |
| Image tagging strategy | `service:git-sha` not only `1.0.0` |
| Kustomize or Helm overlays | `dev` vs `staging` value files (replicas, resources) |
| Secrets hygiene | Never commit real secrets; document `secret.yaml` as template |

**Suggested pipeline stages:**
```
1. checkout
2. gradle build (all modules or changed services)
3. docker build per service
4. (optional) unit tests
5. deploy to minikube / dev cluster
6. smoke: actuator health on gateway + one API
```

**Lead interview talking point:**
> “We promote immutable artifacts; config differs per environment via Kustomize overlays; rollback is redeploy previous image tag.”

---

### Week 4 — Leadership artifacts (documentation)

| Artifact | Purpose | Suggested path |
|----------|---------|----------------|
| ADR-001 | Why microservices vs modular monolith | `docs/adr/001-microservices-split.md` |
| ADR-002 | Why Kafka for order flow (async saga) | `docs/adr/002-kafka-event-driven.md` |
| ADR-003 | Why Resilience4j at service layer vs only gateway | `docs/adr/003-resilience-placement.md` |
| ADR-004 | Why DB-per-schema on shared MySQL (lab) vs dedicated instance (prod) | `docs/adr/004-database-strategy.md` |
| Runbook: service down | Scale, logs, restart, fallback behavior | `docs/runbooks/service-unavailable.md` |
| Runbook: Kafka lag | Consumer lag, broker health, topic inspection | `docs/runbooks/kafka-lag.md` |
| Runbook: MySQL / Redis failure | Dependency impact per service | `docs/runbooks/datastore-failure.md` |

**Lead interview talking point:**
> “We record decisions in ADRs so the team understands constraints; runbooks reduce mean time to recovery.”

---

## Phase 2 — Async, Data & Reliability (Weeks 5–8)

### ~~Week 5 — Kafka consumers (close the biggest gap)~~ ✅ Done (June 2026)

| Task | Target | Status |
|------|--------|--------|
| ~~Add `@KafkaListener` in payment-service~~ | Consume `order-events` → create payment | ✅ |
| ~~Add consumer in invoice-service~~ | Consume `payment-events` → create invoice | ✅ |
| ~~Add consumer in delivery-service~~ | Consume `payment-events` → create delivery | ✅ |
| ~~Idempotency~~ | Check event ID before duplicate processing | ✅ `processed_events` |
| Logging | Log partition, offset, event ID on consume | 🟡 Partial |

**Suggested flow (choreography saga):**
```
POST /api/orders
    → order-service saves order
    → publishes OrderEvent to "orders"
        → payment-service consumes → publishes PaymentEvent to "payments"
            → invoice-service consumes
        → delivery-service consumes (on order or payment event)
```

**Files to create (example):**
- `payment-service/.../consumer/OrderEventConsumer.java`
- `invoice-service/.../consumer/PaymentEventConsumer.java`

**Update:** ~~`MICROSERVICES_PATTERNS.md` — mark Saga/Event-Driven as fully implemented~~ ✅ Done. See [`docs/saga-flow.md`](docs/saga-flow.md).

**Verification:**
```powershell
# After POST /api/orders
kubectl logs deployment/payment-service -n e-commerce --tail=50
kubectl exec -it deployment/kafka -n e-commerce -- \
  kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic orders --from-beginning --max-messages 3
```

---

### ~~Week 6 — Saga compensation & failure handling~~ ✅ Done (June 2026)

| Task | Target | Status |
|------|--------|--------|
| ~~Compensation events~~ | `PAYMENT_FAILED`, `INVOICE_FAILED`, `DELIVERY_FAILED` | ✅ |
| ~~Rollback path~~ | Failures → cancel order → `ORDER_CANCELLED` → release stock | ✅ |
| ~~Payment refund on late failure~~ | Invoice/delivery fail after payment | ✅ internal refund API |
| ~~DLQ (dead letter queue)~~ | `<topic>.DLT` after retries | ✅ |
| ~~Retry policy~~ | Spring Kafka `DefaultErrorHandler` | ✅ |
| ~~Document saga diagram~~ | `docs/saga-flow.md` | ✅ |
| ~~Transactional outbox~~ | order, payment, invoice, delivery | ✅ |

**Lead interview talking point:**
> “We use choreography with compensating events; we avoid 2PC; idempotency keys on consumers prevent duplicate side effects.”

---

### ~~Week 7 — Transactional outbox & data consistency~~ ✅ Done (June 2026)

| Task | Target | Status |
|------|--------|--------|
| ~~Outbox table in order-service~~ | `outbox_events` same transaction as orders | ✅ |
| ~~Outbox on payment, invoice, delivery~~ | All saga event publishers | ✅ |
| ~~Outbox relay~~ | Scheduled `OutboxPublisher` (3s poll) | ✅ |
| Idempotency on all consumers | Including order-service | ✅ |
| Schema versioning for events | Avro/JSON schema registry | ⬜ Open |
| Flyway/Liquibase | Versioned migrations per service (replace `ddl-auto: update` in prod) | ⬜ Open |
| Read path clarity | Document partial CQRS: cache + same DB today; read replica as prod step | 🟡 Partial |

**Lead interview talking point:**
> “Order creation and event publish are atomic via outbox — we never have an order in DB without an event intended for downstream services.”

---

### Week 8 — API contracts & integration quality

| Task | Target |
|------|--------|
| OpenAPI per service | Springdoc → publish spec per service |
| Contract tests | Pact: order-service consumer / inventory-service provider (one pair) |
| API versioning policy | `/api/v1/users` or header-based — document in ADR |
| Idempotency on POST | `Idempotency-Key` header on `POST /api/orders` |
| Error contract standard | RFC 7807 Problem Details across services | `GlobalExceptionHandler` alignment |

---

## Phase 3 — Platform, Scale & Leadership Artifacts (Weeks 9–12)

### Week 9 — Kubernetes lead depth

| Task | Target | K8s object |
|------|--------|------------|
| NetworkPolicy | Restrict traffic: only gateway → services, services → mysql/redis/kafka | `NetworkPolicy` |
| PodDisruptionBudget | Min available during rollouts | `PDB` |
| Resource tuning | Requests/limits from Week 9 load test data | deployments |
| Ingress + TLS | NGINX Ingress in front of gateway (local cert) | `ingress.yaml` enhance |
| Persistent MySQL | PVC + storage class (not ephemeral lab data loss) | `mysql-deployment.yaml` |
| Enable gateway rate limit | Uncomment `RequestRateLimiter` when Redis stable | `api-gateway/.../application.yml` |

**Lead interview talking point:**
> “Rollouts use PDB and readiness probes; NetworkPolicy limits blast radius; Ingress terminates TLS at the edge.”

---

### Week 10 — Load testing & capacity

| Task | Target |
|------|--------|
| k6 or Gatling scripts | Ramp: 10 → 50 → 100 RPS on checkout path |
| Bottleneck report | Document: gateway vs order-service vs MySQL vs Kafka |
| HPA validation | Ensure metrics-server works; observe scale-up |
| Connection pools | HikariCP pool sizes vs pod count × replicas |
| Publish report | `docs/capacity-report.md` with graphs and recommendations |

**Example conclusions to document:**
- Single-node Minikube ceiling (~50–150 RPS mixed)
- MySQL connection pool exhaustion threshold
- Recommended replica counts for gateway + order-service under target load

---

### Week 11 — Chaos and resilience validation

| Task | Scenario |
|------|----------|
| Pod kill | `kubectl delete pod` — verify K8s restarts, HPA recovers |
| Service scale to 0 | Gateway circuit breaker fallback (already in Debug_patterns.md) |
| Kafka broker restart | Producers buffer / consumers lag recovery |
| Slow MySQL | Observe timeout + circuit breaker at service layer |
| Network delay (optional) | chaos-mesh or manual — document behavior |

**Deliverable:** `docs/chaos-drill-results.md` — scenario, expected behavior, actual behavior, action items.

---

### Week 12 — Cloud readiness & portfolio narrative

| Task | Target |
|------|--------|
| Deploy to managed K8s (optional) | One cloud: EKS/AKS/GKE free tier or local kind cluster |
| Managed dependencies (document) | RDS, ElastiCache, MSK as prod targets |
| README “Architecture at a glance” | One diagram: clients → ingress → gateway → services → data |
| 30-minute demo script | Live: deploy, E2E order, show trace, show metric, kill pod, show recovery |
| Resume / interview bullets | 5 bullets tied to measurable outcomes |

**Portfolio one-liner:**
> Event-driven e-commerce on Spring Boot 3, 11 microservices + Angular UI, API Gateway with OAuth2/JWT and Resilience4j, Kafka saga (orchestration + compensation), transactional outbox, observability (Prometheus/Grafana/Zipkin), CI/CD, K8s with HPA and runbooks — documented ADRs and load-tested to X RPS on lab cluster.

---

## Security Track — Status (June 2026)

| Item | Status |
|------|--------|
| ~~OAuth2 Authorization Server (`auth-service`)~~ | ✅ Done — password grant in dev |
| ~~API Gateway JWT validation + route rules~~ | ✅ Done |
| ~~Business services resource server + `@PreAuthorize`~~ | ✅ Done |
| ~~JWT blacklist on logout~~ | ✅ Done (Redis) |
| PKCE / Authorization Code for Angular UI | ⬜ Open — password grant today |
| Production secrets, MFA, password reset | ⬜ Open — see `PENDING_GAPS_MASTER.md` |
| Rate limiting per JWT `sub` (not only IP) | ⬜ Open — gateway uses IP buckets today |
| Centralized identity (Keycloak / Auth0 / Cognito) | ⬜ Optional future |

---

## Interview Preparation

### Stories to prepare (STAR format)

| Story | Situation | Your repo hook |
|-------|-----------|----------------|
| Production incident | Service CrashLoop due to wrong Redis env key | `KUBERNETES_FIXES_APPLIED.md` |
| Architecture decision | Why Kafka producers first, consumers next | ADR-002 |
| Scaling decision | HPA + memory limits on Minikube | `k8s/hpa.yaml`, capacity report |
| Trade-off | Gateway rate limit off vs service rate limit on | `application.yml` |
| Mentoring | How Debug_patterns.md onboards new devs | `Debug_patterns.md` |

### Question categories you should answer confidently

**Microservices**
- When to split vs merge services
- Sync vs async; saga choreography vs orchestration
- Circuit breaker vs retry vs timeout — when each hurts
- Database per service vs shared instance

**Kafka**
- Partition key choice for orders
- At-least-once + idempotent consumer
- DLQ and replay strategy
- Consumer lag triage

**Kubernetes**
- Liveness vs readiness vs startup probes (your 180s story)
- Why HPA shows `<unknown>` (metrics-server)
- Rolling update vs Recreate strategy
- ConfigMap vs Secret; Spring Boot 3 env binding

**Lead / system design**
- Design checkout for 10x traffic
- Payment provider outage — degradation plan
- Observability strategy for 8 services

---

## Hands-On Job Readiness Checklist

Use this before claiming “lead-ready on this stack”:

### Microservices
- [ ] Explain every pattern in `MICROSERVICES_PATTERNS.md` from code, not memory
- [ ] Demo gateway routing + circuit breaker fallback live
- [ ] Demo rate limit 429 with Postman Collection Runner
- [ ] Trace one request in Zipkin/Jaeger UI

### Kafka
- [ ] POST order → see event in topic via console consumer
- [ ] Payment consumer processes order event automatically
- [ ] Demonstrate one compensation path (payment fail → order cancelled)
- [ ] Explain idempotency key on consumer

### Kubernetes
- [ ] Deploy from CI pipeline to cluster without manual steps
- [ ] Read HPA status and explain scale decision
- [ ] Execute one runbook (service down) start to finish
- [ ] Show NetworkPolicy or PDB in cluster

### Leadership
- [ ] Present 3 ADRs in 10 minutes
- [ ] Walk through capacity report with bottleneck and fix
- [ ] 30-minute live demo without script failures

---

## What to Defer (Lead Judgment)

Not required in the lab project if you can **discuss trade-offs**:

| Topic | Why defer |
|-------|-----------|
| Full Istio service mesh | Gateway + Resilience4j sufficient for story; mesh is org-dependent |
| Multi-region active-active | Cost/complexity; design answer is enough |
| Custom Kafka exactly-once everywhere | Outbox + at-least-once is realistic |
| Separate RDS per service | Document as prod target; shared MySQL OK for lab |
| Event sourcing full model | CQRS partial + outbox is enough differentiator |

> **Lead signal:** Knowing what **not** to build is as important as what to build.

---

## Success Metrics

| Milestone | Target date | Done when |
|-----------|-------------|-----------|
| M1: Observable system | End Week 2 | Grafana dashboard + one trace in Zipkin |
| M2: Automated deploy | End Week 3 | CI green + smoke test on gateway health |
| M3: ADRs + runbooks | End Week 4 | 4 ADRs + 3 runbooks in `docs/` |
| M4: Kafka saga works | End Week 6 | Order → payment → invoice without manual REST between them |
| M5: Outbox live | End Week 7 | No orphan orders without events |
| M6: Load test report | End Week 10 | Documented RPS ceiling + bottleneck |
| M7: Lead demo | End Week 12 | 30-min demo + 5 resume bullets |

---

## Quick Reference — File Map for Roadmap Work

| Deliverable | Suggested location |
|-------------|-------------------|
| ADRs | `docs/adr/` |
| Runbooks | `docs/runbooks/` |
| SLO / capacity / chaos | `docs/` |
| Prometheus/Grafana/Zipkin | `k8s/monitoring/` |
| CI pipeline | `.github/workflows/deploy.yml` |
| Kustomize overlays | `k8s/overlays/dev`, `k8s/overlays/staging` |
| Kafka consumers | `{service}/src/main/java/.../consumer/` |
| Outbox | `order-service/.../outbox/` |
| Saga diagram | `docs/saga-flow.md` |

---

## Related Reading (external)

- [Microservices patterns — Chris Richardson](https://microservices.io/patterns/index.html)
- [Spring Cloud Gateway docs](https://docs.spring.io/spring-cloud-gateway/docs/current/reference/html/)
- [Resilience4j docs](https://resilience4j.readme.io/docs)
- [Kafka documentation — consumers & design](https://kafka.apache.org/documentation/)
- [Kubernetes docs — probes, HPA, NetworkPolicy](https://kubernetes.io/docs/home/)
- [Transactional Outbox pattern](https://microservices.io/patterns/data/transactional-outbox.html)

---

## Revision History

| Date | Change |
|------|--------|
| 2026-05-20 | Initial roadmap — lead-level 90-day plan aligned to e-commerce repo |

---

*This roadmap is a living document. Update milestone checkboxes and ADR index as you complete each phase.*
