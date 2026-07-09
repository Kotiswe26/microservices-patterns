# Kubernetes Fixes & Deployment Guide

**Platform:** E-Commerce microservices  
**Namespace:** `e-commerce`  
**Environment:** Minikube (Windows / WSL2), single-node  
**Last updated:** 2026-05-21  

Consolidated record of all Kubernetes and API Gateway issues found and fixed. Replaces `KUBERNETES_DEPLOYMENT_FIXED.md` and `INVENTORY_405_FIX.md`.

---

## How to use this document

| Document | Purpose |
|----------|---------|
| **[KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md)** | Ordered deploy runbook (`kubectl` sequence) |
| **[KUBERNETES_DEPLOYMENT_GUIDE.md](KUBERNETES_DEPLOYMENT_GUIDE.md)** | Architecture, troubleshooting, scaling, cleanup |
| **This file** | Every fix applied, why, and how to verify |

**Automation:** `START.ps1` (Windows), `k8s/deploy.ps1`, `k8s/deploy.sh`, `k8s/build-and-push-images.sh`

---

## Fix index (quick lookup)

| # | Issue | Severity | Primary files |
|---|--------|----------|----------------|
| 1 | Missing health probes (services + infra) | CRITICAL | All `k8s/*-deployment.yaml` |
| 2 | ConfigMap hardcoded `cart_service` DB URL | CRITICAL | `k8s/configmap.yaml` |
| 3 | MySQL `allowPublicKeyRetrieval` missing | CRITICAL | All service deployments |
| 4 | Services start before MySQL ready | CRITICAL | All service deployments |
| 5 | Kafka advertised `localhost:9092` | CRITICAL | `k8s/kafka-deployment.yaml` |
| 6 | Redis env key mismatch (`SPRING_REDIS_*` vs `SPRING_DATA_REDIS_*`) | CRITICAL | `configmap.yaml`, all services |
| 7 | ZooKeeper OOM, no startupProbe | CRITICAL | `k8s/kafka-deployment.yaml` |
| 8 | Kafka `KAFKA_PORT` service-link collision; `fsGroup` placement | HIGH | `k8s/kafka-deployment.yaml` |
| 9 | Spring Boot startup probe window too narrow | CRITICAL | All microservice deployments |
| 10 | Redis probe kills under load | HIGH | `k8s/redis-deployment.yaml` |
| 11 | MySQL probe password hardcoded + short timeouts | HIGH | `k8s/mysql-deployment.yaml` |
| 12 | Replicas over-commit on Minikube (2 → 1) | HIGH | All deployments, `k8s/hpa.yaml` |
| 13 | Stale inventory JAR (invalid JPA query) | CRITICAL | `inventory-service` image `1.0.1` |
| 14 | Stale api-gateway JAR (invalid `RateLimiter` filter) | CRITICAL | `api-gateway` image `1.0.1` |
| 15 | Gateway `lb://` unroutable; GET-only fallback → **405** | CRITICAL | `api-gateway` image `1.0.3` |
| 16 | Kafka `InconsistentClusterIdException` after ZK reset | HIGH | Delete Kafka pod / `START.ps1` Step 4 |
| 17 | Image pull policy for Minikube vs registry | MEDIUM | All deployments |

---

## Configuration reference

### Service ports and databases

| Service | Port | MySQL database |
|---------|------|----------------|
| api-gateway | 8080 | — |
| user-service | 8081 | `user_service` |
| cart-service | 8082 | `cart_service` |
| order-service | 8083 | `order_service` |
| payment-service | 8084 | `payment_service` |
| invoice-service | 8085 | `invoice_service` |
| inventory-service | 8086 | `inventory_service` |
| delivery-service | 8087 | `delivery_service` |

### Infrastructure

| Component | Port |
|-----------|------|
| MySQL | 3306 |
| Redis | 6379 |
| Kafka | 9092 |
| Zookeeper | 2181 |

Each microservice uses its **own** `SPRING_DATASOURCE_URL` in its deployment manifest (not a shared URL in ConfigMap).

---

## Fix #1 — Missing health probes (CRITICAL)

**Impact:** Kubernetes could not detect unhealthy pods; rollouts failed silently.

**Files:** All `k8s/*-service-deployment.yaml`, `mysql`, `redis`, `kafka` deployments.

