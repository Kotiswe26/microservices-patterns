# Production Capacity Blueprint — 1,000 TPS Sustained / 1,500 TPS Peak

> **Audience:** Senior Java Developers, Platform Engineers, Enterprise Architects  
> **Target SLA:** **1,000 TPS sustained**, **1,500 TPS burst** (5–15 min), p95 < 500 ms, error rate < 0.1%  
> **Stack:** **JDK 17**, **Spring Boot 3.x**, **Tomcat**, **HikariCP** (Oracle UCP notes included), **Kubernetes (EKS/GKE)**, **MySQL 8 InnoDB**, **Apache Kafka**  
> **Scope:** 7 core business microservices + api-gateway — mapped to **e-commorace-app** service names and Kafka topics

| Blueprint parameter | Value |
|---------------------|-------|
| **Sustained load** | 1,000 TPS (end-to-end via gateway) |
| **Peak burst** | 1,500 TPS |
| **Avg API latency (I/O-bound)** | 50 ms (design assumption) |
| **Headroom factor** | 1.25× on pod counts (covers burst without HPA) |
| **Target pod CPU utilization** | 65–70% at sustained load |
| **Autoscaling stance** | **minReplicas = baseline** handles 1,500 TPS; HPA is burst insurance only |

---

## Table of Contents

