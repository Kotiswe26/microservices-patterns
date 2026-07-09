# Database Connection Pool Sizing & HikariCP Tuning Guide

> **Audience:** Senior Java Developers + Enterprise Architects  
> **Stack context:** **JDK 17**, **Spring Boot 3.2.0**, HikariCP (default pool), MySQL 8 — **Kubernetes** and **standalone/local** deployments  
> **Project note:** Services in this repo (e.g. `user-service`) run on **Java 17** (`sourceCompatibility = '17'` in all `build.gradle` files) and currently use **HikariCP defaults** — no explicit pool tuning in `application.yml` yet.

| Runtime | This project |
|---------|--------------|
| **JDK** | 17 (LTS) — required minimum for Spring Boot 3.x |
| **HTTP model (business services)** | Spring MVC + embedded Tomcat — **platform threads** (blocking I/O) |
| **HTTP model (api-gateway)** | Spring WebFlux — reactive (no JDBC pool on gateway) |
| **Virtual threads (Project Loom)** | **Not used** — available as stable feature only from **JDK 21+**; do not size pools assuming virtual threads on JDK 17 |
| **DB access** | Spring Data JPA + HikariCP — blocking JDBC on Tomcat worker threads |

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [Factors That Drive Pool Size](#2-factors-that-drive-pool-size)
3. [Step-by-Step Sizing Approach](#3-step-by-step-sizing-approach)
4. [How HikariCP Works Internally](#4-how-hikaricp-works-internally)
5. [Metrics to Monitor in Production](#5-metrics-to-monitor-in-production)
6. [Configuration Properties Reference](#6-configuration-properties-reference)
7. [Industry Best Practices](#7-industry-best-practices)
8. [Kubernetes / OpenShift Multi-Instance Sizing](#8-kubernetes--openshift-multi-instance-sizing)
9. [Standalone / VM / Local MySQL Sizing](#9-standalone--vm--local-mysql-sizing)
10. [CPU Cores & Connection Pool Sizing](#10-cpu-cores--connection-pool-sizing)
11. [MySQL Server-Side Connection Configuration](#11-mysql-server-side-connection-configuration)
12. [Connection Pooler — ProxySQL & RDS Proxy](#12-connection-pooler--proxysql--rds-proxy)
13. [Senior Developer Perspective](#13-senior-developer-perspective)
14. [Enterprise Architect Perspective](#14-enterprise-architect-perspective)
15. [Real-World Examples & Calculations](#15-real-world-examples--calculations)
16. [Common Mistakes](#16-common-mistakes)
17. [Production Troubleshooting Playbook](#17-production-troubleshooting-playbook)
18. [Spring Boot Configuration Examples](#18-spring-boot-configuration-examples)

---

## 1. Executive Summary

| Role | One-line takeaway |
|------|-----------------|
| **Senior Developer** | Size the pool from **concurrent DB work**, not user count — measure, configure, load-test, iterate. |
| **Enterprise Architect** | Pool size is a **shared finite resource** across all JVMs/pods — `instances × maximumPoolSize` must stay below MySQL `max_connections` **and** DB CPU useful concurrency. |

> **Golden rule:** Too few connections → threads wait → latency and timeouts. Too many connections → DB CPU/lock contention → everyone slows down.

---

## 2. Factors That Drive Pool Size

### 2.1 Decision matrix

| Factor | What it tells you | How to use it |
|--------|-------------------|---------------|
| **Concurrent users** | Upper bound of *possible* load | **Weak signal alone** — 10,000 logged-in users ≠ 10,000 DB connections |
| **Transactions per second (TPS)** | Request rate hitting the service | Starting point for capacity planning |
| **Query execution time** | How long a connection is *held* | Longer queries → fewer connections serve same TPS |
| **Database capacity** | Hard ceiling (`max_connections`, CPU, IOPS) | **Hard constraint** — never exceed shared DB limit |
| **CPU cores (app + DB)** | Parallelism limit on app pods and DB server | **Ceiling check** — pool must match measurable concurrency, not `cores × threads` blindly |
| **Application workload** | Sync vs async, batch vs OLTP, read vs write | Defines *concurrency pattern* per request |

### 2.2 Concurrent users vs concurrent DB connections

```
┌─────────────────────────────────────────────────────────────────┐
│  1,000 concurrent users                                         │
│       ↓                                                         │
│  Only ~50–150 need a DB connection at the same instant          │
│  (most threads: waiting on HTTP, cache, Kafka, external API)    │
└─────────────────────────────────────────────────────────────────┘
```

**Why:** On **JDK 17**, each HTTP request runs on a **Tomcat platform thread** (default up to ~200 workers). That thread may:
- Hit Redis cache (no DB)
- Call another service via Feign (no DB during wait)
- Hold a DB connection only during the actual query/transaction window

> **TIP:** Track **active connections** and **threads awaiting connection** — not registered user count.

### 2.3 Query execution time impact

**Little's Law** (steady state):

```
Concurrency = Throughput × Response Time

Required connections ≈ TPS × average_connection_hold_time_seconds
```

| TPS | Avg hold time | Connections needed |
|-----|---------------|-------------------|
| 100 | 20 ms (0.02 s) | ~2 |
| 100 | 200 ms (0.2 s) | ~20 |
| 500 | 50 ms (0.05 s) | ~25 |
| 500 | 500 ms (0.5 s) | ~250 |

Add **20–30% headroom** for spikes, then cap by DB budget.

### 2.4 Database capacity

Check MySQL limits:

```sql
SHOW VARIABLES LIKE 'max_connections';
SHOW STATUS LIKE 'Threads_connected';
SHOW STATUS LIKE 'Max_used_connections';
```

**Reserve connections for:**
- Admin / backup / replication / monitoring (~10–15%)
- Other services sharing the same DB instance
- Connection storms during deploys (old + new pods briefly overlap)

### 2.5 Application workload characteristics

| Pattern | Pool implication |
|---------|------------------|
| **Read-heavy + cache (Redis)** | Smaller pool — cache absorbs most reads |
| **Write-heavy OLTP** | Moderate pool — short transactions |
| **Long reports / analytics** | Separate read replica + dedicated pool or batch service |
| **Async `@Async` / `CompletableFuture`** | On JDK 17, still backed by platform threads — count concurrent DB operations, not Tomcat max alone |
| **Batch jobs** | Separate deployment with its own pool budget |
| **Feign-heavy microservice** | Smaller DB pool — threads wait on network, not DB |

### 2.6 Deployment topology (where this guide applies)

| Topology | Connection math | This guide |
|----------|-----------------|------------|
| **Kubernetes** (this repo default) | `Σ (maximumPoolSize × pod_replicas)` per MySQL instance | Section 8 |
| **Standalone VM / bare metal** | `Σ (maximumPoolSize × app_instances)` — often 1 JVM per service | Section 9 |
| **Local dev** (Docker Compose / localhost) | Usually 1 instance per service, default pool 10 | Section 9 + Section 15 |
| **Managed DB** (RDS, Cloud SQL) | Provider `max_connections` + CPU class limits | Sections 9, 11, 12 |

> **TIP:** HikariCP settings are the same in all topologies — only **how many JVMs connect** changes.

---

## 3. Step-by-Step Sizing Approach

```mermaid
flowchart TD
    A["1. Baseline metrics\nTPS, p95 query time, pod count"] --> B["2. Estimate per-pod concurrency\nTPS × hold_time / replicas"]
    B --> C["3. Apply headroom\n× 1.2–1.5"]
    C --> D["4. Check DB budget\npods × maxPool ≤ DB limit"]
    D --> D2["4b. CPU ceiling check\napp pods + DB cores"]
    D2 --> E{"Within budget?"}
    E -- No --> F["Reduce per-pod pool\nor scale DB\nor add read replicas"]
    E -- Yes --> G["5. Load test\nramp to 2× expected peak"]
    G --> H["6. Monitor\npending threads, timeouts, DB CPU"]
    H --> I["7. Tune iteratively\nadjust one knob at a time"]
```

### Step 1 — Measure baseline (production or realistic staging)

Collect for **each service**:
- Request rate (RPS/TPS) at peak
- p50 / p95 / p99 **DB time** (not total HTTP time)
- Current pod replica count
- HikariCP: active, idle, pending, acquire time

### Step 2 — Estimate per-pod `maximumPoolSize`

```
connections_per_pod = (peak_TPS_for_service × avg_db_hold_seconds) / pod_count × safety_factor

safety_factor = 1.2 to 1.5
```

**Example:** `order-service` peak 300 TPS, avg hold 40 ms, 3 pods:

```
(300 × 0.04) / 3 × 1.3 = 12 × 1.3 ≈ 16 → round to 15–20
```

### Step 3 — Validate against database global budget

```
total_app_connections = Σ (maximumPoolSize × replicas) for ALL services on same DB

total_app_connections + admin_reserve ≤ max_connections × 0.85
```

### Step 3b — Validate against CPU (app + database)

**Application pod CPU (JDK 17 / Tomcat):**

```
Rough upper bound per JVM:
  max_useful_pool ≈ min(maximumPoolSize, tomcat_max_threads, practical_parallel_db_calls)

Practical parallel DB calls often ≈ (pod_CPU_cores × 2) to (pod_CPU_cores × 4)
  for OLTP — NOT a target pool size, only a sanity ceiling
```

| Pod CPU limit | Tomcat max | Sanity-check pool ceiling (OLTP) |
|---------------|------------|----------------------------------|
| 0.5 core | 200 | Unlikely to benefit from pool > 10–15 |
| 1 core | 200 | Often 10–20 sufficient |
| 2 cores | 200 | Often 15–30 if DB-bound |
| 4 cores | 200 | Measure — rarely need > 40 per JVM |

**Database server CPU (MySQL):**

HikariCP wiki / PostgreSQL community guidance for **OLTP on SSD**:

```
effective_db_connections ≈ (CPU_cores × 2) + effective_spindle_count
```

For **MySQL on NVMe/SSD**, treat `effective_spindle_count` as **0–1**:

| DB server CPU | Rule-of-thumb max *active* useful connections |
|-------------|-----------------------------------------------|
| 2 cores | ~4–8 |
| 4 cores | ~8–16 |
| 8 cores | ~16–32 |
| 16 cores | ~32–64 |

> **WARNING:** This is a **database throughput** guideline, not `maximumPoolSize` per app. If 8 services × 3 pods × pool 10 = 240 connections hit a 4-core MySQL, the DB will context-switch and lock-contend long before CPU is used well.

**Kubernetes CPU throttling:** If pod CPU limit is too low, queries run slower → connections held longer → pool exhaustion. Fix CPU limits or optimize SQL before raising pool.

### Step 4 — Load test

- Ramp: 50% → 100% → 150% of expected peak
- Watch for: `HikariPool - Connection is not available`, growing pending threads, MySQL `Threads_running` spike
- Fail criteria: p95 acquire time > 100 ms sustained, timeout errors, DB CPU > 80%

### Step 5 — Tune one property at a time

Change only **`maximumPoolSize`** first. Then `connectionTimeout`, then `maxLifetime`. Never change five knobs before measuring.

---

## 4. How HikariCP Works Internally

### 4.1 Architecture overview

```mermaid
flowchart LR
    subgraph app ["Application Threads"]
        T1["HTTP worker"]
        T2["HTTP worker"]
        T3["@Async worker"]
    end

    subgraph hikari ["HikariCP Pool"]
        HF["Housekeeping thread\n(every 30s)"]
        PQ["Pending queue\n(threads waiting)"]
        AP["Active connections"]
        IP["Idle connections"]
    end

    subgraph db ["MySQL"]
        MC["max_connections"]
    end

    T1 -->|"getConnection()"| PQ
    PQ --> AP
    AP --> db
    IP --> AP
    HF --> IP
    HF --> AP
```

### 4.2 Connection acquisition

1. Thread calls `DataSource.getConnection()`
2. HikariCP tries to hand an **idle** connection from the pool (fast path — microseconds)
3. If none idle and `active < maximumPoolSize` → creates new connection (slow — ms to seconds)
4. If pool full → thread enters **pending queue** until:
   - A connection is returned, **or**
   - `connectionTimeout` elapses → `SQLTransientConnectionException`

> **NOTE (JDK 17):** When the pool is exhausted, Tomcat worker threads **block** inside `HikariPool.getConnection()` until `connectionTimeout`. They do not spin. A high pending count means pool too small or queries too slow — and **blocked Tomcat threads cannot serve new HTTP requests**, so latency rises quickly.

### 4.3 Connection release

1. `connection.close()` returns connection to pool (not destroyed)
2. Connection state reset (auto-commit, isolation level)
3. Moved to idle list if under `maximumPoolSize`
4. If idle count > effective minimum → may be retired by housekeeping

**Critical:** Always use try-with-resources or `@Transactional` so connections return promptly:

```java
// Good — connection returned after query
try (Connection conn = dataSource.getConnection()) {
    // work
}

// Bad — connection held across external HTTP call
Connection conn = dataSource.getConnection();
feignClient.callOtherService(); // holds DB connection while waiting on network
runQuery(conn);
conn.close();
```

### 4.4 Pool management (housekeeping thread)

Every ~30 seconds HikariCP's **HouseKeeper**:
- Retires idle connections past `idleTimeout`
- Retires connections past `maxLifetime` (even if active cycle completes first)
- Sends keepalive probes if `keepaliveTime` configured
- Logs pool stats at DEBUG

### 4.5 Thread behavior summary

| Scenario | Behavior |
|----------|----------|
| Pool has idle conn | Immediate handoff |
| Pool at max, query running | New thread waits in queue |
| Wait > `connectionTimeout` | Exception thrown |
| Connection leak (not closed) | Pool shrinks until exhausted — leak detection logs after `leakDetectionThreshold` |
| Pod shutdown | `spring.lifecycle.timeout-per-shutdown-phase` + pool graceful shutdown |

---

## 5. Metrics to Monitor in Production

### 5.1 HikariCP metrics (Micrometer / Actuator)

Enable in Spring Boot:

```yaml
management:
  metrics:
    enable:
      hikaricp: true
  endpoints:
    web:
      exposure:
        include: health,metrics,prometheus
```

| Metric | Micrometer name (typical) | Healthy signal | Warning signal |
|--------|---------------------------|----------------|----------------|
| **Active connections** | `hikaricp.connections.active` | Stable under peak | Pegged at `maximumPoolSize` |
| **Idle connections** | `hikaricp.connections.idle` | Some idle at off-peak | Always 0 at peak (may be OK) |
| **Pending threads** | `hikaricp.connections.pending` | 0 or brief spikes | Sustained > 0 |
| **Acquire time** | `hikaricp.connections.acquire` (timer) | p95 < 10 ms | p95 > 50–100 ms |
| **Timeout count** | `hikaricp.connections.timeout` | 0 | Any sustained increase |
| **Pool utilization** | `active / maximumPoolSize` | 50–80% at peak | > 90% sustained |
| **Total connections** | `hikaricp.connections` | ≤ maximumPoolSize | — |
| **Creation time** | `hikaricp.connections.creation` | Low after warm-up | High during traffic (cold pool) |

### 5.2 Database-side metrics

| MySQL | Command / source |
|-------|------------------|
| Connected threads | `Threads_connected` |
| Running queries | `Threads_running` |
| Max ever used | `Max_used_connections` |
| Slow queries | slow query log, Performance Schema |
| Lock waits | `innodb_row_lock_waits` |

### 5.3 Alerting thresholds (starting points)

| Alert | Condition | Severity |
|-------|-----------|----------|
| Pool exhaustion | `pending > 0` for 2+ min | **Critical** |
| Timeouts | `connections.timeout` rate > 0 | **Critical** |
| High utilization | `active/maximumPoolSize > 0.9` for 5 min | **Warning** |
| Slow acquire | p95 acquire > 100 ms | **Warning** |
| DB near limit | `Threads_connected / max_connections > 0.85` | **Critical** |

### 5.4 Grafana dashboard panels (recommended)

1. Active vs Max pool (per service, per pod)
2. Pending threads (stacked by pod)
3. Connection acquire p50/p95/p99
4. Timeout counter rate
5. MySQL `Threads_connected` vs `max_connections`
6. Request RPS overlaid with pool active (correlation check)

---

## 6. Configuration Properties Reference

### 6.1 Property cheat sheet

| Property | Default (HikariCP) | Purpose | Typical production range |
|----------|-------------------|---------|--------------------------|
| **`maximumPoolSize`** | 10 | Max connections in pool | **5–20 per pod** for OLTP microservices |
| **`minimumIdle`** | = maximumPoolSize | Idle connections kept ready | **Same as max** (HikariCP recommendation) or lower for cost-saving |
| **`connectionTimeout`** | 30000 ms | Max wait for a connection | **2000–30000 ms** (fail fast vs wait) |
| **`idleTimeout`** | 600000 ms (10 min) | Retire idle connections | **300000–600000 ms** (only if minIdle < max) |
| **`maxLifetime`** | 1800000 ms (30 min) | Max age before retirement | **1200000–1800000 ms** (< DB/firewall timeout |
| **`keepaliveTime`** | 0 (disabled) | Probe idle connections | **120000 ms** (2 min) if network drops idle conns |
| **`validationTimeout`** | 5000 ms | Connection test timeout | 3000–5000 ms |
| **`leakDetectionThreshold`** | 0 (off) | Log if conn held too long | **60000 ms** in staging; off or high in prod |

### 6.2 Property interactions

```mermaid
flowchart TD
    MP["maximumPoolSize\n(hard ceiling)"]
    MI["minimumIdle\n(warm floor)"]
    CT["connectionTimeout\n(wait limit)"]
    IT["idleTimeout\n(retire idle)"]
    ML["maxLifetime\n(retire age)"]
    KA["keepaliveTime\n(probe idle)"]

    MP --> MI
    MI --> IT
    MP --> ML
    IT --> KA
    CT --> MP
```

> **WARNING:** Setting `minimumIdle` << `maximumPoolSize` saves memory but adds **connection creation latency** on traffic spikes. HikariCP authors recommend `minimumIdle = maximumPoolSize` for best performance.

### 6.3 Ideal values — context-dependent

| Environment | maximumPoolSize | connectionTimeout | maxLifetime | Notes |
|-------------|-----------------|-------------------|-------------|-------|
| **Local dev** | 5 | 30000 | default | Single developer |
| **Staging** | 10 | 10000 | 1800000 | Mirror prod ratio |
| **Prod microservice (light)** | 5–10 | 5000–10000 | 1500000 | Cache-heavy, few DB calls |
| **Prod microservice (heavy)** | 15–25 | 10000–20000 | 1500000 | Many writes per request |
| **Batch worker** | 3–5 | 30000 | 1800000 | Long transactions — separate deployment |

**There is no universal "ideal"** — only values validated by metrics for *your* service.

---

## 7. Industry Best Practices

### 7.1 Sizing

| Practice | Detail |
|----------|--------|
| **Start small** | Default 10 is often too high per pod in K8s — many teams use 5–15 |
| **One pool per service per DB** | Each microservice owns its pool to its schema/DB |
| **Never size pool = Tomcat thread pool** | On JDK 17, Tomcat default `max` ≈ 200 platform threads ≠ 200 DB connections — most threads wait on I/O without holding a JDBC connection |
| **Separate read/write pools** | Use read replicas for reporting — different pool config |
| **Budget globally** | Architect owns the `max_connections` allocation table |
| **Validate against DB CPU** | Total connections ≲ `(DB_cores × 2) + 1` on SSD unless load tests prove higher |
| **Validate against pod CPU** | Throttled pods increase hold time — fix CPU before raising pool |

### 7.2 Application code

| Practice | Detail |
|----------|--------|
| **Keep transactions short** | No external I/O inside `@Transactional` |
| **Use caching** | Redis reduces DB concurrency need |
| **Pagination** | Avoid loading large result sets holding connections |
| **Connection leak detection** | Enable in non-prod; fix leaks before prod |
| **Graceful shutdown** | K8s preStop + adequate termination grace period |

### 7.3 Operations

| Practice | Detail |
|----------|--------|
| **Load test before prod** | k6, Gatling, JMeter at 1.5× peak |
| **Canary deploys** | Watch pool metrics on new version |
| **Document pool budget** | Per-service max in runbook |
| **Rotate credentials + maxLifetime** | Align with infra connection limits |
| **Avoid pool per request anti-pattern** | Never create new `HikariDataSource` per request |

### 7.4 Anti-patterns

| Anti-pattern | Why it hurts |
|--------------|--------------|
| `maximumPoolSize = 100` "just in case" | Exhausts MySQL, increases lock contention |
| Same pool config copied to all 8 services | Each service has different DB usage |
| Ignoring pending threads | Silent latency growth before timeouts |
| `maxLifetime` > DB/network timeout | Stale connections, random failures |
| No monitoring | First alert is production outage |

---

## 8. Kubernetes / OpenShift Multi-Instance Sizing

### 8.1 The multiplication problem

```
Total connections = maximumPoolSize × replica_count × service_instances_on_same_DB
```

**Example — e-commorace-app style (7 services, separate DBs on one MySQL pod):**

Each service has its own database (`user_service`, `order_service`, …) but **one MySQL instance** with shared `max_connections` (default often **151**).

| Service | Replicas | Pool/pod | Total to MySQL |
|---------|----------|----------|----------------|
| user-service | 3 | 10 | 30 |
| order-service | 3 | 15 | 45 |
| payment-service | 2 | 10 | 20 |
| cart-service | 2 | 8 | 16 |
| inventory-service | 2 | 10 | 20 |
| invoice-service | 2 | 8 | 16 |
| delivery-service | 2 | 8 | 16 |
| auth-service | 1 | 5 | 5 |
| **Total** | | | **168** |

> **WARNING:** 168 > 151 default `max_connections` → **connection refused** under load.

**Fix options:**
1. Lower per-pod pools (e.g. 5–8 each)
2. Raise MySQL `max_connections` (with adequate RAM — ~1–2 MB per connection)
3. Split MySQL instances per domain
4. Use connection pooler (**ProxySQL**, **PgBouncer** for Postgres, **RDS Proxy** on AWS)

### 8.2 HPA interaction

When HPA scales pods up:

```
New total connections = maximumPoolSize × NEW_replica_count
```

**Architect rule:** Set HPA `maxReplicas` such that:

```
maximumPoolSize × maxReplicas × num_services ≤ DB_budget
```

Or use **dynamic pool sizing** via env var from ConfigMap (less common — prefer fixed conservative size).

### 8.3 Rolling deploys

During rollout, **old + new pods** both connect briefly:

```
Peak connections ≈ maximumPoolSize × (current + rolling) replicas
```

Plan **10–20% extra headroom** for deploy windows.

### 8.4 OpenShift / K8s checklist

| Item | Action |
|------|--------|
| Set pool via ConfigMap | `SPRING_DATASOURCE_HIKARI_MAXIMUM-POOL-SIZE` |
| Pod resource limits | CPU throttling increases query hold time → need more connections or faster DB |
| Liveness vs readiness | Don't kill pod mid-transaction — tune probe delays |
| `terminationGracePeriodSeconds` | ≥ 30s for in-flight requests to release connections |
| Init containers | Wait for DB ready before pool warm-up storm |
| Sidecars (Istio, logging) | Don't affect pool directly but add latency → longer holds |

### 8.5 Connection pooler overview

See [Section 12](#12-connection-pooler--proxysql--rds-proxy) for ProxySQL and RDS Proxy details.

**Benefit:** Many app connections → fewer real DB connections. Essential at scale.

---

## 9. Standalone / VM / Local MySQL Sizing

Use this section when **not** running on Kubernetes — single VM, Docker Compose, local MySQL, or one app server per service.

### 9.1 Connection math (non-K8s)

```
Total connections = Σ (maximumPoolSize × JVM_instances_per_service)
```

No pod replication — usually **one JVM per service** on a dev laptop or one VM per service in a small deployment.

**Example — local Docker Compose (this repo style):**

| Service | JVM instances | Suggested pool | Total to MySQL |
|---------|---------------|----------------|----------------|
| user-service | 1 | 5 | 5 |
| order-service | 1 | 8 | 8 |
| cart-service | 1 | 5 | 5 |
| payment-service | 1 | 5 | 5 |
| inventory-service | 1 | 5 | 5 |
| invoice-service | 1 | 5 | 5 |
| delivery-service | 1 | 5 | 5 |
| auth-service | 1 | 5 | 5 |
| **Total** | | | **43** |

Well within default MySQL `max_connections = 151`.

### 9.2 Standalone vs Kubernetes — key differences

| Topic | Standalone / local | Kubernetes |
|-------|-------------------|------------|
| Replica multiplication | Usually 1× | `pool × replicas × services` |
| Deploy overlap | Single instance swap | Old + new pods simultaneously |
| CPU | Physical cores or Docker `--cpus` | `resources.limits.cpu` — throttling affects hold time |
| Config | `application.yml` directly | ConfigMap / Secret env vars |
| MySQL | Local container or installed MySQL 8 | `k8s/mysql-deployment.yaml` shared instance |

### 9.3 Standalone best practices

| Practice | Detail |
|----------|--------|
| **Start with pool 5–10** per service on a laptop | Default HikariCP 10 is acceptable locally; lower if MySQL is constrained |
| **One MySQL instance** | Same global budget rule — sum all service pools |
| **Install MySQL `max_connections`** | Raise to 200–300 if running all 8 services locally with pool 10 each |
| **No pooler needed** at dev scale | ProxySQL optional above ~100 total connections or many replicas |
| **Match prod ratio in staging** | If prod uses pool 10 × 3 pods, staging VM can use pool 30 × 1 instance |

### 9.4 Single-server deployment diagram

```mermaid
flowchart LR
    subgraph vm ["Single VM or Docker Compose host"]
        US["user-service\npool=8"]
        OS["order-service\npool=10"]
        CS["cart-service\npool=6"]
    end
    MySQL[("MySQL 8\nmax_connections=200\n4 CPU cores")]
    US --> MySQL
    OS --> MySQL
    CS --> MySQL
```

**Sizing check:** Total pools 24 ≤ DB useful concurrency (~8–16 on 4 cores) — if all services peak together, **reduce per-service pool** or **add ProxySQL**.

---

## 10. CPU Cores & Connection Pool Sizing

CPU cores **must be considered** — but as a **capacity ceiling and validation**, not as `maximumPoolSize = number of cores`.

### 10.1 Two different CPU contexts

```mermaid
flowchart TB
    subgraph app ["Application pod / JVM — JDK 17"]
        TC["Tomcat threads\n~200 max"]
        PC["Pod CPU cores\n(e.g. 2 limits)"]
        HP["HikariCP pool\n(e.g. 10)"]
        TC --> HP
        PC -.->|"limits useful parallelism"| HP
    end

    subgraph db ["MySQL server"]
        DC["DB CPU cores\n(e.g. 4)"]
        MC["max_connections\n(e.g. 300)"]
        TR["Threads_running"]
        DC -.->|"limits useful concurrency"| TR
        MC --> TR
    end

    HP -->|"total across all pods"| TR
```

| Layer | What CPU limits | Pool implication |
|-------|-----------------|------------------|
| **App pod CPU** | How fast threads complete work | Throttling → longer hold time → need **more** connections or **better** SQL |
| **App pod CPU** | Parallel in-flight requests | Upper bound on simultaneous DB work — rarely equals Tomcat max |
| **DB server CPU** | How many queries run efficiently in parallel | Too many connections → context switching → **slower for everyone** |

### 10.2 App-side: CPU vs Tomcat vs HikariCP (JDK 17)

```
Do NOT set:  maximumPoolSize = Runtime.getRuntime().availableProcessors()
Do NOT set:  maximumPoolSize = server.tomcat.threads.max (200)

DO use:      Little's Law (TPS × hold_time) → then verify:

             maximumPoolSize ≤ measured_peak_active_connections + headroom
             maximumPoolSize ≤ sensible ceiling for pod CPU (often 10–30 for 1–2 cores)
```

**Example:** 2 CPU pod, order-service, peak 50 TPS, 60 ms hold:

```
Concurrency = 50 × 0.06 = 3 → pool 5–8 is enough
Setting pool = 50 because "2 cores × 25" would waste MySQL connections
```

### 10.3 DB-side: HikariCP / PG community formula

From [HikariCP pool sizing wiki](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing):

```
connections_optimal ≈ (core_count × 2) + effective_spindle_count
```

| Storage | `effective_spindle_count` |
|---------|---------------------------|
| HDD RAID | Number of spindles |
| NVMe / SSD | 0 or 1 |

**Apply to the database server**, then compare:

```
Σ (all app pools connecting to this MySQL instance)  ≤  connections_optimal × safety_factor

safety_factor = 1.0–1.5 for headroom
```

| MySQL server | Cores | SSD rule | Suggested total app connections cap |
|--------------|-------|----------|-------------------------------------|
| Dev laptop | 4 | (4×2)+1 = 9 | Keep total ≤ 15–20 |
| Small prod VM | 8 | (8×2)+1 = 17 | Keep total ≤ 25–40 |
| Prod RDS db.r6g.xlarge | 4 | ~9–17 useful | Cap apps; use RDS Proxy above this |

> **NOTE:** MySQL can accept 300 `max_connections` but **CPU may saturate** at far fewer *active* queries. Watch `Threads_running` and CPU — not just connection count.

### 10.4 K8s CPU limits ↔ pool interaction

| Symptom | CPU-related cause | Fix |
|---------|-------------------|-----|
| Pool pending rises under load | Pod CPU throttled | Increase CPU limit/request or optimize queries |
| Pool active low but slow API | DB CPU saturated | Reduce total connections; tune indexes |
| After lowering CPU limit | Timeouts increased | Lower pool won't help — restore CPU or optimize SQL |

**Recommended:** Set pod CPU **request** close to actual usage; pool size from metrics, not from CPU alone.

---

## 11. MySQL Server-Side Connection Configuration

HikariCP tuning is only half the story — MySQL must accept and efficiently serve connections.

### 11.1 Core MySQL variables

| Variable | Default (typical) | Purpose | Production guidance |
|----------|-------------------|---------|---------------------|
| **`max_connections`** | 151 | Hard connection cap | Raise with RAM; sum all app pools + 15% reserve |
| **`wait_timeout`** | 28800 s (8 h) | Closes idle client sessions | App `maxLifetime` must be **2–3 min lower** |
| **`interactive_timeout`** | 28800 s | Interactive clients | Align with `wait_timeout` |
| **`max_connect_errors`** | 100 | Blocks host after failures | Monitor after network blips |
| **`thread_cache_size`** | varies | Reuses handler threads | Increase modestly on high connect/disconnect |
| **`innodb_buffer_pool_size`** | 128M+ | Cache — affects query speed | 60–70% of dedicated DB RAM |
| **`table_open_cache`** | 4000 | Open table handles | Increase if many tables |

### 11.2 Memory per connection ( sizing `max_connections`)

```
MySQL memory ≈ innodb_buffer_pool
              + (max_connections × per-connection buffers)
              + OS cache

Per-connection overhead ≈ 1–4 MB (depends on buffers, temp tables)
```

| `max_connections` | Extra conn memory (approx) | Needs |
|-------------------|---------------------------|-------|
| 151 | 150–600 MB | Minimum dev |
| 300 | 300 MB–1.2 GB | Small prod multi-service |
| 500 | 500 MB–2 GB | Requires dedicated DB RAM planning |

**Check before raising:**

```sql
SHOW VARIABLES WHERE Variable_name IN (
  'max_connections', 'wait_timeout', 'interactive_timeout',
  'innodb_buffer_pool_size', 'thread_cache_size'
);
```

### 11.3 Align MySQL with HikariCP (critical)

| HikariCP property | MySQL alignment |
|-------------------|-----------------|
| `maxLifetime: 1500000` (25 min) | `< wait_timeout` (e.g. 30 min+) |
| `keepaliveTime: 120000` (2 min) | Prevents firewall dropping idle TCP before MySQL sees idle |
| `connectionTimeout: 10000` | App fails fast; unrelated to MySQL `connect_timeout` |
| Pool total across apps | `< max_connections × 0.85` |

**Recommended MySQL prod snippet** (DBA review required):

```ini
# my.cnf — example for dedicated 8 GB RAM MySQL VM serving e-commerce schemas
[mysqld]
max_connections         = 300
wait_timeout            = 1800          # 30 min — still above Hikari maxLifetime 25 min
interactive_timeout     = 1800
innodb_buffer_pool_size = 5G
thread_cache_size       = 64
max_connect_errors      = 1000
```

### 11.4 Monitoring queries (DBA)

```sql
-- Current vs max
SHOW STATUS LIKE 'Threads_%';
SHOW STATUS LIKE 'Max_used_connections';

-- Who uses connections
SELECT user, host, db, command, time, state
FROM information_schema.processlist
WHERE command != 'Sleep'
ORDER BY time DESC;

-- Connection errors
SHOW STATUS LIKE 'Connection_errors%';
SHOW STATUS LIKE 'Aborted_connects';
```

| Metric | Healthy | Action if bad |
|--------|---------|---------------|
| `Max_used_connections / max_connections` | < 85% | Raise cap or reduce app pools |
| `Threads_running` sustained | < CPU cores × 2 | Query tuning, fewer connections |
| `Aborted_connects` rising | Stable | Network, wrong credentials, pool misconfig |
| High `Sleep` count | Expected with pools | Normal if `maxLifetime`/`wait_timeout` aligned |

### 11.5 Core DB + app pool checklist

- [ ] Sum all service `maximumPoolSize × instances` ≤ `max_connections × 0.85`
- [ ] Total active workload ≤ `(DB_cores × 2) + 1` (SSD rule) unless load tests prove otherwise
- [ ] Hikari `maxLifetime` < MySQL `wait_timeout`
- [ ] Hikari `keepaliveTime` set if firewall/NAT between app and DB
- [ ] `innodb_buffer_pool_size` sized for DB RAM — faster queries → smaller pool needed
- [ ] Slow query log / Performance Schema enabled in prod

---

## 12. Connection Pooler — ProxySQL & RDS Proxy

When `Σ app pools` exceeds what MySQL CPU can serve efficiently, add a **pooler** between apps and DB.

### 12.1 When to introduce a pooler

| Signal | Action |
|--------|--------|
| Total app connections > `(DB_cores × 2) + 1` | Evaluate ProxySQL / RDS Proxy |
| Frequent `Too many connections` but low `Threads_running` | Pooler multiplexing helps |
| Many short-lived K8s pods scaling up/down | Pooler absorbs connection churn |
| RDS max connections reached | RDS Proxy + right-size instance |

### 12.2 ProxySQL (self-hosted / K8s)

```mermaid
flowchart LR
    subgraph apps ["Application tier"]
        A1["user-svc\npool 10 × 3 pods"]
        A2["order-svc\npool 10 × 3 pods"]
    end
    PX["ProxySQL\n:6033\nmultiplexing"]
    MY[("MySQL 8\nmax_connections=200")]

    A1 --> PX
    A2 --> PX
    PX --> MY
```

| Concept | Detail |
|---------|--------|
| **App connects to** | ProxySQL host:6033 — not MySQL directly |
| **App pool** | Can stay 10–20 per pod — ProxySQL multiplexes to fewer backend conns |
| **Backend pool** | ProxySQL `mysql_servers` + `max_connections` on MySQL side |
| **Query routing** | Read/write split optional (hostgroups) |
| **Failover** | ProxySQL detects backend down — apps see brief errors |

**Spring Boot change:**

```yaml
spring:
  datasource:
    url: jdbc:mysql://proxysql:6033/user_service?...
    hikari:
      maximum-pool-size: 10   # app-side pool unchanged or slightly lower
```

### 12.3 AWS RDS Proxy

| Feature | Benefit |
|---------|---------|
| Managed multiplexing | Fewer direct connections to RDS |
| IAM auth | Optional credential rotation without app restart |
| Failover | Absorbs Aurora failovers better than raw JDBC |
| Pinning | Long transactions / temp tables may **pin** connection — reduces multiplexing |

**Spring Boot:** point datasource to RDS Proxy endpoint instead of RDS cluster endpoint.

### 12.4 Pooler vs larger `max_connections`

| Approach | Pros | Cons |
|----------|------|------|
| Raise MySQL `max_connections` | Simple | More memory; DB CPU still bottleneck |
| ProxySQL / RDS Proxy | Efficient concurrency; connection churn | Extra infra; pinning edge cases |
| Lower app `maximumPoolSize` | No new component | May increase app-side pending |

> **Enterprise pattern:** K8s microservices at scale → **app HikariCP (small per pod) + pooler + right-sized MySQL CPU**.

---

## 13. Senior Developer Perspective

### JDK 17 specifics for this codebase

| Topic | Guidance |
|-------|----------|
| **Tomcat threads** | Default pool ~10–200 workers per pod — only a fraction hold JDBC connections at once |
| **`CompletableFuture` controllers** | Controllers return `CompletableFuture` but JPA/HikariCP calls are still **blocking** unless you use a dedicated executor — size pool from DB concurrency, not `ForkJoinPool` size |
| **Virtual threads** | Not on JDK 17 in this project — if you upgrade to **JDK 21+** and enable `spring.threads.virtual.enabled=true`, revisit pool sizing (many virtual threads can block on a small pool) |
| **Records / sealed classes** | JDK 17 language features do not change pool sizing |
| **Spring Boot 3.2 + Java 17** | Use `spring.datasource.hikari.*` properties; Micrometer metrics via Actuator as documented below |

### What you own day-to-day

1. **Measure** pool metrics in staging under realistic load
2. **Configure** `application.yml` / env vars for your service only
3. **Write code** that releases connections quickly (transaction boundaries)
4. **Debug** timeouts with thread dumps + HikariCP DEBUG logs
5. **Load test** your service in isolation before blaming the DB

### Practical workflow

```
1. Deploy with defaults + metrics enabled
2. Run load test → capture p95 acquire time and pending
3. If pending > 0 → increase maximumPoolSize by 25%
4. Re-test → if DB CPU spikes → decrease or optimize queries
5. Lock config in ConfigMap + document in service README
```

### Code smells that inflate pool need

```java
// SMELL: @Transactional wraps Feign call
@Transactional
public OrderDto createOrder(CreateOrderDto dto) {
    Order order = orderRepository.save(map(dto));
    inventoryClient.reserveStock(dto.getItems()); // holds DB conn during HTTP
    return mapper.toDto(order);
}

// BETTER: split transaction boundaries
public OrderDto createOrder(CreateOrderDto dto) {
    Order order = saveOrderInTransaction(dto);
    inventoryClient.reserveStock(dto.getItems()); // no DB conn held
    return mapper.toDto(order);
}
```

### Debugging commands

```bash
# Actuator metrics (port-forward to service)
curl -s http://localhost:8081/actuator/metrics/hikaricp.connections.active
curl -s http://localhost:8081/actuator/metrics/hikaricp.connections.pending
curl -s http://localhost:8081/actuator/metrics/hikaricp.connections.acquire

# Enable DEBUG temporarily
logging.level.com.zaxxer.hikari=DEBUG
```

---

## 14. Enterprise Architect Perspective

### What you own strategically

1. **Global connection budget** across all services and environments
2. **DB infrastructure sizing** (`max_connections`, RAM, CPU, IOPS)
3. **Standards** — approved defaults, max caps, monitoring requirements
4. **Multi-tenancy / shared DB governance**
5. **Disaster recovery** — pool behavior during failover

### Connection budget template

| Service | DB | Max pool/pod | Max replicas | Max total | Owner |
|---------|-----|-------------|--------------|-----------|-------|
| user-service | user_service | 8 | 5 | 40 | Team A |
| order-service | order_service | 12 | 8 | 96 | Team B |
| … | … | … | … | … | … |
| **Reserved (admin/monitor)** | — | — | — | 20 | DBA |
| **MySQL limit** | — | — | — | **500** | Infra |

### Architecture decisions

| Decision | Recommendation |
|----------|----------------|
| Pool per service vs shared | **Per service** — blast radius isolation |
| MVC/JDBC (JDK 17) vs WebFlux/R2DBC | Business services here use **blocking JPA** on JDK 17 — size HikariCP for concurrent JDBC work; `api-gateway` (WebFlux) has no HikariCP pool |
| Read replica routing | Separate datasource + smaller write pool |
| Serverless (scale to zero) | Cold start + pool warm-up — use min replicas > 0 for DB-heavy services |
| Multi-region | Pool per region; avoid cross-region DB connections |

### Governance policies (example)

```yaml
# Enterprise standard — enforced via ConfigMap / policy
spring:
  datasource:
    hikari:
      maximum-pool-size: ${DB_POOL_MAX:10}   # cap enforced by platform team
      minimum-idle: ${DB_POOL_MIN:10}
      connection-timeout: 10000
      max-lifetime: 1500000
      keepalive-time: 120000
      pool-name: ${spring.application.name}-pool
```

---

## 15. Real-World Examples & Calculations

### Example A — Light read service (`inventory-service` with Redis cache)

| Input | Value |
|-------|-------|
| Peak RPS | 200 |
| Cache hit ratio | 85% |
| DB calls per request | 0.15 |
| Peak DB TPS | 30 |
| Avg hold time | 15 ms |
| Pods | 2 |

```
Concurrency = 30 × 0.015 = 0.45 → round up to 2–3 + headroom → maximumPoolSize = 5
```

### Example B — Write-heavy service (`order-service`)

| Input | Value |
|-------|-------|
| Peak TPS | 80 |
| Avg hold time | 80 ms (multiple inserts) |
| Pods | 3 |

```
(80 × 0.08) / 3 × 1.3 = 6.4 × 1.3 ≈ 8.3 → maximumPoolSize = 10–12
```

### Example C — This e-commerce platform (starting recommendation)

Current state: **no explicit HikariCP config** → default `maximumPoolSize = 10` per service.

**Suggested starting point** (single MySQL, ~151 max_connections, moderate traffic):

| Service | Suggested max pool/pod | Replicas (example) | Subtotal |
|---------|------------------------|--------------------|----------|
| user-service | 8 | 2 | 16 |
| cart-service | 6 | 2 | 12 |
| order-service | 10 | 2 | 20 |
| payment-service | 8 | 2 | 16 |
| invoice-service | 6 | 2 | 12 |
| inventory-service | 8 | 2 | 16 |
| delivery-service | 6 | 2 | 12 |
| auth-service | 5 | 1 | 5 |
| **Total** | | | **109** |

Leaves ~42 connections for admin, monitoring, deploy overlap — within 151 limit.

> **TIP:** Raise MySQL `max_connections` to **300** in production K8s if you scale replicas beyond 2–3 per service — and validate **DB CPU** (Section 10–11), not connection count alone.

### Example D — Standalone / local Docker Compose (8 services, 1 JVM each)

| Input | Value |
|-------|-------|
| MySQL on laptop | 4 CPU cores, SSD |
| DB useful concurrency (SSD rule) | (4 × 2) + 1 ≈ **9** |
| All services pool 5 each | Total **40** connections |

**Verdict:** 40 connections fit `max_connections=151` but **exceed CPU-efficient concurrency (~9)** if all services hit DB at once — use **pool 3–5**, cache aggressively, or accept dev-only behavior. For local dev, total 40 is usually fine; for load testing locally, watch MySQL CPU.

---

## 16. Common Mistakes

| # | Mistake | Symptom | Fix |
|---|---------|---------|-----|
| 1 | Pool = Tomcat max threads (200 on JDK 17) | DB overload | Decouple; size from DB concurrency, not `server.tomcat.threads.max` |
| 2 | Ignoring K8s replica multiplication | Random `Too many connections` | Global budget table |
| 3 | `maximumPoolSize = 50` everywhere | High DB CPU, lock waits | Right-size per service |
| 4 | Long `@Transactional` scopes | Pool exhaustion under load | Shorten transactions |
| 5 | `maxLifetime` > firewall timeout | Intermittent comm errors | Set maxLifetime 2–3 min below network timeout |
| 6 | No metrics / alerts | Sudden outage | Prometheus + pending alert |
| 7 | Load test on empty cache | Undersized prod pool | Warm cache or test cold + hot paths |
| 8 | Leak detection off in staging | Hidden leaks reach prod | Enable 60s threshold in staging |
| 9 | Scaling HPA without DB check | New pods exhaust DB | Cap replicas or add pooler |
| 10 | Copying Netflix's pool size | Wrong for your scale | Measure your workload |
| 11 | `maximumPoolSize = CPU cores` on app | Misleading sizing | Use TPS × hold time; CPU is a ceiling only |
| 12 | Ignoring DB CPU — only raising `max_connections` | High conn count, slow queries | Cap total pools ≈ `(DB_cores × 2) + 1` on SSD; add pooler |
| 13 | Sizing K8s prod pools using local single-JVM dev | Prod exhausts MySQL on scale-out | Apply replica multiplication (Section 8) |

---

## 17. Production Troubleshooting Playbook

```mermaid
flowchart TD
    S["Symptom detected"] --> Q1{"Connection timeout\nerrors?"}
    Q1 -- Yes --> A1["Check pending threads\n↑ maximumPoolSize\nor ↓ query time"]
    Q1 -- No --> Q2{"Too many connections\non MySQL?"}
    Q2 -- Yes --> A2["↓ pool per pod\nor ↑ max_connections\nor add ProxySQL"]
    Q2 -- No --> Q3{"Slow API\nhigh acquire time?"}
    Q3 -- Yes --> A3["Pool saturated\nor DB slow\nCheck Threads_running"]
    Q3 -- No --> Q4{"Intermittent\nconnection errors?"}
    Q4 -- Yes --> A4["Check maxLifetime\nkeepaliveTime\nnetwork/firewall"]
```

### Symptom → diagnosis → action

| Symptom | Likely cause | Action |
|---------|--------------|--------|
| `Connection is not available, request timed out after 30000ms` | Pool exhausted | ↑ pool or ↓ hold time; check pending metric |
| `Too many connections` (MySQL error 1040) | Global limit exceeded | ↓ pools; ↑ `max_connections`; pooler |
| p95 latency up, pending = 0 | Slow queries, not pool size | EXPLAIN, indexes, query tuning |
| p95 latency up, pending > 0 | Undersized pool | ↑ `maximumPoolSize` 25% |
| Errors after ~30 min idle | Stale connections | Set `keepaliveTime: 120000` |
| Errors only after deploy | Rolling overlap | Temporary; reduce pools or stagger deploy |
| Pool active always at max | Normal at peak OR undersized | Compare with throughput growth |
| `Connection leak detection` logs | Code not closing conn | Fix try-with-resources / `@Transactional` |
| Slow after lowering K8s CPU limit | CPU throttling → longer holds | Restore CPU request or tune SQL before ↑ pool |
| High `Threads_connected`, low `Threads_running` | Too many idle pooled conns | Lower app pools or add ProxySQL multiplexing |

### Thread dump clue

Look for threads blocked on:

```
at com.zaxxer.hikari.pool.HikariPool.getConnection
```

Count blocked threads ≈ minimum additional connections needed (upper bound).

---

## 18. Spring Boot Configuration Examples

### 18.1 Recommended production template

```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL}
    username: ${SPRING_DATASOURCE_USERNAME}
    password: ${SPRING_DATASOURCE_PASSWORD}
    hikari:
      pool-name: ${spring.application.name}-hikari
      maximum-pool-size: ${DB_POOL_MAX:10}
      minimum-idle: ${DB_POOL_MIN:10}
      connection-timeout: ${DB_CONN_TIMEOUT:10000}      # 10s — fail before client timeout
      idle-timeout: ${DB_IDLE_TIMEOUT:600000}           # 10 min (only matters if minIdle < max)
      max-lifetime: ${DB_MAX_LIFETIME:1500000}          # 25 min — below MySQL wait_timeout
      keepalive-time: ${DB_KEEPALIVE:120000}            # 2 min — prevents silent drops
      validation-timeout: 5000
      leak-detection-threshold: ${DB_LEAK_THRESHOLD:0}  # 60000 in staging, 0 in prod

management:
  metrics:
    enable:
      hikaricp: true
  endpoint:
    health:
      show-details: when_authorized
  health:
    db:
      enabled: true
```

### 18.2 Kubernetes ConfigMap pattern

```yaml
# k8s/configmap.yaml (example)
data:
  DB_POOL_MAX: "10"
  DB_POOL_MIN: "10"
  DB_CONN_TIMEOUT: "10000"
  DB_MAX_LIFETIME: "1500000"
  DB_KEEPALIVE: "120000"
```

### 18.3 Programmatic override (use sparingly)

```java
@Configuration
public class DataSourceConfig {
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource dataSource(DataSourceProperties properties) {
        HikariDataSource ds = properties.initializeDataSourceBuilder()
            .type(HikariDataSource.class)
            .build();
        ds.setPoolName("order-service-hikari");
        return ds;
    }
}
```

### 18.4 Align with MySQL server

```sql
-- Ensure app maxLifetime < wait_timeout
SHOW VARIABLES LIKE 'wait_timeout';        -- e.g. 28800 (8h) default
SHOW VARIABLES LIKE 'max_connections';       -- e.g. 151 default — raise in prod

-- Recommended MySQL prod settings (DBA-owned)
SET GLOBAL max_connections = 300;
-- wait_timeout can stay high if maxLifetime retires connections first
```

---

## Quick Reference Card

```
┌──────────────────────────────────────────────────────────────────┐
│  SIZING FORMULA (primary)                                        │
│  per_instance_pool ≈ (TPS × hold_seconds / replicas) × 1.3       │
│                                                                  │
│  GLOBAL CHECK                                                    │
│  Σ(pool × JVM_instances) + reserve < max_connections × 0.85      │
│                                                                  │
│  CPU CEILING CHECK                                               │
│  DB (SSD): total_active ≲ (DB_cores × 2) + 1                     │
│  App pod: pool rarely needs to exceed ~10–30 per 1–2 CPU cores   │
│                                                                  │
│  TOPOLOGY                                                        │
│  K8s → Section 8  |  Standalone/local → Section 9                │
│  MySQL server vars → Section 11  |  Pooler → Section 12        │
│                                                                  │
│  WATCH                                                           │
│  pending > 0  |  timeouts  |  active/max > 0.9  |  acquire p95  │
│  DB Threads_running  |  MySQL CPU  |  pod CPU throttling         │
│                                                                  │
│  HIKARICP + JDK 17                                               │
│  maxLifetime < wait_timeout  |  keepaliveTime  |  metrics on     │
│  Tomcat platform threads — NOT virtual threads                   │
└──────────────────────────────────────────────────────────────────┘
```

---

## Related reading

| Resource | Link / location |
|----------|-----------------|
| HikariCP pool sizing wiki | https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing |
| Spring Boot datasource config | https://docs.spring.io/spring-boot/docs/current/reference/html/data.html |
| This project's services | `*/src/main/resources/application.yml` |
| Observability plan | [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](../OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) |

---

*Document version: 1.2 — June 2026. Aligned to **JDK 17**, **Spring Boot 3.2.0**, **K8s + standalone MySQL**, CPU-aware sizing, and MySQL server-side tuning. Validate all values with load tests.*