**Microservices — added HTTP probes on actuator paths:**
```yaml
startupProbe:
  httpGet:
    path: /actuator/health/readiness
    port: <service-port>
readinessProbe:
  httpGet:
    path: /actuator/health/readiness
    port: <service-port>
livenessProbe:
  httpGet:
    path: /actuator/health/liveness
    port: <service-port>
```

**Infrastructure — added exec/tcp probes** (MySQL `mysqladmin ping`, Redis `redis-cli ping`, Kafka/ZK TCP). See Fixes #10–11 for later tuning.

---

## Fix #2 — ConfigMap hardcoded wrong database URL (CRITICAL)

**File:** `k8s/configmap.yaml`

**Impact:** Shared `SPRING_DATASOURCE_URL` pointed all services at `cart_service`.

**Before:**
```yaml
SPRING_DATASOURCE_URL: "jdbc:mysql://mysql:3306/cart_service?..."
```

**After:** Removed from ConfigMap. Each service deployment sets its own database URL.

---

## Fix #3 — MySQL `allowPublicKeyRetrieval=true` (CRITICAL)

**Files:** `k8s/user-service-deployment.yaml`, `cart-service`, `order-service`, `payment-service`, `invoice-service`, `inventory-service`, `delivery-service`, `configmap.yaml` (if used).

**Impact:** `Public Key Retrieval is not allowed` authentication errors at startup.

**Change:** Append to every JDBC URL:
```
&allowPublicKeyRetrieval=true
```

Example:
```yaml
value: "jdbc:mysql://mysql:3306/user_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
```

---

## Fix #4 — initContainers: wait for MySQL (CRITICAL)

**Files:** All microservice deployment manifests.

**Impact:** Services crashed when MySQL was not accepting connections yet.

**Added:**
```yaml
initContainers:
- name: wait-for-mysql
  image: busybox:1.28
  command: ['sh', '-c', 'until nc -zv mysql:3306; do echo waiting for mysql; sleep 2; done']
```

---

## Fix #5 — Kafka advertised listeners (CRITICAL)

**File:** `k8s/kafka-deployment.yaml`

**Impact:** Brokers advertised `localhost:9092`; other pods could not connect.

**Before:**
```yaml
KAFKA_ADVERTISED_LISTENERS: "PLAINTEXT://kafka:9092,PLAINTEXT_HOST://localhost:9092"
```

**After:**
```yaml
KAFKA_ADVERTISED_LISTENERS: "PLAINTEXT://kafka:9092"
KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: "PLAINTEXT:PLAINTEXT"
```

---

## Fix #6 — Redis environment variable keys (CRITICAL)

**Files:** `k8s/configmap.yaml`, all 8 service + gateway deployments.

**Root cause:** Spring Boot 3.x maps `spring.data.redis.host` → `SPRING_DATA_REDIS_HOST`, not `SPRING_REDIS_HOST`. Services fell back to `localhost:6379`.

**ConfigMap — added:**
```yaml
SPRING_DATA_REDIS_HOST: "redis"
SPRING_DATA_REDIS_PORT: "6379"
```

**Deployments — inject:**
```yaml
- name: SPRING_DATA_REDIS_HOST
  valueFrom:
    configMapKeyRef:
      name: app-config
      key: SPRING_DATA_REDIS_HOST
- name: SPRING_DATA_REDIS_PORT
  valueFrom:
    configMapKeyRef:
      name: app-config
      key: SPRING_DATA_REDIS_PORT
```

---

## Fix #7 — ZooKeeper: OOMKill, missing startupProbe (CRITICAL)

**File:** `k8s/kafka-deployment.yaml` (ZooKeeper container)

**Root causes:**
- No `startupProbe`; liveness at 30s killed ZK before ready
- Memory limit `512Mi` too low (Exit 137 OOMKill)
- Stale duplicate ReplicaSet split endpoints

**Changes:** `startupProbe` on port 2181, memory `768Mi` limit, `KAFKA_HEAP_OPTS`, relaxed liveness/readiness. Delete stale RS if needed:
```bash
kubectl delete rs <stale-zookeeper-rs> -n e-commerce
```

---

## Fix #8 — Kafka: enableServiceLinks + pod-level fsGroup (HIGH)

**File:** `k8s/kafka-deployment.yaml` (Kafka container)

**Root cause 1:** Kubernetes injects `KAFKA_PORT` from the Service; Confluent Kafka misreads it and exits.

**Fix:** `enableServiceLinks: false` on pod spec.