1. [Executive Summary & Architecture](#1-executive-summary--architecture)
2. [Compute Sizing & Pod Math](#2-compute-sizing--pod-math)
3. [Kafka Partitioning & Consumer Tuning](#3-kafka-partitioning--consumer-tuning)
4. [Database Connection Pool Architecture](#4-database-connection-pool-architecture)
5. [JVM 17 Tailored Tuning](#5-jvm-17-tailored-tuning)
6. [Full Production Configuration Blueprint](#6-full-production-configuration-blueprint)
7. [Validation & Load Test Acceptance Criteria](#7-validation--load-test-acceptance-criteria)
8. [Related Docs](#8-related-docs)

---

## 1. Executive Summary & Architecture

### 1.1 One-page answer

| Area | Production recommendation |
|------|-------------------------|
| **Pod baseline (no HPA reliance)** | Gateway **4**, order **3**, payment **3**, inventory **3**, user **2**, cart **2**, delivery **2** = **19 app pods** |
| **CPU per pod** | Request **1000m**, limit **2000m** (write-heavy); gateway **1000m/1500m** |
| **Memory per pod** | Request **1Gi**, limit **2Gi**; `-XX:MaxRAMPercentage=55` |
| **Kafka partitions** | **12** per hot topic (`order-events`, `payment-events`); **6** for secondary topics |
| **HikariCP pool/pod** | **8** (write-heavy), **6** (read-heavy), **5** (light) — not 10+ blindly |
| **MySQL `max_connections`** | **500** (dedicated RDS/Cloud SQL, 8 vCPU, 32 GiB RAM minimum) |
| **JVM GC** | **G1GC** (JDK 17 default) + tuned `MaxGCPauseMillis` + `MaxRAMPercentage=55` |

### 1.2 Traffic model (1,000 TPS gateway aggregate)

Assumes a realistic e-commerce mix (aligned with [`LOAD_TESTING_GUIDE.md`](../LOAD_TESTING_GUIDE.md)):

| Service | Role | Sustained TPS @ 1k | Peak TPS @ 1.5k | Workload profile |
|---------|------|-------------------|-----------------|------------------|
| **api-gateway** | Edge routing | 1,000 | 1,500 | Reactive I/O |
| **user-service** | Registration/profile | 150 | 225 | Read-heavy |
| **cart-service** | Cart CRUD | 200 | 300 | Read/write |
| **inventory-service** | Stock/catalog | 250 | 375 | Read/write-heavy |
| **order-service** | Order creation | 150 | 225 | **Write-heavy** |
| **payment-service** | Payments | 120 | 180 | **External I/O** (~80–120 ms) |
| **invoice-service** | Invoicing | 80 | 120 | Write + Kafka |
| **delivery-service** | Shipments | 50 | 75 | Read-heavy |

> **NOTE:** Kafka async events add **~30–40% more DB/CPU work** off the HTTP path (payment → invoice → delivery chain). Size consumers and partitions for **event throughput**, not HTTP TPS alone.

### 1.3 End-to-end flow

```mermaid
flowchart LR
    CLIENT[Clients 1000 to 1500 TPS] --> GW[api-gateway]
    GW --> US[user-service]
    GW --> CS[cart-service]
    GW --> INV[inventory-service]
    GW --> OS[order-service]
    GW --> PS[payment-service]
    GW --> IS[invoice-service]
    GW --> DS[delivery-service]

    OS -->|order-events| K1[Kafka 12 partitions]
    K1 --> PS
    PS -->|payment-events| K2[Kafka 12 partitions]
    K2 --> IS
    K2 --> DS
    K2 --> OS
    K2 --> INV

    US & CS & OS & PS & IS & INV & DS --> MY[(MySQL max_connections 500)]
```

### 1.4 Status legend

| Symbol | Meaning |
|--------|---------|
| 🟢 | Production-ready recommendation |
| 🟡 | Validate with load test before cutover |
| 🔴 | Anti-pattern — do not use at 1k TPS |
| 📊 | Requires measurement to finalize |

---

## 2. Compute Sizing & Pod Math

### 2.1 Core formulas (I/O-bound, 50 ms average latency)

#### Little's Law — system concurrency

```
L = λ × W

L  = average in-flight requests (concurrency)
λ  = throughput (TPS)
W  = average response time (seconds)
```

**At 1,000 TPS, 50 ms latency:**

```
L = 1000 × 0.050 = 50 concurrent requests (gateway-wide average)
```

**At 1,500 TPS peak:**

```
L = 1500 × 0.050 = 75 concurrent requests
```

#### Per-pod sustainable TPS (DB-bound — the real limiter)

For Tomcat + JDBC services, the pool is usually the ceiling:

```
TPS_per_pod = (pool_size × utilization_target) / avg_hold_time_seconds

# Example: pool=8, utilization=0.70, hold_time=50ms
TPS_per_pod = (8 × 0.70) / 0.050 = 112 TPS per pod
```

#### Required baseline pods (no HPA reliance)

```
minReplicas = ceil(peak_service_TPS / TPS_per_pod) × headroom_factor

headroom_factor = 1.25   # covers 1,500 TPS peak without autoscaling
```

#### Payment-service variant (external I/O, ~100 ms hold time)

```
TPS_per_pod = (8 × 0.70) / 0.100 = 56 TPS per pod
minReplicas = ceil(180 / 56) × 1.25 = ceil(3.2) × 1.25 → 4 → round to 3 with tuning
```

#### Gateway (no JDBC — CPU/network bound)

```
TPS_per_pod ≈ (cpu_cores × 800) to (cpu_cores × 1200)  # reactive, I/O-bound, measured

# With 1 vCPU, conservative 600 TPS/pod:
minReplicas = ceil(1500 / 600) × 1.25 = 4 pods
```

### 2.2 Worked pod table — minReplicas baseline

| Service | Peak TPS | Hold time | Pool | TPS/pod | Raw pods | ×1.25 headroom | **minReplicas** |
|---------|----------|-----------|------|---------|----------|----------------|-----------------|
| **api-gateway** | 1,500 | 50 ms | N/A | 600 | 2.5 | 3.1 | **4** 🟢 |
| **inventory-service** | 375 | 50 ms | 8 | 112 | 3.3 | 4.2 | **3** 🟢 |
| **cart-service** | 300 | 50 ms | 6 | 84 | 3.6 | 4.5 | **2** 🟡 → **3** recommended |
| **user-service** | 225 | 50 ms | 5 | 70 | 3.2 | 4.0 | **2** 🟢 |
| **order-service** | 225 | 50 ms | 8 | 112 | 2.0 | 2.5 | **3** 🟢 |
| **payment-service** | 180 | 100 ms | 8 | 56 | 3.2 | 4.0 | **3** 🟢 |
| **invoice-service** | 120 | 50 ms | 6 | 84 | 1.4 | 1.8 | **2** 🟢 |
| **delivery-service** | 75 | 50 ms | 5 | 70 | 1.1 | 1.4 | **2** 🟢 |

**Total baseline app pods: 21** (19 if cart stays at 2 — load-test cart first)

> **TIP:** Set `minReplicas` to these values. Set `maxReplicas` to **1.5–2× minReplicas** so HPA only engages during abnormal spikes or node loss — not during normal 1,500 TPS peaks.

### 2.3 CPU requests and limits per pod

#### Formula

```
cpu_request = measured_cpu_cores_at_sustained_TPS × 1.2
cpu_limit   = cpu_request × 2.0        # max 2× for Java — avoid 4× throttle jitter
```

#### Production values by service tier

| Tier | Services | CPU request | CPU limit | Rationale |
|------|----------|-------------|-----------|-----------|
| **Tier A — Gateway** | api-gateway | `1000m` | `1500m` | Reactive Netty — less CPU per TPS but needs burst for TLS/JSON |
| **Tier B — Write-heavy** | order, payment, inventory | `1000m` | `2000m` | JDBC + Kafka producer + validation |
| **Tier C — Standard** | user, cart, invoice, delivery | `750m` | `1500m` | Moderate JDBC + cache hits |

**Tomcat thread guidance (JDK 17 / blocking):**

```yaml
server:
  tomcat:
    threads:
      max: 100          # not default 200 — match pool_size × 10–15
      min-spare: 20
    accept-count: 50
    max-connections: 200
```

```
Rule: tomcat.max ≈ 10 × maximumPoolSize (not 200 with pool 8)
```

### 2.4 Memory requests and limits per pod

#### Formula

```
container_limit = heap_target × 1.6 + 256Mi_safety
heap_target     = container_limit × (MaxRAMPercentage / 100)

# Production shortcut:
memory_request = 1Gi
memory_limit   = 2Gi
MaxRAMPercentage = 55   → heap ≈ 1126 MiB
```

| Service tier | Memory request | Memory limit | `-XX:MaxRAMPercentage` |
|--------------|---------------|--------------|------------------------|
| Gateway | `768Mi` | `1536Mi` | `50` |
| Write-heavy | `1Gi` | `2Gi` | `55` |
| Standard | `768Mi` | `1536Mi` | `55` |

> **WARNING:** At 1,000 TPS, **never** set `MaxRAMPercentage=75` on a `2Gi` limit — non-heap (metaspace, threads, direct buffers) will OOMKill the pod under GC pressure.

### 2.5 Kubernetes Deployment snippet (order-service example)

```yaml
spec:
  replicas: 3   # minReplicas baseline
  template:
    spec:
      containers:
        - name: order-service
          resources:
            requests:
              cpu: "1000m"
              memory: "1Gi"
            limits:
              cpu: "2000m"
              memory: "2Gi"
          env:
            - name: JAVA_TOOL_OPTIONS
              value: >-
                -XX:+UseContainerSupport
                -XX:MaxRAMPercentage=55
                -XX:InitialRAMPercentage=40
                -XX:+UseG1GC
                -XX:MaxGCPauseMillis=100
                -XX:+ParallelRefProcEnabled
```

---

## 3. Kafka Partitioning & Consumer Tuning

### 3.1 Throughput model

```
partition_throughput = 1 / consumer_processing_time_seconds   (messages/sec per partition)

required_partitions = ceil(peak_event_TPS / partition_throughput) × safety_factor
safety_factor = 1.5   # lag buffer + rebalancing headroom
```

### 3.2 Event rates at 1,500 TPS HTTP peak

Not every HTTP call emits Kafka events. Checkout-heavy flow estimate:

| Topic | Producers | Peak event TPS | Consumer groups |
|-------|-----------|----------------|-----------------|
| **order-events** | order-service | ~180 | payment-service, notification |
| **payment-events** | payment-service | ~180 | order, invoice, delivery, inventory, notification |
| **invoice-events** | invoice-service | ~120 | notification |
| **delivery-events** | delivery-service | ~75 | order, notification |
| **inventory-events** | inventory-service | ~100 | notification |
| **user-events** / **cart-events** | user, cart | ~200 | notification |

### 3.3 Partition allocation — production blueprint

Assume **consumer processing time = 20 ms** (DB write + ack):

```
partition_throughput = 1 / 0.020 = 50 msg/s per partition
```

**Hot topics (`order-events`, `payment-events`):**

```
partitions = ceil(180 / 50) × 1.5 = ceil(3.6) × 1.5 = 6 × 1.5 = 9 → provision 12 🟢
```

| Topic | Peak TPS | Partitions | Replication factor | Retention |
|-------|----------|------------|-------------------|-----------|
| **order-events** | 180 | **12** 🟢 | 3 | 7 days |
| **payment-events** | 180 | **12** 🟢 | 3 | 7 days |
| **invoice-events** | 120 | **6** 🟢 | 3 | 7 days |
| **delivery-events** | 75 | **6** 🟢 | 3 | 7 days |
| **inventory-events** | 100 | **6** 🟢 | 3 | 3 days |
| **user-events** | 120 | **6** 🟢 | 3 | 3 days |
| **cart-events** | 80 | **6** 🟢 | 3 | 1 day |

**Kafka cluster (EKS/GKE):**

| Component | Production size |
|-----------|----------------|
| Brokers | **3** (min), **5** at 1.5k burst 🟡 |
| Broker CPU | 4 vCPU each |
| Broker disk | 500 GiB SSD, 3000 IOPS |
| `num.io.threads` | 8 |
| `num.network.threads` | 6 |

```bash
# Create hot topic with 12 partitions, RF=3
kafka-topics.sh --create \
  --bootstrap-server kafka:9092 \
  --topic order-events \
  --partitions 12 \
  --replication-factor 3 \
  --config retention.ms=604800000
```

### 3.4 Consumer pod count vs partitions

```
max_effective_consumer_pods_per_group = partition_count

# payment-service-group on order-events (12 partitions):
payment consumer pods ≤ 12
```

**Recommended consumer concurrency (Spring Kafka):**

```yaml
# payment-service — 3 pods, 4 threads each = 12 consumers (matches 12 partitions)
spring:
  kafka:
    listener:
      concurrency: 4
      ack-mode: record
    consumer:
      max-poll-records: 500
      fetch-min-size: 65536          # 64 KB — batch fetches
      fetch-max-wait: 100ms
      max-poll-interval-ms: 300000   # 5 min — must exceed batch processing time
      session-timeout-ms: 30000
      heartbeat-interval-ms: 10000
      enable-auto-commit: false
```

### 3.5 Consumer property tuning guide

| Property | Low throughput 🔴 | **1k TPS production** 🟢 | Too aggressive 🟡 |
|----------|-------------------|--------------------------|-------------------|
| `max.poll.records` | 50 | **200–500** | 1000+ (blows `max.poll.interval.ms`) |
| `fetch.min.bytes` | 1 | **65536 (64 KB)** | 1 MB (latency spikes) |
| `fetch.max.wait.ms` | 500 | **100** | 10 (CPU spin) |
| `max.partition.fetch.bytes` | 1 MB | **4 MB** | 16 MB |
| `listener.concurrency` | 1 | **partitions / pods** | > partitions (idle threads) |

#### `max.poll.records` safety check

```
max_poll_records ≤ (max_poll_interval_ms / processing_time_ms_per_record) × 0.8

# 300,000 ms interval, 20 ms/record:
max_poll_records ≤ (300000 / 20) × 0.8 = 12,000 theoretical → cap at 500 for memory safety
```

### 3.6 Lag SLA at 1,000 TPS

| Metric | Target |
|--------|--------|
| **Consumer lag (hot topics)** | < 1,000 messages steady-state |
| **Consumer lag (burst)** | < 5,000 messages, recover < 60 s |
| **Rebalance time** | < 10 s (`cooperative-sticky` assignor) |

```yaml
spring:
  kafka:
    consumer:
      partition-assignment-strategy: org.apache.kafka.clients.consumer.CooperativeStickyAssignor
```

---

## 4. Database Connection Pool Architecture

### 4.1 The master formula

```
Total_connections = Σ (maximumPoolSize_i × pod_replicas_i)   for all services on same MySQL instance

Safe_budget = MySQL_max_connections × 0.75 - admin_reserve
admin_reserve = 20   # replication, monitoring, backups
```

**Constraint:**

```
Σ (pool_i × pods_i) ≤ Safe_budget
```

### 4.2 Blueprint — 7 services at minReplicas baseline

| Service | minReplicas | maximumPoolSize | Subtotal connections |
|---------|-------------|-----------------|---------------------|
| user-service | 2 | 5 | 10 |
| cart-service | 3 | 6 | 18 |
| inventory-service | 3 | 8 | 24 |
| order-service | 3 | 8 | 24 |
| payment-service | 3 | 8 | 24 |
| invoice-service | 2 | 6 | 12 |
| delivery-service | 2 | 5 | 10 |
| **Application total** | **18 pods** | | **122** |
| MySQL admin/replication | — | — | 20 |
| Rolling deploy surge (+25%) | — | — | 31 |
| **Peak requirement** | | | **~173** |

🟢 **Set `max_connections = 500`** — provides 3× headroom for HPA scale to ~2× baseline and read replicas.

### 4.3 MySQL server sizing (RDS / Cloud SQL / self-managed)

| Parameter | Dev (today) | **1k TPS production** 🟢 |
|-----------|-------------|---------------------------|
| **vCPU** | 1 | **8** |
| **RAM** | 1 GiB | **32 GiB** |
| **`max_connections`** | 151 | **500** |
| **`innodb_buffer_pool_size`** | default | **24G** (75% RAM) |
| **`innodb_log_file_size`** | default | **2G** |
| **`innodb_flush_log_at_trx_commit`** | 1 | **1** (durability) |
| **Read replicas** | 0 | **2** (inventory + user reads) 🟡 |

```ini
# my.cnf production excerpt
[mysqld]
max_connections         = 500
innodb_buffer_pool_size = 24G
innodb_buffer_pool_instances = 8
innodb_log_file_size    = 2G
innodb_flush_method     = O_DIRECT
thread_cache_size       = 64
table_open_cache        = 4000
```

### 4.4 HikariCP per-service configuration

#### order-service (write-heavy)

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 8
      minimum-idle: 4
      connection-timeout: 5000
      idle-timeout: 300000
      max-lifetime: 1200000
      keepalive-time: 120000
      pool-name: order-svc-pool
      leak-detection-threshold: 60000
```

#### payment-service (external I/O — longer holds)

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 8
      connection-timeout: 3000        # fail fast — don't hoard connections during PSP timeouts
      max-lifetime: 900000
```

#### inventory-service (read/write-heavy — add read replica routing)

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 8
      minimum-idle: 4
  # Route @Transactional(readOnly=true) to replica
```

### 4.5 Oracle UCP equivalent (if migrating)

| HikariCP | Oracle UCP |
|----------|------------|
| `maximum-pool-size: 8` | `ucp.max-pool-size: 8` |
| `minimum-idle: 4` | `ucp.min-pool-size: 4` |
| `connection-timeout: 5000` | `ucp.connection-wait-timeout: 5` |
| `max-lifetime: 1200000` | `ucp.max-connection-reuse-time: 1200` |
| `keepalive-time: 120000` | `ucp.abandoned-connection-timeout` + validate on borrow |

```properties
oracle.ucp.jdbc.PoolDataSourceImpl.maxPoolSize=8
oracle.ucp.jdbc.PoolDataSourceImpl.minPoolSize=4
oracle.ucp.jdbc.PoolDataSourceImpl.connectionWaitTimeout=5
oracle.ucp.jdbc.PoolDataSourceImpl.validateConnectionOnBorrow=true
```

### 4.6 HPA maxReplicas guardrail

Before raising `maxReplicas`, re-check:

```
new_total = Σ (pool_i × maxReplicas_i) ≤ 500 × 0.75 = 375

# With pool=8, 7 services, maxReplicas=6:
total = 7 × 8 × 6 = 336  🟢 OK

# With pool=10, 7 services, maxReplicas=10:
total = 7 × 10 × 10 = 700  🔴 EXCEEDS — connection storm
```

### 4.7 Connection pool architecture diagram

```mermaid
flowchart TB
    subgraph pods [18 App Pods]
        P1[order ×3 pool 8]
        P2[payment ×3 pool 8]
        P3[inventory ×3 pool 8]
        P4[others ×9 pool 5-6]
    end

    subgraph budget [Connection Budget]
        APP[App connections ~122]
        SURGE[Rolling surge +25% ~31]
        ADMIN[Admin/replication 20]
        TOTAL[Peak ~173]
    end

    subgraph mysql [MySQL Primary]
        MC["max_connections = 500\nSafe budget = 375"]
    end

    subgraph replica [Read Replicas ×2]
        R1[inventory reads]
        R2[user reads]
    end

    pods --> budget
    budget --> mysql
    inventory -->|readOnly| replica
    user -->|readOnly| replica
```

> **WARNING:** Do **not** follow [`SCALING_TO_1000_USERS.md`](../SCALING_TO_1000_USERS.md) advice of `maximum-pool-size: 100` — at 1k TPS with multiple pods, that single setting exhausts MySQL instantly. 🔴

---

## 5. JVM 17 Tailored Tuning

### 5.1 Garbage collector choice

| GC | JDK 17 status | 1k TPS verdict |
|----|---------------|----------------|
| **G1GC** | **Default** | 🟢 **Use this** — balanced throughput + pauses |
| **ZGC** | Production-ready (JDK 17+) | 🟡 Sub-10 ms pauses — consider if p99 SLA < 50 ms |
| **Parallel GC** | Available | 🔴 Higher STW pauses — avoid for latency-sensitive APIs |
| **Shenandoah** | Red Hat builds / some distros | 🟡 Alternative to ZGC |

**Production G1 flags (Spring Boot 3 / JDK 17):**

```bash
JAVA_TOOL_OPTIONS="
  -XX:+UseContainerSupport
  -XX:+UseG1GC
  -XX:MaxRAMPercentage=55
  -XX:InitialRAMPercentage=40
  -XX:MaxGCPauseMillis=100
  -XX:G1HeapRegionSize=4m
  -XX:InitiatingHeapOccupancyPercent=35
  -XX:+ParallelRefProcEnabled
  -XX:+AlwaysPreTouch
  -XX:+ExitOnOutOfMemoryError
"
```

### 5.2 Why `MaxRAMPercentage=55` at 1,000 TPS

| At limit 2Gi | Approximate |
|--------------|-------------|
| Heap (55%) | ~1,126 MiB |
| Metaspace | ~200 MiB |
| Thread stacks (100 threads) | ~100 MiB |
| Direct/native/GC | ~300 MiB |
| **RSS total** | **~1,726 MiB** → safe under 2Gi 🟢 |

| `MaxRAMPercentage` | Risk at 1k TPS |
|------------------|----------------|
| 75% | 🔴 OOMKill during Full GC or direct buffer spike |
| 65% | 🟡 Works with low thread count only |
| **55%** | 🟢 Recommended for Tomcat + JDBC |
| 50% | 🟢 Gateway / lighter services |

### 5.3 GC pause vs latency at 1,000 TPS

```
max_stw_pause_ms < p99_latency_budget_ms × 0.1

# p99 budget 200 ms → max STW pause target < 20 ms
# G1 with MaxGCPauseMillis=100 → typical p99 GC pause 30–80 ms at 1 GiB heap
```

**If p99 GC pauses exceed 50 ms under load:**

1. Reduce heap (`MaxRAMPercentage=50`) — counter-intuitive but less G1 work
2. Enable **ZGC**: `-XX:+UseZGC -XX:MaxRAMPercentage=60`
3. Reduce object allocation (DTO reuse, avoid large JSON serialization buffers)

### 5.4 Tomcat + JVM thread alignment

```
tomcat.max_threads ≤ pool_size × 12
# pool 8 → tomcat max 96 ≈ 100

# Thread stack cost:
thread_stack_memory = tomcat_max × 1MB ≈ 100MB
```

### 5.5 JVM flags to avoid at 1k TPS

| Flag | Why avoid |
|------|-----------|
| `-XX:+AggressiveOpts` | Removed/deprecated — no benefit |
| `-Xmx` without container limit awareness | OOM when limit < Xmx + non-heap |
| `-XX:MaxRAMPercentage=90` | 🔴 Guaranteed OOMKill on K8s |
| CMS GC flags | Removed in JDK 14+ |
| Huge `-Xss` (2MB stacks) | 100 threads × 2MB = 200MB wasted |

### 5.6 JDK 17 Flight Recorder (production profiling)

```bash
# Lightweight continuous profiling — 0.5% CPU overhead
-XX:StartFlightRecording=duration=0,name=prod,settings=profile,maxsize=200m
```

Use during load test to confirm GC pause distribution before go-live.

---

## 6. Full Production Configuration Blueprint

### 6.1 Summary matrix — copy to runbook

| Service | minReplicas | maxReplicas | CPU req/limit | Mem req/limit | Pool | Tomcat max |
|---------|-------------|-------------|---------------|---------------|------|------------|
| api-gateway | 4 | 6 | 1000m/1500m | 768Mi/1536Mi | — | N/A (Netty) |
| order-service | 3 | 5 | 1000m/2000m | 1Gi/2Gi | 8 | 100 |
| payment-service | 3 | 5 | 1000m/2000m | 1Gi/2Gi | 8 | 100 |
| inventory-service | 3 | 5 | 1000m/2000m | 1Gi/2Gi | 8 | 100 |
| cart-service | 3 | 5 | 750m/1500m | 768Mi/1536Mi | 6 | 75 |
| user-service | 2 | 4 | 750m/1500m | 768Mi/1536Mi | 5 | 60 |
| invoice-service | 2 | 4 | 750m/1500m | 768Mi/1536Mi | 6 | 75 |
| delivery-service | 2 | 4 | 750m/1500m | 768Mi/1536Mi | 5 | 60 |

### 6.2 HPA — secondary safety net only

```yaml
spec:
  minReplicas: 3        # matches baseline above per service
  maxReplicas: 5
  behavior:
    scaleUp:
      stabilizationWindowSeconds: 60
      policies:
        - type: Pods
          value: 1
          periodSeconds: 60
    scaleDown:
      stabilizationWindowSeconds: 300
  metrics:
    - type: Resource
      resource:
        name: cpu
        target:
          type: Utilization
          averageUtilization: 65
```

> **TIP:** Slow scale-down (`300s`) prevents connection pool thrash during traffic dips.

### 6.3 Infrastructure blueprint

| Component | Specification |
|-----------|---------------|
| **EKS/GKE nodes** | 6–8 nodes × 4 vCPU / 16 GiB (app pool) |
| **MySQL** | 8 vCPU, 32 GiB, `max_connections=500`, 2 read replicas |
| **Kafka** | 3–5 brokers, 12 partitions hot topics |
| **Redis** | 3-node cluster (gateway rate limit + cache) |
| **Ingress** | 2+ replicas, TLS termination |
| **PDB** | `minAvailable: 1` per critical deployment |

### 6.4 Cost-quality trade-off summary

```mermaid
quadrantChart
    title Scaling lever vs risk at 1k TPS
    x-axis Low cost --> High cost
    y-axis Low risk --> High risk
    quadrant-1 Safe zone
    quadrant-2 Over-provisioned
    quadrant-3 Danger zone
    quadrant-4 False economy
    More pods baseline: [0.7, 0.85]
    Bigger MySQL: [0.75, 0.9]
    pool size 100: [0.2, 0.1]
    HPA only no baseline: [0.15, 0.15]
    Kafka 12 partitions: [0.55, 0.8]
    ZGC tuning: [0.6, 0.75]
```

---

## 7. Validation & Load Test Acceptance Criteria

### 7.1 Pre-production load test profile

| Phase | Duration | TPS | Goal |
|-------|----------|-----|------|
| Warm-up | 5 min | 100 → 500 | JVM/CMS warmup |
| Sustained | 30 min | **1,000** | SLA stable |
| Burst | 10 min | **1,500** | No error cascade |
| Soak | 2 hr | 800 | No memory leak, lag flat |

### 7.2 Pass/fail gates

| # | Metric | Pass 🟢 | Fail 🔴 |
|---|--------|---------|---------|
| 1 | p95 HTTP latency | < 500 ms | > 1 s |
| 2 | p99 HTTP latency | < 1 s | > 2 s |
| 3 | Error rate | < 0.1% | > 1% |
| 4 | MySQL `Threads_connected` | < 375 | > 400 |
| 5 | Kafka consumer lag | < 5,000 (recovers < 60 s) | Growing unbounded |
| 6 | G1 GC pause p99 | < 100 ms | > 200 ms |
| 7 | HPA scale events during burst | 0–1 per service | Continuous flapping |
| 8 | OOMKilled pods | 0 | Any |

### 7.3 Commands

```bash
# Sustained 1000 TPS — k6 example
k6 run --vus 500 --duration 30m --rps 1000 load-test/checkout-flow.js

# Watch connections
mysql -e "SHOW STATUS LIKE 'Threads_connected';"

# Watch lag
kafka-consumer-groups.sh --bootstrap-server $BROKERS \
  --describe --group payment-service-group
```

---

## 8. Related Docs

| Document | Purpose |
|----------|---------|
| [`KUBERNETES_CAPACITY_PLANNING_AUTOSCALING_GUIDE.md`](KUBERNETES_CAPACITY_PLANNING_AUTOSCALING_GUIDE.md) | General K8s + HPA + lag decision framework |
| [`DATABASE_CONNECTION_POOL_GUIDE.md`](DATABASE_CONNECTION_POOL_GUIDE.md) | Deep HikariCP + MySQL tuning |
| [`LOAD_TESTING_GUIDE.md`](../LOAD_TESTING_GUIDE.md) | k6/JMeter scenarios |
| [`SCALING_TO_1000_USERS.md`](../SCALING_TO_1000_USERS.md) | Aspirational scaling (⚠️ pool=100 advice superseded by this blueprint) |
| [`k8s/hpa.yaml`](../k8s/hpa.yaml) | Current Minikube HPA — replace for production |
| [`REAL_ECOMMERCE_ARCHITECTURE.md`](../REAL_ECOMMERCE_ARCHITECTURE.md) | Kafka topic map |

---

> **Final blueprint:** Handle **1,500 TPS peak without HPA** using **21 baseline pods**, **12 Kafka partitions** on hot topics, **`max_connections=500`** with **pool 5–8 per pod** (total ~173 peak), and **G1 + MaxRAMPercentage=55** on **2Gi** limits. HPA to 1.5× baseline is insurance — not the primary capacity plan.
