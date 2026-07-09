# Kubernetes Capacity Planning & Autoscaling Guide

> **Audience:** Senior Java Developers, DevOps Engineers, Enterprise Architects  
> **Stack context:** **JDK 17**, **Spring Boot 3.2**, **Kubernetes** (namespace `e-commerce`), **MySQL 8**, **Apache Kafka**, **Redis**, **Zipkin**  
> **Project note:** This guide is tailored to **e-commorace-app** — 10 Gradle microservices (9 deployed in K8s today), shared infra, and manifests in [`k8s/`](../k8s/).

| Runtime | This project today |
|---------|-------------------|
| **JDK** | 17 (LTS) — Spring Boot 3.x minimum |
| **HTTP model (business services)** | Spring MVC + Tomcat — **blocking I/O** |
| **HTTP model (api-gateway)** | Spring WebFlux — reactive, no JDBC pool |
| **Default replicas** | `1` per Deployment (Minikube-friendly) |
| **HPA** | 8 services — `minReplicas: 1`, `maxReplicas: 5`, CPU 70% / memory 80% |
| **Per-pod resources** | Request `512Mi` / `250m` — Limit `1Gi` / `500m` |
| **DB pool** | HikariCP defaults (~10 connections/pod) — not tuned yet |

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [Service Inventory — What Scales and What Does Not](#2-service-inventory--what-scales-and-what-does-not)
3. [Baseline Capacity — Pods, CPU, Memory (JDK 17)](#3-baseline-capacity--pods-cpu-memory-jdk-17)
4. [JVM Memory Overhead — The Container Math](#4-jvm-memory-overhead--the-container-math)
5. [Autoscaling Criteria — HPA Metrics Decision Tree](#5-autoscaling-criteria--hpa-metrics-decision-tree)
6. [Kafka-Aware Scaling — Lag vs CPU](#6-kafka-aware-scaling--lag-vs-cpu)
7. [Downstream Bottlenecks — MySQL Connection Budget](#7-downstream-bottlenecks--mysql-connection-budget)
8. [Load Testing Methodology — Finding the Sweet Spot](#8-load-testing-methodology--finding-the-sweet-spot)
9. [Production Checklist](#9-production-checklist)
10. [Quick Reference — Commands & Formulas](#10-quick-reference--commands--formulas)
11. [Related Docs in This Repo](#11-related-docs-in-this-repo)

---

## 1. Executive Summary

| Role | One-line takeaway |
|------|-------------------|
| **Senior Developer** | Start with **1 pod + measured resources**, load-test, then raise replicas — never guess pool size or JVM heap from user count alone. |
| **DevOps Engineer** | HPA on **CPU + memory** for HTTP services; add **Kafka consumer lag** only for consumer-heavy workloads. Cap `maxReplicas` by **MySQL connection budget**. |
| **Enterprise Architect** | Autoscaling is a **system design** problem: more pods multiply DB connections, Kafka partitions, and Redis load — scale the **bottleneck layer** first. |

> **Golden rule:** The sweet spot is where **p95 latency is stable**, **error rate < 1%**, and **downstream resources (MySQL, Kafka, Redis) are not saturated** — not where CPU hits 100%.

```mermaid
flowchart LR
    subgraph inputs [Inputs]
        LT[Load test TPS]
        LAT[p95 latency target]
        ERR[Error budget]
    end

    subgraph sizing [Sizing]
        POD[Pods per service]
        CPU[CPU request/limit]
        MEM[Memory request/limit]
        POOL[HikariCP max pool]
    end

    subgraph guard [Guardrails]
        HPA[HPA maxReplicas]
        DB[MySQL max_connections]
        KAFKA[Kafka partitions]
    end

    LT --> POD
    LAT --> POD
    POD --> CPU
    POD --> MEM
    POD --> POOL
    POOL --> DB
    POD --> HPA
    HPA --> DB
    POD --> KAFKA
```

---

## 2. Service Inventory — What Scales and What Does Not

### 2.1 Application microservices

| Service | Port | K8s | HPA | Traffic type | Scale metric priority |
|---------|------|-----|-----|--------------|----------------------|
| **api-gateway** | 8080 | ✅ | ✅ | HTTP (reactive) | CPU → memory |
| **user-service** | 8081 | ✅ | ✅ | HTTP + Kafka producer | CPU → memory |
| **cart-service** | 8082 | ✅ | ✅ | HTTP + Kafka producer | CPU → memory |
| **order-service** | 8083 | ✅ | ✅ | HTTP + Kafka prod/consume | CPU → **lag** (consume) |
| **payment-service** | 8084 | ✅ | ✅ | HTTP + Kafka prod/consume | CPU → **lag** (consume) |
| **invoice-service** | 8085 | ✅ | ✅ | HTTP + Kafka prod/consume | CPU → **lag** (consume) |
| **inventory-service** | 8086 | ✅ | ✅ | HTTP + Kafka prod/consume | CPU → **lag** (consume) |
| **delivery-service** | 8087 | ✅ | ✅ | HTTP + Kafka prod/consume | CPU → **lag** (consume) |
| **notification-service** | 8088 | ✅ | ❌ | **Kafka consumer only** | **Lag first** → CPU |
| **auth-service** | 8090 | ✅ | ✅ | HTTP (OAuth/JWT) | CPU — in Compose + K8s manifest |

### 2.2 Infrastructure — scale cautiously

| Workload | Port | Default replicas | Scale with HPA? | Notes |
|----------|------|------------------|-----------------|-------|
| **mysql** | 3306 | 1 | ❌ **Never auto-scale pods** | Vertical scale (CPU/RAM/disk) or add read replicas |
| **redis** | 6379 | 1 | ❌ | Cluster/replica for HA before app HPA maxes out |
| **kafka** | 9092 | 1 | ❌ | Scale **partitions** + brokers, not app pods alone |
| **zookeeper** | 2181 | 1 | ❌ | Tied to Kafka topology |
| **zipkin** | 9411 | 1 | Optional | Observability — low priority |

### 2.3 Status legend

| Symbol | Meaning |
|--------|---------|
| 🟢 | Safe default for production baseline |
| 🟡 | Works in dev/Minikube — revisit before prod |
| 🔴 | Do not scale this way in production |
| 📊 | Requires load test to validate |
| 🔗 | Depends on another bottleneck |

---

## 3. Baseline Capacity — Pods, CPU, Memory (JDK 17)

### 3.1 How many pods to start with?

| Environment | Recommended starting replicas | Why |
|-------------|------------------------------|-----|
| **Local / Minikube** (this repo) | `1` per service | Memory-constrained; matches [`k8s/*-deployment.yaml`](../k8s/) |
| **Staging** | `2` per critical HTTP service | Rolling updates + failure tolerance |
| **Production (initial)** | `2–3` gateway + hot-path services | order, payment, inventory, cart |
| **Production (after load test)** | Derived from TPS formula (Section 8) | Data-driven, not guessed |

> **TIP:** Do **not** start production at `replicas: 1` for stateless HTTP services — you lose rolling deploy safety and blast-radius isolation.

### 3.2 Per-pod CPU — requests and limits

**Industry starting point for Spring Boot 3 / JDK 17 OLTP microservice:**

| Setting | Dev/Minikube (today) | Staging | Production |
|---------|---------------------|---------|------------|
| **CPU request** | `250m` | `500m` | `500m–1000m` |
| **CPU limit** | `500m` | `1000m` | `1000m–2000m` |
| **Ratio limit/request** | 2× | 2× | 2× (avoid >4× — causes throttle jitter) |

**Why request matters more than limit:**

- Kubernetes schedules on **requests**, not limits.
- If CPU **limit** is too low, the JVM and Tomcat threads run slower → longer DB hold times → pool exhaustion (see [`DATABASE_CONNECTION_POOL_GUIDE.md`](DATABASE_CONNECTION_POOL_GUIDE.md)).

**Tomcat thread sanity check (blocking services):**

```
Effective request parallelism ≈ min(Tomcat max threads, HikariCP pool size, CPU cores × 2–4)
```

With `server.tomcat.threads.max` default **200** but pod CPU `500m` (0.5 core), real useful parallelism is closer to **1–2 concurrent CPU-bound requests** — size CPU up before raising thread pools.

### 3.3 Per-pod memory — requests and limits

| Layer | Typical share of container limit |
|-------|----------------------------------|
| **JVM heap** (`-Xmx`) | 50–65% |
| **Metaspace** | 128–256 MiB (JDK 17) |
| **Thread stacks** | ~1 MiB × thread count |
| **Direct buffers / Netty** (gateway) | 64–128 MiB |
| **Native / GC overhead** | 15–25% headroom |

**Recommended container memory (Spring Boot JAR, moderate traffic):**

| Profile | Memory request | Memory limit | Suggested `-Xmx` |
|---------|---------------|--------------|------------------|
| **Light** (notification, invoice) | `512Mi` | `768Mi–1Gi` | `384m` |
| **Standard** (user, cart, delivery) | `512Mi` | `1Gi` | `512m` |
| **Heavy** (order, payment, inventory) | `768Mi` | `1.5Gi` | `768m` |
| **Gateway** (WebFlux) | `512Mi` | `1Gi` | `512m` (less heap than MVC) |

> **WARNING:** Never set `-Xmx` equal to the container memory limit. Kubernetes **OOMKills** the pod when **RSS** (heap + non-heap + native) exceeds the cgroup limit — not when heap alone exceeds `-Xmx`.

### 3.4 JVM flags for containers (JDK 17)

```bash
# Preferred for Kubernetes — JVM respects cgroup memory limit
-XX:+UseContainerSupport
-XX:MaxRAMPercentage=75.0
-XX:InitialRAMPercentage=50.0

# GC — G1 is default on JDK 17; good for Spring Boot services
-XX:+UseG1GC
```

| Approach | When to use |
|----------|-------------|
| **`MaxRAMPercentage=75`** 🟢 | Default recommendation — adapts if you change container limit |
| **Explicit `-Xmx512m`** 🟡 | When you need identical heap across envs and fixed limits |
| **No JVM flags** 🔴 | JVM may size heap from **node** memory, not pod limit — OOM risk |

---

## 4. JVM Memory Overhead — The Container Math

### 4.1 Worked example (matches this repo's `user-service`)

**Container limit:** `1Gi` (1024 MiB)

| Component | Estimated size |
|-----------|----------------|
| Heap (`MaxRAMPercentage=75` of 1024) | ~768 MiB |
| Metaspace | ~150 MiB |
| Code cache + GC + natives | ~100 MiB |
| **Total RSS (approx)** | **~1018 MiB** |

> **WARNING:** With `512Mi` request and `1Gi` limit, **`MaxRAMPercentage=75` is too aggressive** — the pod can OOM under spike. For `1Gi` limit, use **`MaxRAMPercentage=50–60`** or explicit `-Xmx512m`.

### 4.2 Memory sizing formula

```
container_memory_limit ≥ heap + metaspace + (thread_count × 1MB) + direct_memory + 256MB_safety

# Practical shortcut for Spring Boot MVC:
container_memory_limit ≈ -Xmx × 1.4   (minimum)
container_memory_limit ≈ -Xmx × 1.6   (recommended for production headroom)
```

### 4.3 When to raise memory vs pods

| Symptom | Scale **pods** (HPA) | Raise **per-pod memory** |
|---------|---------------------|--------------------------|
| CPU throttling, GC time low | ✅ | |
| Frequent Full GC, heap > 85% | | ✅ |
| OOMKilled (`Exit 137`) | | ✅ (or fix leak) |
| p95 latency up, CPU moderate, pool waiting | ✅ (if DB budget allows) | |
| Kafka consumer lag, low CPU | ✅ (consumer pods) | |

---

## 5. Autoscaling Criteria — HPA Metrics Decision Tree

### 5.1 What this repo uses today

From [`k8s/hpa.yaml`](../k8s/hpa.yaml):

```yaml
minReplicas: 1
maxReplicas: 5
metrics:
  - type: Resource
    resource:
      name: cpu
      target:
        type: Utilization
        averageUtilization: 70
  - type: Resource
    resource:
      name: memory
      target:
        type: Utilization
        averageUtilization: 80
```

| Setting | Assessment |
|---------|------------|
| `minReplicas: 1` | 🟡 OK for Minikube; 🟢 use `2` in production |
| `maxReplicas: 5` | 🟢 Good starting cap until DB budget validated |
| CPU 70% | 🟢 Industry-standard for Java CPU-bound phases |
| Memory 80% | 🟡 Aggressive for JVM — prefer **70%** or custom JVM heap metric |
| **notification-service excluded** | 🟡 Add lag-based HPA when Kafka metrics adapter is installed |

### 5.2 Decision tree — which metric for which service?

```mermaid
flowchart TD
    START[Service to scale?] --> Q1{Primarily HTTP API?}
    Q1 -->|Yes| CPU[CPU utilization HPA]
    Q1 -->|No| Q2{Kafka consumer only?}
    Q2 -->|Yes| LAG[Consumer lag HPA]
    Q2 -->|No| BOTH[CPU + lag composite]

    CPU --> MEM{Memory stable?}
    MEM -->|GC spikes| JVM[Add JVM heap custom metric]
    MEM -->|RSS grows with load| CPU

    BOTH --> CAP[Cap maxReplicas by DB pool budget]
    LAG --> CAP
    CPU --> CAP
```

### 5.3 Metric selection matrix

| Service category | Primary HPA metric | Secondary metric | Do **not** use alone |
|------------------|-------------------|------------------|----------------------|
| **Gateway, user, cart** | CPU 60–70% | Memory 70% | Kafka lag (not a consumer) |
| **order, payment, inventory** | CPU 60–70% | Kafka consumer lag | Memory only (GC noise) |
| **notification-service** | **Consumer lag** | CPU 70% | CPU only — lag can grow while CPU is idle |
| **auth-service** | CPU 60% | Memory 70% | Scale-to-zero 🔴 |
| **mysql, redis, kafka** | Manual / vertical | — | CPU HPA on StatefulWorkloads 🔴 |

### 5.4 HPA prerequisites

| Requirement | Status in Minikube | Production |
|-------------|-------------------|------------|
| **metrics-server** | Required | Required |
| **Prometheus Adapter** (custom/lag metrics) | Optional | Recommended for Kafka lag |
| **VPA** (vertical pod autoscaling) | Optional | Useful for right-sizing requests |
| **PDB** (min available) | Not configured | 🟢 Add before `minReplicas: 2` |

> **TIP:** HPA reacts to **average** utilization across pods. One hot pod + three idle pods may **not** trigger scale-up — use Prometheus recording rules for p95 latency alerts alongside HPA.

---

## 6. Kafka-Aware Scaling — Lag vs CPU

### 6.1 Kafka roles in this repo

| Pattern | Services |
|---------|----------|
| **Producer only** | user-service, cart-service |
| **Producer + consumer** | order, payment, invoice, inventory, delivery |
| **Consumer only** (no gateway route) | notification-service |

**Consumer groups (examples):**

| Service | Topics consumed | `groupId` |
|---------|----------------|-----------|
| payment-service | `order-events` | `payment-service-group` |
| order-service | `payment-events`, `delivery-events` | `order-service-group` |
| inventory-service | `payment-events` | `inventory-service-group` |
| notification-service | all event topics | per-listener groups |

### 6.2 When CPU/memory HPA is enough

🟢 **Use CPU + memory only when:**

- Consumer processing is **fast** (< 50 ms per message)
- **Partition count ≥ max expected consumer pods** (1 active consumer per partition per group)
- Consumer lag stays **flat** under load test

### 6.3 When to add Kafka consumer lag HPA

🟢 **Add lag-based scaling when:**

- Lag grows while CPU stays **below 40%** (I/O wait, external calls)
- Burst traffic (order/payment spikes) creates **minutes-long backlog**
- `notification-service` email/SMS simulation is slow

**Custom metric example (Prometheus Adapter):**

```yaml
# Conceptual — requires Prometheus + kafka_exporter or Burrow
metrics:
  - type: Pods
    pods:
      metric:
        name: kafka_consumer_group_lag
      target:
        type: AverageValue
        averageValue: "1000"   # scale up if avg lag per pod > 1000 messages
```

### 6.4 Kafka scaling rules (architect view)

| Rule | Detail |
|------|--------|
| **Partitions first** | Max useful consumer pods per group ≤ **partition count** |
| **Do not outscale partitions** | 10 pods on 3 partitions → 7 pods idle |
| **Producer throughput** | Scale brokers / disk IOPS before infinite app pods |
| **Idempotent consumers** | Required before scaling consumers past 1 (this repo uses Spring Kafka — verify idempotency per handler) |

```mermaid
flowchart LR
    PROD[order-service pods] -->|produce| K[Kafka topic order-events]
    K --> P1[Partition 0]
    K --> P2[Partition 1]
    K --> P3[Partition 2]
    P1 --> C1[payment consumer pod A]
    P2 --> C2[payment consumer pod B]
    P3 --> C3[payment consumer pod C]
```

> **WARNING:** Scaling **payment-service** pods without increasing **order-events** partitions only helps the **HTTP** side — the **consumer** side will not go faster past partition count.

---

## 7. Downstream Bottlenecks — MySQL Connection Budget

### 7.1 The multiplication problem

Every new pod opens its own HikariCP pool:

```
Total MySQL connections = Σ (maximumPoolSize × replicas) across all services on same MySQL instance
```

**This repo:** 8+ databases on **one MySQL pod** (default `max_connections` ≈ **151**).

### 7.2 Connection budget table (HikariCP default ≈ 10)

| Service | maxReplicas (HPA) | Pool/pod | Max connections |
|---------|-------------------|----------|-----------------|
| user-service | 5 | 10 | 50 |
| cart-service | 5 | 10 | 50 |
| order-service | 5 | 10 | 50 |
| payment-service | 5 | 10 | 50 |
| invoice-service | 5 | 10 | 50 |
| inventory-service | 5 | 10 | 50 |
| delivery-service | 5 | 10 | 50 |
| notification-service | 1 (no HPA) | 10 | 10 |
| api-gateway | 5 | 0 (no JDBC) | 0 |
| **Worst-case total** | | | **360** 🔴 |

> **WARNING:** 360 ≫ 151 — HPA **maxReplicas: 5** with default pools **will exhaust MySQL** if all services scale simultaneously. This is the #1 hidden failure mode of microservice autoscaling.

### 7.3 Architect guardrail formula

```
maximumPoolSize × HPA_maxReplicas × DB_using_services ≤ MySQL_max_connections × 0.75

# Solve for maxReplicas (pool=10, 8 DB services, max_connections=151):
HPA_maxReplicas ≤ (151 × 0.75) / (10 × 8) ≈ 1.4  →  maxReplicas = 1–2 without tuning
```

**Fix options (pick one or combine):**

| # | Action | Effort | Impact |
|---|--------|--------|--------|
| 1 | Lower `maximumPoolSize` to **5** per pod | Low | Doubles safe replica headroom |
| 2 | Raise MySQL `max_connections` to **300** + RAM | Medium | Buys time — still watch DB CPU |
| 3 | Cap HPA `maxReplicas` to **2–3** until pools tuned | Low | Immediate safety |
| 4 | **ProxySQL** / RDS Proxy connection multiplexing | High | Enterprise-grade |
| 5 | Split MySQL by domain (orders DB, catalog DB) | High | True isolation |

### 7.4 Rolling deploy headroom

During deploys, **old + new pods** overlap briefly:

```
Peak connections ≈ maximumPoolSize × replicas × (1 + surge_unavailable_factor)
# Plan 10–20% extra headroom
```

### 7.5 Per-service pool recommendations (starting point)

| Service | Pool/pod (prod start) | HPA maxReplicas (safe on 151 conn) |
|---------|----------------------|-------------------------------------|
| order-service | 8 | 3 |
| payment-service | 8 | 3 |
| inventory-service | 6 | 3 |
| user-service | 5 | 3 |
| cart-service | 5 | 3 |
| invoice-service | 5 | 2 |
| delivery-service | 5 | 2 |
| notification-service | 5 | 2 |

> **TIP:** Full tuning walkthrough: [`DATABASE_CONNECTION_POOL_GUIDE.md`](DATABASE_CONNECTION_POOL_GUIDE.md) — Sections 8–11.

---

## 8. Load Testing Methodology — Finding the Sweet Spot

### 8.1 Objective

Find the smallest pod count + resource shape where:

| KPI | Target (starting SLA) |
|-----|----------------------|
| **p95 latency** | < 500 ms reads, < 1 s writes |
| **Error rate** | < 1% (excluding intentional 4xx) |
| **MySQL connections** | < 75% of `max_connections` |
| **Kafka consumer lag** | < 30 s steady-state |
| **CPU (per pod)** | 60–75% at peak — room for HPA burst |

### 8.2 Step-by-step methodology

```mermaid
flowchart TD
    S1[1 Baseline 1 pod per service] --> S2[2 Smoke test 10 VUs]
    S2 --> S3[3 Ramp 50 to 200 to 500 VUs]
    S3 --> S4[4 Record TPS p95 errors pool lag]
    S4 --> S5{SLA met?}
    S5 -->|No| S6{Bottleneck?}
    S6 -->|CPU| S7[Raise CPU limit or add pod]
    S6 -->|DB connections| S8[Lower pool or scale MySQL]
    S6 -->|Kafka lag| S9[Add partitions or consumer pods]
    S6 -->|Memory/GC| S10[Raise heap or fix leak]
    S7 --> S3
    S8 --> S3
    S9 --> S3
    S10 --> S3
    S5 -->|Yes| S11[11 Set HPA target 70% of peak CPU]
    S11 --> S12[12 Validate maxReplicas against DB budget]
```

### 8.3 TPS → pods formula (HTTP services)

```
required_pods = ceil( (peak_TPS × avg_response_time_seconds) / requests_per_pod_per_second_capacity )

# Example — order-service:
# peak_TPS = 100, avg_response = 0.08s → concurrent work ≈ 8
# one pod at 500m CPU sustains ~25 TPS measured
# required_pods = ceil(100 / 25) = 4
```

> **NOTE:** `requests_per_pod_per_second_capacity` is **never** theoretical — measure it in k6/JMeter for **your** endpoints.

### 8.4 Test scenarios (from this repo)

Use flows from [`LOAD_TESTING_GUIDE.md`](../LOAD_TESTING_GUIDE.md):

| Scenario | Weight | Primary services stressed |
|----------|--------|--------------------------|
| User registration | 20% | user-service |
| Shopping cart | 30% | cart, inventory |
| Order + payment + invoice | 30% | order, payment, invoice, inventory |
| Delivery tracking | 20% | delivery, order |

**Tool recommendation:** k6 for CI-friendly runs; JMeter for complex GUI scenarios.

### 8.5 What to watch during tests

| Signal | Command / source |
|--------|------------------|
| Pod CPU/memory | `kubectl top pods -n e-commerce` |
| HPA events | `kubectl describe hpa -n e-commerce` |
| HikariCP active connections | `/actuator/prometheus` — `hikaricp_connections_active` |
| Kafka lag | `kafka-consumer-groups.sh --describe` or kafka_exporter |
| Gateway 5xx / circuit breaker | Gateway logs + [`FallbackController`](../api-gateway/src/main/java/com/key/gateway/controller/FallbackController.java) |
| MySQL threads | `SHOW STATUS LIKE 'Threads_connected'` |

### 8.6 Sweet spot worked example (Minikube → staging)

| Stage | Gateway | order | payment | inventory | MySQL conn | Result |
|-------|---------|-------|---------|-----------|------------|--------|
| Baseline | 1 | 1 | 1 | 1 | ~40 | p95 800 ms at 50 VUs |
| +CPU 500m→1000m | 1 | 1 | 1 | 1 | ~40 | p95 400 ms |
| +replicas 2 | 2 | 2 | 2 | 2 | ~80 | p95 220 ms at 200 VUs |
| +pool tune 10→5 | 2 | 2 | 2 | 2 | ~40 | headroom for HPA |
| HPA max 3 | auto | auto | auto | auto | < 120 | 🟢 staging-ready |

---

## 9. Production Checklist

### 9.1 Before enabling HPA in production

- [ ] **metrics-server** installed and `kubectl top nodes` works
- [ ] **Resource requests/limits** set on every container (Java needs memory limit)
- [ ] **JVM container flags** configured (`UseContainerSupport`, `MaxRAMPercentage`)
- [ ] **HikariCP `maximumPoolSize`** set explicitly per service (not default 10)
- [ ] **`HPA maxReplicas` validated** against MySQL connection budget
- [ ] **Kafka topic partitions** ≥ max consumer pods per group
- [ ] **PDB** `minAvailable: 1` (or `maxUnavailable: 1`) on critical deployments
- [ ] **Readiness gates** — startup probes already in manifests (120–180 s for Java)
- [ ] **Load test report** archived with pod count, TPS, p95, connection peak
- [ ] **notification-service** included in lag monitoring (no HPA in repo yet)

### 9.2 What NOT to do

| Anti-pattern | Risk |
|--------------|------|
| HPA `minReplicas: 0` on DB-heavy Java services | Cold start + pool warm-up storms 🔴 |
| Scale pods without partition plan | Paying for idle consumers 🔴 |
| `maxReplicas: 10` with pool 10 on shared MySQL | Connection refused cascade 🔴 |
| Memory HPA at 90% on JVM | GC thrash → flapping replicas 🔴 |
| Ignoring rolling deploy overlap | Brief connection spike outages 🟡 |

---

## 10. Quick Reference — Commands & Formulas

### 10.1 Formulas

```
# MySQL connection budget
safe_connections = MySQL_max_connections × 0.75
pods_per_service ≤ safe_connections / (maximumPoolSize × num_db_services)

# Container memory
container_limit ≥ -Xmx × 1.6

# HTTP pods (measured)
required_pods = ceil(peak_TPS / measured_TPS_per_pod)

# Kafka consumers
max_useful_consumer_pods = topic_partition_count
```

### 10.2 Useful commands

```powershell
# Pod resource usage
kubectl top pods -n e-commerce

# HPA status
kubectl get hpa -n e-commerce
kubectl describe hpa order-service-hpa -n e-commerce

# Manual scale (load test only — not production policy)
kubectl scale deployment order-service --replicas=3 -n e-commerce

# Watch consumer lag (inside kafka pod)
kubectl exec -it deploy/kafka -n e-commerce -- kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group payment-service-group

# MySQL connections
kubectl exec -it deploy/mysql -n e-commerce -- mysql -uroot -proot \
  -e "SHOW STATUS LIKE 'Threads_connected'; SHOW VARIABLES LIKE 'max_connections';"
```

### 10.3 Recommended production starting point (after load test)

| Resource | Value |
|----------|-------|
| Replicas (baseline) | 2 for gateway, order, payment, inventory, cart |
| HPA min / max | 2 / 4 (not 1 / 5) |
| CPU request / limit | 500m / 1000m |
| Memory request / limit | 768Mi / 1536Mi |
| `MaxRAMPercentage` | 55–60 |
| HikariCP `maximumPoolSize` | 5–8 (per service) |
| HPA CPU target | 65–70% |
| Kafka lag alert | > 5000 messages for 5 min |

---

## 11. Related Docs in This Repo

| Document | What it covers |
|----------|----------------|
| [`DATABASE_CONNECTION_POOL_GUIDE.md`](DATABASE_CONNECTION_POOL_GUIDE.md) | HikariCP sizing, `max_connections`, HPA interaction |
| [`LOAD_TESTING_GUIDE.md`](../LOAD_TESTING_GUIDE.md) | k6/JMeter scenarios, 1000-user methodology |
| [`SCALING_TO_1000_USERS.md`](../SCALING_TO_1000_USERS.md) | Capacity targets, rate limits, replica recommendations |
| [`k8s/hpa.yaml`](../k8s/hpa.yaml) | Current HPA manifests |
| [`k8s/*-deployment.yaml`](../k8s/) | Resource requests/limits, probes |
| [`docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md`](CI_CD_JENKINS_KUBERNETES_GUIDE.md) | Rolling deploy, PDB, production gates |
| [`Debug_patterns.md`](../Debug_patterns.md) | Circuit breaker testing (scale-to-zero for chaos only) |
| [`docs/ARCHITECTURE_OVERVIEW.md`](ARCHITECTURE_OVERVIEW.md) | Service map, Kafka flow |

---

> **Final takeaway:** Autoscaling Java microservices is not "add HPA and forget." Start with **measured baselines**, cap replicas by **MySQL math**, use **CPU HPA for HTTP** and **lag HPA for Kafka-heavy consumers**, and prove the shape with **load tests** before production. The sweet spot is the **lowest pod count** that meets SLA **without saturating MySQL, Kafka, or Redis**.