**Root cause 2:** `fsGroup` under `containers[].securityContext` is invalid (pod-level only).

**Fix:**
```yaml
spec:
  enableServiceLinks: false
  securityContext:
    fsGroup: 1000
  containers:
  - name: kafka
    securityContext:
      runAsUser: 1000
```

---

## Fix #9 — Microservice startup probe window (CRITICAL)

**Files:** All 8 `*-service-deployment.yaml`

**Root cause:** Spring Boot + JPA + Kafka + Redis startup took **140–300s** on Minikube. `failureThreshold: 30` (5 min) caused false CrashLoop.

**After (representative):**
```yaml
startupProbe:
  failureThreshold: 60      # up to ~10 minutes
  periodSeconds: 10
  timeoutSeconds: 5
livenessProbe:
  initialDelaySeconds: 180
  periodSeconds: 15
  failureThreshold: 5
readinessProbe:
  initialDelaySeconds: 120
  periodSeconds: 10
  failureThreshold: 5
```

---

## Fix #10 — Redis probe timing (HIGH)

**File:** `k8s/redis-deployment.yaml`

**Root cause:** Short `timeoutSeconds` / low `failureThreshold` restarted healthy Redis under memory pressure.

**After:** `timeoutSeconds: 10`, `failureThreshold: 5`, longer `initialDelaySeconds`.

---

## Fix #11 — MySQL probes: password + timing (HIGH)

**File:** `k8s/mysql-deployment.yaml`

**Root cause:** Password `-proot` hardcoded in probe commands; short timeouts during schema init.

**After:**
```yaml
command: ["sh", "-c", "mysqladmin ping -h localhost -u root -p$MYSQL_ROOT_PASSWORD"]
startupProbe:
  failureThreshold: 60
  timeoutSeconds: 10
```

---

## Fix #12 — Replicas reduced for Minikube (HIGH)

**Files:** All deployments (`replicas: 1`), `k8s/hpa.yaml` for scale-out when metrics-server exists.

**Root cause:** `replicas: 2` on 8 Spring services + infra exceeded single-node RAM (~8GB Minikube).

**Change:** Default `replicas: 1` per service. Use HPA or manual scale when cluster has capacity.

---

## Fix #13 — inventory-service stale JAR (CRITICAL)

**File:** `k8s/inventory-service-deployment.yaml` → `image: inventory-service:1.0.1`

**Root cause:** Old image contained invalid derived query `findByAvailableQuantityLessThanReorderThreshold()`. Source already used `@Query` for `findLowStockProducts()`.

**Rebuild:**
```bash
gradle :inventory-service:clean :inventory-service:bootJar
docker build -t inventory-service:1.0.1 ./inventory-service
minikube image load inventory-service:1.0.1
```

---

## Fix #14 — api-gateway stale JAR — invalid RateLimiter (CRITICAL)

**File:** `k8s/api-gateway-deployment.yaml` → `image: api-gateway:1.0.1`

**Root cause:** Embedded `application.yml` used filter name `RateLimiter` (invalid; correct name is `RequestRateLimiter`). Context failed at startup.

**Current source:** `RequestRateLimiter` is **enabled** in `api-gateway/src/main/resources/application.yml`.

**Rebuild:** Same pattern as Fix #13 with `:api-gateway:bootJar`.

---

## Fix #15 — API Gateway POST 405 via circuit breaker (CRITICAL)

**Symptom:** `POST /api/inventory/products` through port **8080** returned **405** while direct **8086** returned **201**. Inventory health was UP.

**Root causes:**

1. Routes used `uri: lb://inventory-service` without a working load balancer (`NoLoadBalancerClientFilter` in logs) → circuit breaker opened → fallback.
2. `FallbackController` had `@GetMapping` only → POST to fallback returned **405** (misleading).

**Code / config fixes:**

| File | Change |
|------|--------|
| `api-gateway/.../FallbackController.java` | `@RequestMapping` (all methods); return **503** JSON |
| `api-gateway/.../application.yml` | Routes `http://<service>:<port>`; discovery locator **disabled**; TimeLimiter **30s**; `httpclient.response-timeout: 30s` |
| `api-gateway/build.gradle` | `spring-cloud-starter-loadbalancer` |
| `k8s/api-gateway-deployment.yaml` | `image: api-gateway:1.0.3` |

**Redeploy gateway:**
```powershell
.\gradlew.bat :api-gateway:clean :api-gateway:bootJar -x test
docker build -t api-gateway:1.0.3 ./api-gateway
minikube image load api-gateway:1.0.3
kubectl apply -f k8s/api-gateway-deployment.yaml -n e-commerce
kubectl delete pod -l app=api-gateway -n e-commerce
```

**Verify:**
```http
POST http://localhost:8080/api/inventory/products
```
Expect **201** (use a new SKU each run).

---

## Fix #16 — Kafka InconsistentClusterIdException (HIGH)

**Symptom:** Kafka `CrashLoopBackOff` after ZooKeeper pod/data reset; log shows `InconsistentClusterIdException` (stale `meta.properties` vs new cluster ID).

**Fix:**
```bash
kubectl delete pod -l app=kafka -n e-commerce
```
Fresh `emptyDir` recreates broker metadata. `START.ps1` Step 4 retries this automatically.

---

## Fix #17 — Image pull policy (MEDIUM)

| Environment | Recommended `imagePullPolicy` |
|-------------|-------------------------------|
| **Minikube (local images)** | `IfNotPresent` + `minikube image load <image>:<tag>` |
| **Registry (EKS/GKE/ACR)** | `Always` or `IfNotPresent` with pinned tags |

**Important:** Bumping the image **tag** is required to replace a running image in Minikube when the old tag is cached/locked. `minikube image load` alone may not refresh a running pod.

---

## Deploy and verify (summary)

Full command sequence: **[KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md)**.

**Quick verify after deploy:**
```bash
kubectl get pods -n e-commerce
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
curl http://localhost:8080/actuator/health
curl -X POST http://localhost:8080/api/inventory/products \
  -H "Content-Type: application/json" \
  -d '{"sku":"VERIFY-001","name":"Test","price":9.99,"quantity":1}'
```

### Verification checklist

- [ ] All pods `Running` / ready
- [ ] MySQL, Redis, Kafka, Zookeeper healthy
- [ ] Gateway `/actuator/health` → UP
- [ ] POST `/api/inventory/products` via **8080** → **201** (not 405/503)
- [ ] No `ImagePullBackOff` / sustained `CrashLoopBackOff`
- [ ] `SPRING_DATA_REDIS_HOST` present in pod env (`kubectl describe pod ...`)

---

## Lessons learned

1. Use **`SPRING_DATA_REDIS_HOST`**, not `SPRING_REDIS_HOST`, for Spring Boot 3.x Redis.
2. **`fsGroup`** belongs on **pod** `securityContext`, not container.
3. Set **`enableServiceLinks: false`** for Confluent Kafka in Kubernetes.
4. **ZooKeeper and Spring Boot** need generous **`startupProbe`** windows on Minikube (up to 10 minutes).
5. **Do not share one JDBC URL** in ConfigMap for all services — use per-service DB URLs.
6. **`initContainers`** should wait for MySQL before app containers start.
7. **Bump image tags** to force rollout when replacing local Minikube images.
8. **Gateway `lb://`** requires load balancer + service discovery, or use explicit **`http://service:port`** DNS in-cluster.
9. **Circuit breaker fallbacks** must accept the same HTTP methods as client traffic, or return **503** with clear JSON.
10. **Health UP ≠ business API OK** — test POST through the gateway, not only actuator health.

---

## Production improvements (not yet done)

- External secrets (Vault / cloud secret manager), RBAC, NetworkPolicies, TLS on Ingress
- Flyway/Liquibase instead of Hibernate `ddl-auto: update`
- HA for MySQL, Kafka, Zookeeper; proper storage classes
- Centralized logging, alerting, distributed tracing (Zipkin/Jaeger)
- CI/CD with immutable image digests

---

## Related documentation

| File | Content |
|------|---------|
| [KUBERNETES_DEPLOYMENT_GUIDE.md](KUBERNETES_DEPLOYMENT_GUIDE.md) | Full operations guide |
| [KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md) | Step-by-step deploy |
| [k8s/QUICK_START.md](k8s/QUICK_START.md) | Short cluster quick start |
| [k8s/DEPLOYMENT_CHECKLIST.md](k8s/DEPLOYMENT_CHECKLIST.md) | Extended checklist |
| [MICROSERVICES_PATTERNS.md](MICROSERVICES_PATTERNS.md) | Pattern verification |

**Removed (merged here):** `KUBERNETES_DEPLOYMENT_FIXED.md`, `INVENTORY_405_FIX.md`
