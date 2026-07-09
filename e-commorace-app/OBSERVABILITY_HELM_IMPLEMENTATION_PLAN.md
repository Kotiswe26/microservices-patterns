# Grafana + Observability + Helm — Full Implementation Plan

> **Status:** Partially implemented. See phase list below for what is done.  
> **Goal:** Deploy a full observability stack (Prometheus, Grafana, Zipkin) into Kubernetes using Helm, wire up all 8 Spring Boot services as metric and trace sources, create useful dashboards, and wrap the e-commerce app's own Kubernetes manifests in a Helm chart for environment-based configuration.  
> **Read this document top-to-bottom before writing a single line of configuration.**
>
> ### Progress (June 2026)
> | Phase | Status |
> |-------|--------|
> | Phase 1 — Install Helm | ⬜ Pending (K8s) |
> | Phase 2 — Prometheus + Grafana via Helm | 🟡 Docker Compose ✅ / Helm ⬜ |
> | Phase 3 — Configure Prometheus Scraping | 🟡 Partial |
> | Phase 4 — Grafana Dashboards | ⬜ Pending |
> | ~~Phase 5 — Zipkin Distributed Tracing~~ | ✅ Done |
> | ~~Phase 6 — Zipkin Exporter in All Services~~ | ✅ Done |
> | Phase 7 — Helm Chart for App | ⬜ Pending |
> | Phase 8 — K8s Deployment YAML Updates | 🟡 Partial |
> | Phase 9 — Documentation Updates | ✅ Done (June 2026 doc sync) |

---

## Table of Contents

1. [What is Already in the Repo](#1-what-is-already-in-the-repo)
2. [What is Missing Today (Current Gaps)](#2-what-is-missing-today-current-gaps)
3. [Architecture Overview](#3-architecture-overview)
4. [The Three Pillars of Observability](#4-the-three-pillars-of-observability)
5. [Helm Overview for This Project](#5-helm-overview-for-this-project)
6. [Implementation Phases](#6-implementation-phases)
7. [Phase 1 — Install Helm on Your Machine](#7-phase-1--install-helm-on-your-machine)
8. [Phase 2 — Deploy Prometheus + Grafana via Helm](#8-phase-2--deploy-prometheus--grafana-via-helm)
9. [Phase 3 — Configure Prometheus to Scrape All Services](#9-phase-3--configure-prometheus-to-scrape-all-services)
10. [Phase 4 — Grafana Dashboards](#10-phase-4--grafana-dashboards)
11. ~~[Phase 5 — Zipkin Distributed Tracing](#11-phase-5--zipkin-distributed-tracing)~~ ✅ **DONE**
12. ~~[Phase 6 — Add Zipkin Exporter Dependency to All Services](#12-phase-6--add-zipkin-exporter-dependency-to-all-services)~~ ✅ **DONE**
13. [Phase 7 — Wrap E-Commerce App in a Helm Chart](#13-phase-7--wrap-e-commerce-app-in-a-helm-chart)
14. [Phase 8 — Kubernetes Deployment YAML Updates (Scrape Labels)](#14-phase-8--kubernetes-deployment-yaml-updates-scrape-labels)
15. [Phase 9 — Documentation Updates](#15-phase-9--documentation-updates)
16. [File Change Summary (All Files)](#16-file-change-summary-all-files)
17. [Ports and Access Reference](#17-ports-and-access-reference)
18. [Common Mistakes to Avoid](#18-common-mistakes-to-avoid)
19. [Verification Checklist](#19-verification-checklist)

---

## 1. What is Already in the Repo

Before planning any changes, understand what exists today so nothing is duplicated.

### Spring Boot services (all 8 services + gateway)

Every service already has:

| What exists | Evidence |
|------------|---------|
| `spring-boot-starter-actuator` in `build.gradle` | All 8 `build.gradle` files |
| `management.endpoints.web.exposure.include: health,info,metrics,prometheus` in `application.yml` | All 8 `application.yml` files |
| `management.metrics.export.prometheus.enabled: true` | All 8 `application.yml` files |
| `management.tracing.sampling.probability: 1.0` | All 8 `application.yml` files (100% sampling) |
| `io.micrometer:micrometer-tracing-bridge-brave` in every `build.gradle` | Root `build.gradle` subprojects block |
| Log pattern with `traceId` and `spanId` | All 8 `application.yml` logging pattern |
| `circuitbreakers,circuitbreakerevents` exposed on gateway actuator | `api-gateway/src/main/resources/application.yml` |

**What this means:** Every service already **produces** Prometheus-format metrics at `/actuator/prometheus` and **generates** trace IDs in logs. The infrastructure to **collect** and **visualize** them is missing.

### Docker Compose (local dev)

`docker-compose.yml` already defines:

| Service | Image | Port |
|---------|-------|------|
| `prometheus` | `prom/prometheus:v2.47.0` | 9090 |
| `grafana` | `grafana/grafana:10.1.0` | 3000 |
| Prometheus scrape config | `docker/prometheus/prometheus.yml` | All 8 service targets listed |
| Grafana datasource | `docker/grafana/datasources/prometheus.yml` | Points to `http://prometheus:9090` |
| Grafana dashboard provider | `docker/grafana/dashboards/dashboard.yml` | Watches `/etc/grafana/provisioning/dashboards` |

**What this means:** For Docker Compose, Prometheus and Grafana work already — just run `docker compose up`. The gap is **Kubernetes**, which has no Prometheus/Grafana deployment at all.

### Kubernetes (`k8s/`)

| What exists | What is missing |
|------------|----------------|
| 17 YAML files (namespace, configmap, secret, mysql, redis, kafka, 8 services, hpa, ingress) | No `prometheus-deployment.yaml` |
| HPA on 8 services (CPU/memory thresholds) | No `grafana-deployment.yaml` |
| Actuator health probes on all deployments | No `zipkin-deployment.yaml` |
| No monitoring namespace | No Prometheus scrape configuration in K8s |
| No pod annotations for Prometheus scraping | No Grafana dashboard JSON files |
| No Helm chart | No Zipkin target configured in any service `application.yml` |

### Tracing (existing state)

All 8 services have `micrometer-tracing-bridge-brave` which:
- Generates `traceId` and `spanId` in every request
- Injects them into log lines
- Is ready to **export** traces to Zipkin — but the `zipkin-reporter-brave` Maven dependency is **missing** from all `build.gradle` files
- The Zipkin endpoint is **not configured** in any `application.yml`

So tracing is 50% done: IDs are generated, but not exported to a visual UI.

---

## 2. What is Missing Today (Current Gaps)

### Gap 1 — No Prometheus in Kubernetes

`k8s/` has no Prometheus Deployment or Service. `kubectl get pods -n e-commerce` shows no `prometheus` pod. There is no way to scrape metrics from the running pods.

### Gap 2 — No Grafana in Kubernetes

Same as above. No Grafana pod in the cluster. The dashboards and datasources in `docker/grafana/` are Docker Compose-only files and have no K8s equivalent.

### Gap 3 — No pod annotations for Prometheus scraping

The deployment YAMLs (e.g. `k8s/user-service-deployment.yaml`) have no `annotations` block under `template.metadata`. Without annotations `prometheus.io/scrape: "true"`, `prometheus.io/path: "/actuator/prometheus"`, and `prometheus.io/port`, Prometheus cannot discover which pods to scrape.

### Gap 4 — No Zipkin pod and no Zipkin reporter dependency

No Zipkin pod runs in the cluster. More importantly, all `build.gradle` files are missing `io.zipkin.reporter2:zipkin-reporter-brave`. Without this library, traces are generated but never sent anywhere. The `application.yml` files also have no `management.zipkin.tracing.endpoint` property.

### Gap 5 — No Grafana dashboard JSON files

`docker/grafana/dashboards/dashboard.yml` is a Grafana dashboard **provider** config (tells Grafana to watch a folder). There are no actual `.json` dashboard files in `docker/grafana/dashboards/`. No dashboards will appear in the Grafana UI without them.

### Gap 6 — No Helm chart for the e-commerce application

The repo deploys via `kubectl apply -f k8s/*.yaml`. There is no `helm/` chart directory. When you need to deploy to multiple environments (dev, staging, prod) with different image tags, replicas, or resource limits, you must manually edit 17+ YAML files. Helm solves this with a single `values.yaml`.

### Gap 7 — No `monitoring` namespace

Prometheus and Grafana should run in a separate `monitoring` namespace to keep them from mixing with business services in `e-commerce`. No `monitoring` namespace exists.

### Gap 8 — No metrics-server enabled in Minikube

HPA (`k8s/hpa.yaml`) can scale based on CPU/memory, but this requires `metrics-server` to be running. On Minikube this must be enabled as an addon. Without it, `kubectl get hpa` shows `<unknown>` for CURRENT values and HPA never fires.

---

## 3. Architecture Overview

```
┌───────────────────────────────────────────────────────────────────────────────┐
│ KUBERNETES                                                                     │
│                                                                                │
│  Namespace: e-commerce                   Namespace: monitoring                 │
│  ┌─────────────────────────────────┐    ┌──────────────────────────────────┐  │
│  │  api-gateway :8080              │    │  Prometheus :9090                │  │
│  │  user-service :8081             │◄───│  • Scrapes /actuator/prometheus  │  │
│  │  cart-service :8082             │    │    from all 8 services every 15s │  │
│  │  order-service :8083            │    │  • Stores time-series metrics    │  │
│  │  payment-service :8084          │    │  • Runs alert rules              │  │
│  │  invoice-service :8085          │    └──────────────┬───────────────────┘  │
│  │  inventory-service :8086        │                   │ PromQL queries       │
│  │  delivery-service :8087         │    ┌──────────────▼───────────────────┐  │
│  │                                 │    │  Grafana :3000                   │  │
│  │  Each pod exposes:              │    │  • Reads from Prometheus         │  │
│  │  /actuator/prometheus → metrics │    │  • Shows RED dashboards          │  │
│  │  /actuator/health     → probes  │    │  • Alerts on SLO violations      │  │
│  │  Log: traceId, spanId          │    └──────────────────────────────────┘  │
│  │                                 │                                          │
│  │  Each pod also sends traces to: │    ┌──────────────────────────────────┐  │
│  │  Zipkin :9411 (HTTP/POST)       │───►│  Zipkin :9411                    │  │
│  │                                 │    │  • Receives spans from services  │  │
│  └─────────────────────────────────┘    │  • Shows one request end-to-end  │  │
│                                         │    across gateway → service       │  │
│                                         └──────────────────────────────────┘  │
└───────────────────────────────────────────────────────────────────────────────┘

Helm manages:
  • Prometheus + Grafana → helm install via kube-prometheus-stack chart
  • Zipkin               → helm install via zipkin chart  OR  plain kubectl apply
  • E-commerce app       → helm install via your own e-commerce-chart (Phase 7)
```

---

## 4. The Three Pillars of Observability

| Pillar | Tool | Answers | Current status |
|--------|------|---------|----------------|
| **Metrics** | Prometheus + Grafana | How many requests? How fast? Error rate? CPU? | Apps produce them; no collector in K8s |
| **Logs** | `kubectl logs` / future ELK | What happened on this pod? Why did it fail? | Working — traceId/spanId in every log line |
| **Traces** | Zipkin | One request across 8 services — where is the latency? | IDs generated; exporter dependency missing; no Zipkin pod |

This plan covers all three for the Kubernetes environment.

---

## 5. Helm Overview for This Project

Helm is a package manager for Kubernetes. It does two things:

### 5a. Install third-party software (Prometheus, Grafana, Zipkin)

Instead of writing 300+ lines of Kubernetes YAML for a Prometheus deployment (ServiceMonitor, RBAC, PersistentVolume, ConfigMap, Service, Deployment, Alertmanager, etc.), you run one command:

```bash
helm install prometheus prometheus-community/kube-prometheus-stack \
  -n monitoring --create-namespace \
  -f helm/monitoring-values.yaml
```

The chart does all the heavy lifting. You only provide overrides in `helm/monitoring-values.yaml`.

### 5b. Package your own application (e-commerce-chart)

Instead of maintaining `kubectl apply -f k8s/*.yaml` (17 files with no variable substitution), you create a Helm chart. Then to deploy:

```bash
# Dev (Minikube, 1 replica, no TLS)
helm install e-commerce helm/e-commerce-chart -f helm/values-dev.yaml -n e-commerce

# Prod (3 replicas, production image tags, TLS)
helm install e-commerce helm/e-commerce-chart -f helm/values-prod.yaml -n e-commerce
```

One command, all environments.

---

## 6. Implementation Phases

| Phase | What you do | New files / changed files |
|-------|-------------|--------------------------|
| 1 | Install Helm CLI on your machine | None (laptop only) |
| 2 | Deploy Prometheus + Grafana via Helm | `helm/monitoring-values.yaml` (new) |
| 3 | Configure Prometheus to scrape all 8 services | `k8s/*.yaml` deployment annotations + `helm/monitoring-values.yaml` scrape config |
| 4 | Grafana dashboards | `helm/grafana-dashboards/` folder + 3 JSON dashboard files |
| 5 | Zipkin deployment in K8s | `k8s/zipkin-deployment.yaml` (new) |
| 6 | Add Zipkin reporter to all services | `build.gradle` (all 8) + `application.yml` (all 8) |
| 7 | Create e-commerce Helm chart | `helm/e-commerce-chart/` tree (new folder) |
| 8 | Add pod scrape annotations to all deployments | 9 existing `k8s/*.yaml` files modified |
| 9 | Documentation updates | `KUBERNETES_DEPLOYMENT_STEPS.md`, `Debug_patterns.md` |

---

## 7. Phase 1 — Install Helm on Your Machine

### What Helm is

Helm runs on **your laptop** (or CI). It is a CLI tool that sends rendered Kubernetes manifests to the cluster. No pod is installed into Kubernetes for Helm itself.

### How to install (Windows with Minikube)

**Option A — Chocolatey (recommended for Windows):**
```powershell
choco install kubernetes-helm
helm version  # verify
```

**Option B — Scoop:**
```powershell
scoop install helm
```

**Option C — Direct download:**  
Download the Windows release from https://github.com/helm/helm/releases, extract `helm.exe`, put it on your `PATH`.

### After install — add Helm repos

These repos must be added once. They are remote index files that list available charts.

```bash
# prometheus-community chart repo — contains kube-prometheus-stack (Prometheus + Grafana + Alertmanager)
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts

# openzipkin repo — contains the Zipkin chart
helm repo add openzipkin https://openzipkin.github.io/zipkin

# Update local repo cache
helm repo update
```

### No files in the repo change in this phase.

---

## 8. Phase 2 — Deploy Prometheus + Grafana via Helm

### What `kube-prometheus-stack` installs

A single Helm chart installs all of this automatically:

| Component | Description |
|-----------|-------------|
| **Prometheus** | Metrics collector and storage |
| **Grafana** | Dashboard and alerting UI |
| **Alertmanager** | Routes alerts to Slack, PagerDuty, email |
| **node-exporter** | Per-node CPU/memory/disk from the Kubernetes nodes |
| **kube-state-metrics** | Kubernetes object metrics (pod count, deployment replicas, etc.) |
| **ServiceMonitor CRDs** | Custom Resource Definitions for service discovery |

### File: `helm/monitoring-values.yaml` (NEW)

**Why this file exists:** The `kube-prometheus-stack` chart has hundreds of default settings. This file contains only the overrides needed for this project. When `helm install` runs, it merges this file with the chart's defaults.

```yaml
# helm/monitoring-values.yaml
# Overrides for kube-prometheus-stack installed in namespace: monitoring
# Full default values: helm show values prometheus-community/kube-prometheus-stack

prometheus:
  prometheusSpec:
    # How often to scrape targets. Default is 30s; reduce to 15s for faster dashboard refresh.
    scrapeInterval: 15s
    evaluationInterval: 15s

    # Scrape targets outside the monitoring namespace.
    # By default, ServiceMonitors are only picked up from the monitoring namespace.
    # This setting makes Prometheus look in ALL namespaces (including e-commerce).
    serviceMonitorSelectorNilUsesHelmValues: false
    podMonitorSelectorNilUsesHelmValues: false

    # Additional scrape config for Spring Boot /actuator/prometheus endpoints.
    # This is a static config that directly lists every service by DNS name.
    # Alternative: use PodMonitors (Phase 3 documents both options).
    additionalScrapeConfigs:
      - job_name: 'spring-boot-services'
        metrics_path: '/actuator/prometheus'
        scrape_interval: 15s
        static_configs:
          - targets:
              - 'api-gateway.e-commerce.svc.cluster.local:8080'
              - 'user-service.e-commerce.svc.cluster.local:8081'
              - 'cart-service.e-commerce.svc.cluster.local:8082'
              - 'order-service.e-commerce.svc.cluster.local:8083'
              - 'payment-service.e-commerce.svc.cluster.local:8084'
              - 'invoice-service.e-commerce.svc.cluster.local:8085'
              - 'inventory-service.e-commerce.svc.cluster.local:8086'
              - 'delivery-service.e-commerce.svc.cluster.local:8087'
            labels:
              namespace: 'e-commerce'

    # Persistent storage for metrics history.
    # On Minikube, use storageClassName: standard (default).
    # For production: use a proper storageClass with retain policy.
    storageSpec:
      volumeClaimTemplate:
        spec:
          storageClassName: standard
          resources:
            requests:
              storage: 5Gi   # Minikube: 5Gi is sufficient for dev; increase for prod

    # Reduce resource usage for Minikube
    resources:
      requests:
        memory: 400Mi
        cpu: 200m
      limits:
        memory: 800Mi
        cpu: 500m

grafana:
  adminPassword: "admin"   # Change for production; load from Secret in real deployment
  
  # Grafana persistent storage
  persistence:
    enabled: true
    storageClassName: standard
    size: 1Gi

  # Pre-provision the Prometheus datasource automatically.
  # This means you do NOT need to configure it manually in the Grafana UI.
  datasources:
    datasources.yaml:
      apiVersion: 1
      datasources:
        - name: Prometheus
          type: prometheus
          url: http://prometheus-operated:9090
          isDefault: true
          access: proxy

  # Dashboard provider: tells Grafana to load dashboards from ConfigMaps.
  # Any ConfigMap in the monitoring namespace with label grafana_dashboard: "1"
  # will be auto-loaded as a dashboard.
  sidecar:
    dashboards:
      enabled: true
      searchNamespace: ALL   # Load dashboards from all namespaces, not just monitoring

  resources:
    requests:
      memory: 128Mi
      cpu: 100m
    limits:
      memory: 256Mi
      cpu: 300m

alertmanager:
  # Disable Alertmanager for now — can be enabled later when alert rules are written
  enabled: false

# Reduce nodeExporter + kubeStateMetrics for Minikube
nodeExporter:
  resources:
    requests:
      memory: 30Mi
      cpu: 30m
    limits:
      memory: 64Mi
      cpu: 100m

kubeStateMetrics:
  resources:
    requests:
      memory: 64Mi
      cpu: 50m
    limits:
      memory: 128Mi
      cpu: 100m
```

### Install command (run once, not a file in the repo)

```bash
# Create monitoring namespace and install the stack
helm install prometheus prometheus-community/kube-prometheus-stack \
  --namespace monitoring \
  --create-namespace \
  --values helm/monitoring-values.yaml \
  --wait \
  --timeout 10m
```

### Upgrade command (after changing `monitoring-values.yaml`)

```bash
helm upgrade prometheus prometheus-community/kube-prometheus-stack \
  --namespace monitoring \
  --values helm/monitoring-values.yaml
```

### Verify install

```bash
kubectl get pods -n monitoring
# Expected: prometheus-*, grafana-*, alertmanager-* all Running
```

---

## 9. Phase 3 — Configure Prometheus to Scrape All Services

Prometheus scrapes the `/actuator/prometheus` endpoint from each pod. There are two ways to configure this. This plan uses **both**:

### Method A — Static config (already in `monitoring-values.yaml`)

The `additionalScrapeConfigs` section in `helm/monitoring-values.yaml` (above) directly lists all 8 services by DNS name. This works immediately after Helm install with no additional changes to deployment YAMLs.

**DNS format inside Kubernetes:**
```
<service-name>.<namespace>.svc.cluster.local:<port>
```

### Method B — Pod annotations (auto-discovery, more robust)

Add scrape annotations to each pod's `template.metadata.annotations` block in every deployment YAML. Prometheus uses these to discover pods dynamically. If a pod restarts or a new pod is added, Prometheus finds it automatically.

**Annotations to add to ALL 9 deployment YAMLs** (see Phase 8 for which files and exactly where):

```yaml
template:
  metadata:
    labels:
      app: <service-name>
    annotations:                                          # ADD THIS BLOCK
      prometheus.io/scrape: "true"                        # Tell Prometheus to scrape this pod
      prometheus.io/path: "/actuator/prometheus"          # Path to the metrics endpoint
      prometheus.io/port: "<service-port>"                # Port the service listens on
```

| Service | Port |
|---------|------|
| api-gateway | 8080 |
| user-service | 8081 |
| cart-service | 8082 |
| order-service | 8083 |
| payment-service | 8084 |
| invoice-service | 8085 |
| inventory-service | 8086 |
| delivery-service | 8087 |

### Why both methods?

Method A (static) is reliable even without annotations. Method B (annotations) is the Kubernetes-native way and is required when you move to production where pod IPs change. Using both means you have a fallback.

---

## 10. Phase 4 — Grafana Dashboards

### What dashboards to create

Three dashboards are needed for meaningful visibility:

| Dashboard | What it shows | Metrics used |
|-----------|---------------|-------------|
| **Service Overview (RED)** | Rate, Errors, Duration per service | `http_server_requests_seconds` |
| **JVM Health** | Heap memory, GC pauses, threads per service | `jvm_*` from Spring Boot |
| **E-Commerce Checkout Funnel** | Order/payment/invoice/delivery creation counts + error rates | `http_server_requests_seconds` per endpoint |

### How Grafana dashboards are loaded in Kubernetes

The recommended way for the `kube-prometheus-stack` Helm chart is to use **ConfigMaps**. Any ConfigMap with label `grafana_dashboard: "1"` in any namespace (we enabled `searchNamespace: ALL` in values) is auto-loaded into Grafana by the sidecar.

### Files to create (dashboard ConfigMaps)

#### File: `helm/grafana-dashboards/service-overview-dashboard.json` (NEW)

**Why this file:** Contains the Grafana dashboard JSON for the Service Overview (RED metrics). Grafana's JSON model format stores the entire dashboard layout, panels, queries, and variables. When this file is referenced in a ConfigMap and the ConfigMap is applied to Kubernetes, Grafana automatically imports it.

**What the dashboard contains:**

- **Panel 1: Request Rate per service** — PromQL: `rate(http_server_requests_seconds_count{namespace="e-commerce"}[1m])` grouped by `uri` and `application`
- **Panel 2: Error Rate (5xx)** — PromQL: `rate(http_server_requests_seconds_count{status=~"5.."}[1m])`
- **Panel 3: P99 Latency** — PromQL: `histogram_quantile(0.99, rate(http_server_requests_seconds_bucket[1m]))`
- **Panel 4: Active circuit breakers** — PromQL: `resilience4j_circuitbreaker_state{namespace="e-commerce"}`
- **Template variable**: `$service` — dropdown to filter by service name (api-gateway, user-service, etc.)

The actual JSON is approximately 500 lines. During implementation, generate it by:
1. Opening Grafana UI after install
2. Creating the dashboard manually using the panel builder
3. Going to Dashboard Settings → JSON Model → Copy
4. Pasting into this file

#### File: `helm/grafana-dashboards/jvm-health-dashboard.json` (NEW)

**Why this file:** Monitors JVM internals for all 8 Spring Boot services.

**What the dashboard contains:**

- **Panel 1: Heap memory used / max** — PromQL: `jvm_memory_used_bytes{area="heap"}`
- **Panel 2: Non-heap memory** — PromQL: `jvm_memory_used_bytes{area="nonheap"}`
- **Panel 3: GC pause duration** — PromQL: `rate(jvm_gc_pause_seconds_sum[1m])`
- **Panel 4: Live thread count** — PromQL: `jvm_threads_live_threads`
- **Panel 5: CPU usage** — PromQL: `process_cpu_usage`
- **Template variable**: `$instance` — dropdown per pod instance

#### File: `helm/grafana-dashboards/checkout-funnel-dashboard.json` (NEW)

**Why this file:** Shows the business-level checkout funnel health — how many orders, payments, invoices, deliveries per minute, and their error rates.

**What the dashboard contains:**

- **Panel 1: Orders created/min** — PromQL: `rate(http_server_requests_seconds_count{uri="/api/orders",method="POST",status="201"}[1m])`
- **Panel 2: Payment success/fail ratio** — PromQL: compare 201 vs 4xx/5xx on `/api/payments`
- **Panel 3: E2E checkout p95 latency** — Combined latency across gateway → order → payment
- **Panel 4: Cart add rate** — PromQL: `rate(...{uri="/api/carts/**",method="POST"}[1m])`

#### File: `helm/grafana-dashboards/grafana-dashboard-configmap.yaml` (NEW)

**Why this file:** Wraps all three JSON dashboards in a single Kubernetes ConfigMap with the required label. Prometheus sidecar watches for this label and auto-imports the dashboard into Grafana.

```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: ecommerce-grafana-dashboards
  namespace: monitoring
  labels:
    grafana_dashboard: "1"   # Required label — Grafana sidecar watches for this
data:
  service-overview.json: |
    <paste contents of service-overview-dashboard.json here>
  jvm-health.json: |
    <paste contents of jvm-health-dashboard.json here>
  checkout-funnel.json: |
    <paste contents of checkout-funnel-dashboard.json here>
```

### Apply dashboard ConfigMap

```bash
kubectl apply -f helm/grafana-dashboards/grafana-dashboard-configmap.yaml
```

Grafana picks it up within 30 seconds (based on the `updateIntervalSeconds: 10` setting in the sidecar config).

---

## ~~11. Phase 5 — Zipkin Distributed Tracing~~ ✅ DONE

### What Zipkin does

Zipkin receives **spans** from each service. A span represents one service's processing of a request (e.g. user-service handling `POST /api/users`). Multiple spans sharing the same `traceId` form a **trace** — one end-to-end picture of a request traveling through the gateway and multiple services.

### File: `k8s/zipkin-deployment.yaml` (NEW)

**Why this file:** Deploys the Zipkin server into the `e-commerce` namespace alongside the other services. Zipkin stores traces in memory (for dev). For production, Zipkin supports Cassandra, Elasticsearch, or MySQL backends.

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: zipkin
  namespace: e-commerce
  labels:
    app: zipkin
spec:
  replicas: 1
  selector:
    matchLabels:
      app: zipkin
  template:
    metadata:
      labels:
        app: zipkin
    spec:
      containers:
        - name: zipkin
          # Official Zipkin image. Uses in-memory storage by default.
          # In-memory means all traces are lost on pod restart.
          # For persistence: set env STORAGE_TYPE=mysql and configure a DB.
          image: openzipkin/zipkin:latest
          ports:
            - containerPort: 9411
          env:
            # STORAGE_TYPE defaults to "mem" (in-memory). Fine for development.
            # For production, set to "mysql" and configure MYSQL_* env vars.
            - name: JAVA_OPTS
              value: "-Xms128m -Xmx256m"
          livenessProbe:
            httpGet:
              path: /health
              port: 9411
            initialDelaySeconds: 30
            periodSeconds: 30
          readinessProbe:
            httpGet:
              path: /health
              port: 9411
            initialDelaySeconds: 20
            periodSeconds: 10
          resources:
            requests:
              memory: "128Mi"
              cpu: "100m"
            limits:
              memory: "256Mi"
              cpu: "300m"
---
apiVersion: v1
kind: Service
metadata:
  name: zipkin
  namespace: e-commerce
spec:
  selector:
    app: zipkin
  ports:
    - protocol: TCP
      port: 9411
      targetPort: 9411
  type: ClusterIP
```

### How to access Zipkin UI

After deployment:
```bash
kubectl port-forward svc/zipkin 9411:9411 -n e-commerce
# Open browser: http://localhost:9411
```

### Alternative: Install Zipkin via Helm

Instead of the YAML above, you can use the Helm chart:

```bash
helm install zipkin openzipkin/zipkin \
  --namespace e-commerce \
  --set replicaCount=1
```

The plain YAML approach is simpler for this project since Zipkin has few configuration options.

---

## ~~12. Phase 6 — Add Zipkin Exporter Dependency to All Services~~ ✅ DONE

This is the most important phase for distributed tracing. Without this, trace IDs exist in logs but are never sent to Zipkin.

### What changes and why

| File changed | What changes | Why |
|-------------|-------------|-----|
| Every `build.gradle` | Add `zipkin-reporter-brave` dependency | This is the library that actually **sends** spans to Zipkin over HTTP |
| Every `application.yml` | Add `management.zipkin.tracing.endpoint` | Tells the exporter where Zipkin is |

### Changes to `build.gradle` — ALL 8 services + root `build.gradle`

#### Root `build.gradle` (changes apply to ALL subprojects)

**File:** `build.gradle` (root, the one with `subprojects { }` block)

**Add to the `dependencies` block inside `subprojects { }`:**

```gradle
// Zipkin reporter — sends spans to Zipkin server via HTTP.
// Without this, micrometer-tracing-bridge-brave generates trace IDs in logs
// but never exports them to any trace UI.
// This must be added because micrometer-tracing-bridge-brave only generates spans;
// the reporter actually delivers them.
implementation 'io.zipkin.reporter2:zipkin-reporter-brave'
```

**Why in root `build.gradle` instead of each individual one?**  
The root file has a `subprojects { dependencies { } }` block. Any dependency added there is inherited by all 8 services automatically. This avoids repeating the same line in 8 separate files.

**Verify:** Check that the `api-gateway/build.gradle` does NOT have `subprojects` (it applies plugins separately). The api-gateway does not inherit from root's subprojects block because it applies its own plugins. Add the line to `api-gateway/build.gradle` individually.

#### Individual add to `api-gateway/build.gradle`

**File:** `api-gateway/build.gradle`

**Add to `dependencies`:**
```gradle
// Zipkin reporter — same reason as subprojects above.
// api-gateway is not covered by root build.gradle's subprojects block.
implementation 'io.zipkin.reporter2:zipkin-reporter-brave'
```

### Changes to `application.yml` — ALL 8 services

**Which files:**
- `user-service/src/main/resources/application.yml`
- `cart-service/src/main/resources/application.yml`
- `order-service/src/main/resources/application.yml`
- `payment-service/src/main/resources/application.yml`
- `invoice-service/src/main/resources/application.yml`
- `inventory-service/src/main/resources/application.yml`
- `delivery-service/src/main/resources/application.yml`
- `api-gateway/src/main/resources/application.yml`

**Add under `management:` in each `application.yml`:**

```yaml
management:
  # ...existing config (health, metrics, prometheus)...
  
  zipkin:
    tracing:
      endpoint: ${ZIPKIN_ENDPOINT:http://zipkin:9411/api/v2/spans}
      # This is the URL where Zipkin receives spans.
      # The default value (after the colon) is for Kubernetes where zipkin is
      # the K8s service name and 9411 is its port.
      # For local development: override with ZIPKIN_ENDPOINT=http://localhost:9411/api/v2/spans

  tracing:
    sampling:
      probability: 1.0  # Already set to 1.0 (100% sampling) — no change needed
```

**Note:** The `management.zipkin.tracing.endpoint` property is how Spring Boot 3.x (Micrometer Tracing 1.x) configures the Zipkin export URL. This is different from the old Spring Cloud Sleuth property (`spring.zipkin.base-url`) used in Spring Boot 2.x. If you see old docs mentioning `spring.zipkin.base-url`, they are for Spring Boot 2.x and do not apply here.

### Add `ZIPKIN_ENDPOINT` to `k8s/configmap.yaml`

**Why:** All deployment YAMLs reference `app-config` ConfigMap. Adding `ZIPKIN_ENDPOINT` there means it is available as an environment variable in every pod automatically.

**Add to `k8s/configmap.yaml`:**

```yaml
data:
  SPRING_KAFKA_BOOTSTRAP_SERVERS: "kafka:9092"
  SPRING_REDIS_HOST: "redis"
  SPRING_REDIS_PORT: "6379"
  SPRING_DATA_REDIS_HOST: "redis"
  SPRING_DATA_REDIS_PORT: "6379"
  ZIPKIN_ENDPOINT: "http://zipkin:9411/api/v2/spans"   ← ADD THIS
```

### How tracing works after this change

1. User calls `POST /api/orders` via gateway.
2. Gateway creates a new `traceId` (e.g. `abc123`) and `spanId` for the gateway span.
3. Gateway forwards request to `order-service` with `b3` propagation headers (`X-B3-TraceId`, `X-B3-SpanId`).
4. `order-service` picks up the `traceId` and creates its own child `spanId`.
5. Both spans are exported to Zipkin at `http://zipkin:9411/api/v2/spans`.
6. In Zipkin UI, search by `traceId=abc123` → see both spans on a timeline.

---

## 13. Phase 7 — Wrap E-Commerce App in a Helm Chart

### Why create a Helm chart for the e-commerce app

Today: `kubectl apply -f k8s/*.yaml` — to change the image tag, you edit `api-gateway-deployment.yaml` manually.

With Helm: `helm upgrade e-commerce helm/e-commerce-chart -f helm/values-dev.yaml` — one command, one values file per environment.

### Helm chart structure to create

```
helm/
  e-commerce-chart/
    Chart.yaml                  ← Chart metadata (name, version, description)
    values.yaml                 ← Default values (dev/Minikube defaults)
    values-dev.yaml             ← Dev environment overrides
    values-prod.yaml            ← Production overrides (different image tags, replicas, etc.)
    templates/
      _helpers.tpl              ← Template helper functions (name, labels)
      namespace.yaml            ← Namespace (templated)
      configmap.yaml            ← ConfigMap (templated)
      secret.yaml               ← Secret (templated)
      mysql-init-configmap.yaml ← MySQL init SQL (templated)
      mysql-deployment.yaml     ← MySQL (templated)
      redis-deployment.yaml     ← Redis (templated)
      kafka-deployment.yaml     ← Kafka (templated)
      api-gateway-deployment.yaml
      user-service-deployment.yaml
      cart-service-deployment.yaml
      order-service-deployment.yaml
      payment-service-deployment.yaml
      invoice-service-deployment.yaml
      inventory-service-deployment.yaml
      delivery-service-deployment.yaml
      hpa.yaml                  ← HPA (templated, enabled/disabled via values)
      ingress.yaml              ← Ingress (templated)
```

---

### File: `helm/e-commerce-chart/Chart.yaml` (NEW)

**Why:** Required by Helm to identify the chart. Contains the chart's name, description, version, and the app version it deploys.

```yaml
apiVersion: v2
name: e-commerce-chart
description: E-Commerce Microservices Platform Helm Chart
type: application

# Chart version — increment when you change the chart (templates, values structure)
version: 0.1.0

# Application version — the version of the e-commerce app being deployed
appVersion: "1.0.0"

keywords:
  - e-commerce
  - microservices
  - spring-boot
  - kubernetes
```

---

### File: `helm/e-commerce-chart/values.yaml` (NEW)

**Why:** This is the central place for all configurable values. Templates reference these using `{{ .Values.<key> }}`. This replaces hardcoded values in the 17 YAML files.

```yaml
# Default values for e-commerce-chart
# These are the development / Minikube defaults.
# Override with -f values-dev.yaml or -f values-prod.yaml

# Namespace where all resources are created
namespace: e-commerce

# Global image settings
image:
  pullPolicy: Never   # Minikube: use locally loaded images. Change to Always in cloud.

# Service image tags — change these when you build new images
images:
  apiGateway: "api-gateway:1.0.3"
  userService: "user-service:1.0.0"
  cartService: "cart-service:1.0.0"
  orderService: "order-service:1.0.0"
  paymentService: "payment-service:1.0.0"
  invoiceService: "invoice-service:1.0.0"
  inventoryService: "inventory-service:1.0.1"
  deliveryService: "delivery-service:1.0.0"

# Replica counts — 1 for Minikube to save RAM
replicas:
  apiGateway: 1
  userService: 1
  cartService: 1
  orderService: 1
  paymentService: 1
  invoiceService: 1
  inventoryService: 1
  deliveryService: 1

# MySQL credentials (loaded from Secret in templates)
mysql:
  username: root
  password: root      # Override with sealed-secret or external secret in production

# Redis config
redis:
  host: redis
  port: "6379"

# Kafka config
kafka:
  bootstrapServers: kafka:9092

# Zipkin endpoint
zipkin:
  endpoint: "http://zipkin:9411/api/v2/spans"

# Auth service issuer URI (required after security implementation)
auth:
  serviceUrl: "http://auth-service:8090"

# HPA settings — disable on low-resource Minikube
hpa:
  enabled: false   # Set to true when metrics-server is running

# Ingress settings
ingress:
  enabled: false   # Set to true when nginx ingress controller is installed
  host: e-commerce.local
```

---

### File: `helm/e-commerce-chart/values-dev.yaml` (NEW)

**Why:** Overrides for local Minikube development. References the locally built image tags.

```yaml
# Development / Minikube overrides
namespace: e-commerce

image:
  pullPolicy: Never

replicas:
  apiGateway: 1
  userService: 1
  cartService: 1
  orderService: 1
  paymentService: 1
  invoiceService: 1
  inventoryService: 1
  deliveryService: 1

hpa:
  enabled: false

ingress:
  enabled: false
```

---

### File: `helm/e-commerce-chart/values-prod.yaml` (NEW)

**Why:** Overrides for a real production or staging environment with a cloud Kubernetes cluster.

```yaml
# Production overrides — higher replicas, real image registry, TLS
namespace: e-commerce

image:
  pullPolicy: Always    # Always pull from registry in production

images:
  apiGateway: "your-registry.io/api-gateway:2.0.0"
  userService: "your-registry.io/user-service:2.0.0"
  # ... other services with production image tags

replicas:
  apiGateway: 3
  userService: 2
  cartService: 2
  orderService: 2
  paymentService: 2
  invoiceService: 1
  inventoryService: 2
  deliveryService: 1

hpa:
  enabled: true

ingress:
  enabled: true
  host: www.your-ecommerce.com
```

---

### File: `helm/e-commerce-chart/templates/_helpers.tpl` (NEW)

**Why:** Reusable template functions used inside other templates (e.g. consistent labels).

```
{{/*
Expand the name of the chart.
*/}}
{{- define "e-commerce.name" -}}
{{- .Chart.Name | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Common labels applied to all resources.
*/}}
{{- define "e-commerce.labels" -}}
helm.sh/chart: {{ .Chart.Name }}-{{ .Chart.Version }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}
```

---

### File: `helm/e-commerce-chart/templates/configmap.yaml` (NEW)

**Why:** Templated version of `k8s/configmap.yaml`. Values come from `values.yaml`.

```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: app-config
  namespace: {{ .Values.namespace }}
data:
  SPRING_KAFKA_BOOTSTRAP_SERVERS: {{ .Values.kafka.bootstrapServers | quote }}
  SPRING_DATA_REDIS_HOST: {{ .Values.redis.host | quote }}
  SPRING_DATA_REDIS_PORT: {{ .Values.redis.port | quote }}
  ZIPKIN_ENDPOINT: {{ .Values.zipkin.endpoint | quote }}
  AUTH_SERVICE_URL: {{ .Values.auth.serviceUrl | quote }}
  AUTH_SERVICE_ISSUER_URI: {{ .Values.auth.serviceUrl | quote }}
```

---

### File: `helm/e-commerce-chart/templates/user-service-deployment.yaml` (NEW — example template)

**Why:** Shows how to convert the existing `k8s/user-service-deployment.yaml` to a Helm template. Image tag, replica count, and namespace come from `values.yaml`.

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: user-service
  namespace: {{ .Values.namespace }}
spec:
  replicas: {{ .Values.replicas.userService }}
  selector:
    matchLabels:
      app: user-service
  template:
    metadata:
      labels:
        app: user-service
      annotations:
        prometheus.io/scrape: "true"
        prometheus.io/path: "/actuator/prometheus"
        prometheus.io/port: "8081"
    spec:
      containers:
        - name: user-service
          image: {{ .Values.images.userService }}
          imagePullPolicy: {{ .Values.image.pullPolicy }}
          # ... rest of container spec same as k8s/user-service-deployment.yaml
          # but namespace references use {{ .Values.namespace }}
          # and image tag uses {{ .Values.images.userService }}
```

**All other service template files follow the same pattern.** Replace hardcoded values with `{{ .Values.* }}` references.

---

### File: `helm/e-commerce-chart/templates/hpa.yaml` (NEW)

**Why:** HPA is disabled on Minikube by default (no metrics-server). The template uses a conditional `if` so it is only rendered when `hpa.enabled: true`.

```yaml
{{- if .Values.hpa.enabled }}
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
metadata:
  name: api-gateway-hpa
  namespace: {{ .Values.namespace }}
spec:
  scaleTargetRef:
    apiVersion: apps/v1
    kind: Deployment
    name: api-gateway
  minReplicas: 1
  maxReplicas: 5
  metrics:
    - type: Resource
      resource:
        name: cpu
        target:
          type: Utilization
          averageUtilization: 70
{{- end }}
```

---

### File: `helm/e-commerce-chart/templates/ingress.yaml` (NEW)

**Why:** Ingress is optional and only rendered when enabled.

```yaml
{{- if .Values.ingress.enabled }}
apiVersion: networking.k8s.io/v1
kind: Ingress
metadata:
  name: e-commerce-ingress
  namespace: {{ .Values.namespace }}
  annotations:
    nginx.ingress.kubernetes.io/rewrite-target: /
spec:
  ingressClassName: nginx
  rules:
    - host: {{ .Values.ingress.host }}
      http:
        paths:
          - path: /
            pathType: Prefix
            backend:
              service:
                name: api-gateway
                port:
                  number: 8080
{{- end }}
```

---

### Helm install commands (for reference — not files)

```bash
# Install for the first time (dev / Minikube)
helm install e-commerce helm/e-commerce-chart \
  --namespace e-commerce \
  --create-namespace \
  --values helm/e-commerce-chart/values-dev.yaml

# Upgrade after changing image tags or values
helm upgrade e-commerce helm/e-commerce-chart \
  --namespace e-commerce \
  --values helm/e-commerce-chart/values-dev.yaml

# Uninstall (removes all resources managed by this release)
helm uninstall e-commerce --namespace e-commerce

# Dry-run to see what would be applied
helm install e-commerce helm/e-commerce-chart \
  --values helm/e-commerce-chart/values-dev.yaml \
  --dry-run --debug
```

---

## 14. Phase 8 — Kubernetes Deployment YAML Updates (Scrape Labels)

These are the changes to existing `k8s/*.yaml` files. All other properties stay the same; only the `annotations` block is added.

### What changes and where

In each deployment YAML, find the `template.metadata.labels` block and add a sibling `annotations` block.

**Current structure in ALL deployment YAMLs:**
```yaml
  template:
    metadata:
      labels:
        app: <service-name>
    spec:
      ...
```

**New structure after adding annotations:**
```yaml
  template:
    metadata:
      labels:
        app: <service-name>
      annotations:                             ← ADD THIS BLOCK
        prometheus.io/scrape: "true"
        prometheus.io/path: "/actuator/prometheus"
        prometheus.io/port: "<port>"           ← port varies per service
    spec:
      ...
```

### Per-file changes

| File | Port to set in annotation |
|------|--------------------------|
| `k8s/api-gateway-deployment.yaml` | `"8080"` |
| `k8s/user-service-deployment.yaml` | `"8081"` |
| `k8s/cart-service-deployment.yaml` | `"8082"` |
| `k8s/order-service-deployment.yaml` | `"8083"` |
| `k8s/payment-service-deployment.yaml` | `"8084"` |
| `k8s/invoice-service-deployment.yaml` | `"8085"` |
| `k8s/inventory-service-deployment.yaml` | `"8086"` |
| `k8s/delivery-service-deployment.yaml` | `"8087"` |

### Also: Enable metrics-server in Minikube

This is a `kubectl` command, not a file change. Required for HPA to function.

```bash
minikube addons enable metrics-server
kubectl get deployment metrics-server -n kube-system  # verify
```

Without this: `kubectl get hpa -n e-commerce` shows `<unknown>` for current CPU.

### Also: Add Zipkin to `k8s/configmap.yaml`

(Already documented in Phase 6 — repeated here for completeness)

Add to `data`:
```yaml
ZIPKIN_ENDPOINT: "http://zipkin:9411/api/v2/spans"
```

---

## 15. Phase 9 — Documentation Updates

### File: `KUBERNETES_DEPLOYMENT_STEPS.md`

**Add new section after Step 6 (HPA/Ingress):**

```markdown
## Step 7: Deploy Observability Stack

### Prerequisites
- Helm installed on your machine
- Helm repos added (prometheus-community, openzipkin)

### 7a: Deploy Prometheus + Grafana
helm install prometheus prometheus-community/kube-prometheus-stack \
  --namespace monitoring \
  --create-namespace \
  --values helm/monitoring-values.yaml

### 7b: Deploy Zipkin
kubectl apply -f k8s/zipkin-deployment.yaml

### 7c: Apply Grafana dashboards
kubectl apply -f helm/grafana-dashboards/grafana-dashboard-configmap.yaml

### 7d: Enable metrics-server (Minikube only)
minikube addons enable metrics-server

### 7e: Access UIs
kubectl port-forward svc/prometheus-grafana 3000:80 -n monitoring
# Grafana: http://localhost:3000  (admin / admin)

kubectl port-forward svc/prometheus-operated 9090:9090 -n monitoring
# Prometheus: http://localhost:9090

kubectl port-forward svc/zipkin 9411:9411 -n e-commerce
# Zipkin: http://localhost:9411
```

**Update pre-flight checklist:** Add Helm installed, monitoring namespace created, `metrics-server` enabled.

**Update E2E checklist:** Add Prometheus targets showing all 8 services as UP, Grafana dashboards loading, Zipkin UI accessible.

---

### File: `Debug_patterns.md`

**Add Pattern 20 — Observability (Metrics + Traces)**

This section should contain:
- How to verify Prometheus scrape is working (`/api/v1/targets` on Prometheus UI — all 8 services should be `UP`)
- How to query PromQL to check request rates during E2E run
- How to open Zipkin, search by traceId (copy from service logs), and see the span waterfall
- Common PromQL queries for the e-commerce checkout:
  - Request rate: `rate(http_server_requests_seconds_count[1m])`
  - Error rate: `rate(http_server_requests_seconds_count{status=~"5.."}[1m])`
  - JVM heap: `jvm_memory_used_bytes{area="heap"}`
  - Circuit breaker open: `resilience4j_circuitbreaker_state`
  - HPA current replicas: `kube_horizontalpodautoscaler_status_current_replicas`

---

### File: `API_COLLECTION.md`

**Add monitoring access section:**

| Tool | Local URL | Credentials | Notes |
|------|-----------|-------------|-------|
| Prometheus | `http://localhost:9090` | None | port-forward from monitoring ns |
| Grafana | `http://localhost:3000` | admin / admin | port-forward from monitoring ns |
| Zipkin | `http://localhost:9411` | None | port-forward from e-commerce ns |

---

## 16. File Change Summary (All Files)

Everything you need to do, in a single reference table. Nothing has been changed yet.

| # | File | Change Type | What Changes |
|---|------|-------------|--------------|
| 1 | `helm/monitoring-values.yaml` | **CREATE** | Prometheus + Grafana Helm values with static scrape config for all 8 services |
| 2 | `helm/grafana-dashboards/service-overview-dashboard.json` | **CREATE** | Service Overview (RED) dashboard JSON |
| 3 | `helm/grafana-dashboards/jvm-health-dashboard.json` | **CREATE** | JVM health metrics dashboard JSON |
| 4 | `helm/grafana-dashboards/checkout-funnel-dashboard.json` | **CREATE** | Checkout funnel business dashboard JSON |
| 5 | `helm/grafana-dashboards/grafana-dashboard-configmap.yaml` | **CREATE** | ConfigMap wrapping all 3 dashboard JSONs with `grafana_dashboard: "1"` label |
| 6 | `k8s/zipkin-deployment.yaml` | **CREATE** | Zipkin Deployment + Service in `e-commerce` namespace |
| 7 | `helm/e-commerce-chart/Chart.yaml` | **CREATE** | Helm chart metadata |
| 8 | `helm/e-commerce-chart/values.yaml` | **CREATE** | Default Helm values (dev/Minikube) |
| 9 | `helm/e-commerce-chart/values-dev.yaml` | **CREATE** | Dev environment overrides |
| 10 | `helm/e-commerce-chart/values-prod.yaml` | **CREATE** | Production environment overrides |
| 11 | `helm/e-commerce-chart/templates/_helpers.tpl` | **CREATE** | Helm helper functions |
| 12 | `helm/e-commerce-chart/templates/configmap.yaml` | **CREATE** | Templated ConfigMap |
| 13 | `helm/e-commerce-chart/templates/secret.yaml` | **CREATE** | Templated Secret |
| 14 | `helm/e-commerce-chart/templates/namespace.yaml` | **CREATE** | Templated Namespace |
| 15 | `helm/e-commerce-chart/templates/mysql-deployment.yaml` | **CREATE** | Templated MySQL |
| 16 | `helm/e-commerce-chart/templates/redis-deployment.yaml` | **CREATE** | Templated Redis |
| 17 | `helm/e-commerce-chart/templates/kafka-deployment.yaml` | **CREATE** | Templated Kafka |
| 18 | `helm/e-commerce-chart/templates/api-gateway-deployment.yaml` | **CREATE** | Templated api-gateway |
| 19 | `helm/e-commerce-chart/templates/user-service-deployment.yaml` | **CREATE** | Templated user-service |
| 20 | `helm/e-commerce-chart/templates/cart-service-deployment.yaml` | **CREATE** | Templated cart-service |
| 21 | `helm/e-commerce-chart/templates/order-service-deployment.yaml` | **CREATE** | Templated order-service |
| 22 | `helm/e-commerce-chart/templates/payment-service-deployment.yaml` | **CREATE** | Templated payment-service |
| 23 | `helm/e-commerce-chart/templates/invoice-service-deployment.yaml` | **CREATE** | Templated invoice-service |
| 24 | `helm/e-commerce-chart/templates/inventory-service-deployment.yaml` | **CREATE** | Templated inventory-service |
| 25 | `helm/e-commerce-chart/templates/delivery-service-deployment.yaml` | **CREATE** | Templated delivery-service |
| 26 | `helm/e-commerce-chart/templates/hpa.yaml` | **CREATE** | Templated HPA (conditional on `hpa.enabled`) |
| 27 | `helm/e-commerce-chart/templates/ingress.yaml` | **CREATE** | Templated Ingress (conditional on `ingress.enabled`) |
| 28 | `helm/e-commerce-chart/templates/mysql-init-configmap.yaml` | **CREATE** | Templated MySQL init SQL |
| 29 | `build.gradle` (root) | **MODIFY** | Add `io.zipkin.reporter2:zipkin-reporter-brave` to subprojects dependencies |
| 30 | `api-gateway/build.gradle` | **MODIFY** | Add `io.zipkin.reporter2:zipkin-reporter-brave` (not in subprojects block) |
| 31 | `user-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 32 | `cart-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 33 | `order-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 34 | `payment-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 35 | `invoice-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 36 | `inventory-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 37 | `delivery-service/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 38 | `api-gateway/src/main/resources/application.yml` | **MODIFY** | Add `management.zipkin.tracing.endpoint` |
| 39 | `k8s/api-gateway-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8080) |
| 40 | `k8s/user-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8081) |
| 41 | `k8s/cart-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8082) |
| 42 | `k8s/order-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8083) |
| 43 | `k8s/payment-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8084) |
| 44 | `k8s/invoice-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8085) |
| 45 | `k8s/inventory-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8086) |
| 46 | `k8s/delivery-service-deployment.yaml` | **MODIFY** | Add Prometheus scrape annotations (port 8087) |
| 47 | `k8s/configmap.yaml` | **MODIFY** | Add `ZIPKIN_ENDPOINT`, `AUTH_SERVICE_URL`, `AUTH_SERVICE_ISSUER_URI` |
| 48 | `KUBERNETES_DEPLOYMENT_STEPS.md` | **MODIFY** | Add Step 7 (monitoring deploy) and updated checklist |
| 49 | `Debug_patterns.md` | **MODIFY** | Add Pattern 20 — Observability |
| 50 | `API_COLLECTION.md` | **MODIFY** | Add monitoring access table |

**Count:** 28 new files, 22 modified files — 50 total changes.

---

## 17. Ports and Access Reference

After full implementation, this is the complete picture of what is accessible via port-forward.

| Tool | Namespace | Service | Local port | K8s port | Port-forward command |
|------|-----------|---------|------------|---------|----------------------|
| API Gateway | e-commerce | api-gateway | 8080 | 8080 | `kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce` |
| User Service | e-commerce | user-service | 8081 | 8081 | `kubectl port-forward svc/user-service 8081:8081 -n e-commerce` |
| Cart Service | e-commerce | cart-service | 8082 | 8082 | `kubectl port-forward svc/cart-service 8082:8082 -n e-commerce` |
| Order Service | e-commerce | order-service | 8083 | 8083 | `kubectl port-forward svc/order-service 8083:8083 -n e-commerce` |
| Payment Service | e-commerce | payment-service | 8084 | 8084 | `kubectl port-forward svc/payment-service 8084:8084 -n e-commerce` |
| Invoice Service | e-commerce | invoice-service | 8085 | 8085 | `kubectl port-forward svc/invoice-service 8085:8085 -n e-commerce` |
| Inventory Service | e-commerce | inventory-service | 8086 | 8086 | `kubectl port-forward svc/inventory-service 8086:8086 -n e-commerce` |
| Delivery Service | e-commerce | delivery-service | 8087 | 8087 | `kubectl port-forward svc/delivery-service 8087:8087 -n e-commerce` |
| Zipkin | e-commerce | zipkin | 9411 | 9411 | `kubectl port-forward svc/zipkin 9411:9411 -n e-commerce` |
| Prometheus | monitoring | prometheus-operated | 9090 | 9090 | `kubectl port-forward svc/prometheus-operated 9090:9090 -n monitoring` |
| Grafana | monitoring | prometheus-grafana | 3000 | 80 | `kubectl port-forward svc/prometheus-grafana 3000:80 -n monitoring` |
| MySQL | e-commerce | mysql | 3306 | 3306 | `kubectl port-forward svc/mysql 3306:3306 -n e-commerce` |
| Redis | e-commerce | redis | 6379 | 6379 | `kubectl port-forward svc/redis 6379:6379 -n e-commerce` |

---

## 18. Common Mistakes to Avoid

| Mistake | Why it breaks | Prevention |
|---------|--------------|------------|
| Running `helm install` with wrong namespace | Prometheus installs into `e-commerce` instead of `monitoring`, mixing with business services | Always pass `--namespace monitoring --create-namespace` |
| Using `spring.zipkin.base-url` in `application.yml` | This is Spring Boot 2.x / Sleuth syntax; ignored in Spring Boot 3.x | Use `management.zipkin.tracing.endpoint` only |
| Forgetting `zipkin-reporter-brave` in `build.gradle` | Traces generated but never sent; Zipkin UI stays empty | Add to root `build.gradle` subprojects AND api-gateway separately |
| Prometheus scrape target shows `DOWN` | Usually means the service pod is not running or the port/path is wrong | Check annotations match the actual containerPort; check `/actuator/prometheus` is accessible |
| Grafana dashboard shows "No data" | Either Prometheus is not scraping, or the PromQL query does not match actual metric label names | First verify in Prometheus UI (`/graph`) that the metric exists, then copy to Grafana |
| HPA still shows `<unknown>` after enabling metrics-server | metrics-server takes ~2 min to warm up; or RBAC is missing | Wait after enabling addon; run `kubectl top pods -n e-commerce` to verify metrics-server works |
| `helm upgrade` without `-f values.yaml` | Helm uses chart defaults, not your custom values — config gets reset | Always pass `-f values-dev.yaml` or `-f values-prod.yaml` on every install and upgrade |
| Wrong Grafana port-forward | `prometheus-grafana` service exposes port 80 (HTTP), not 3000 | Use `3000:80` not `3000:3000` in port-forward command |
| Zipkin pod restarts and traces disappear | In-memory storage — all data lost on restart | Acceptable for dev. For persistence: set `STORAGE_TYPE=mysql` in zipkin deployment env vars |
| Helm chart templates and plain `k8s/*.yaml` both applied | Duplicate resources conflict | Once Helm chart is ready, use ONLY `helm install`, not `kubectl apply -f k8s/` for the same resources |

---

## 19. Verification Checklist

After completing each phase, verify before moving to the next.

### Phase 2: Prometheus + Grafana (Helm install)

- [ ] `kubectl get pods -n monitoring` — all pods Running
- [ ] `kubectl get svc -n monitoring` — `prometheus-grafana`, `prometheus-operated`, `alertmanager-operated` listed
- [ ] Grafana accessible at `http://localhost:3000` after port-forward
- [ ] Grafana login with `admin`/`admin` works
- [ ] Grafana → Configuration → Data Sources → Prometheus shows green "Data source is working"

### Phase 3: Prometheus scraping

- [ ] Prometheus UI at `http://localhost:9090` → Status → Targets
- [ ] All 8 services listed under job `spring-boot-services`
- [ ] All 8 services show state `UP` (not `DOWN` or `UNKNOWN`)
- [ ] PromQL query `http_server_requests_seconds_count` returns results for each service

### Phase 4: Grafana dashboards

- [ ] `kubectl apply -f helm/grafana-dashboards/grafana-dashboard-configmap.yaml` — no error
- [ ] Grafana → Dashboards → Browse — three dashboards listed (Service Overview, JVM Health, Checkout Funnel)
- [ ] Panels in Service Overview dashboard show data after running E2E steps 2–8

### Phase 5 + 6: Zipkin tracing

- [ ] `kubectl get pods -n e-commerce` — `zipkin` pod Running
- [ ] Zipkin UI at `http://localhost:9411` accessible
- [ ] Run E2E steps 2–8 (Postman)
- [ ] `kubectl logs deployment/order-service -n e-commerce` — log line contains `[order-service,<traceId>,<spanId>]`
- [ ] Copy `traceId` from logs, paste into Zipkin UI search — trace found
- [ ] Trace shows spans from gateway AND the downstream service

### Phase 7: Helm chart for e-commerce

- [ ] `helm lint helm/e-commerce-chart` — no errors
- [ ] `helm install e-commerce helm/e-commerce-chart --dry-run --debug` — renders all templates without error
- [ ] `helm install e-commerce helm/e-commerce-chart -f values-dev.yaml -n e-commerce` — all pods come up
- [ ] `helm list -n e-commerce` — shows the release
- [ ] `helm upgrade e-commerce helm/e-commerce-chart -f values-dev.yaml -n e-commerce --set images.userService=user-service:1.0.1` — rolling update works

### Phase 8: HPA with metrics-server

- [ ] `minikube addons list` — `metrics-server: enabled`
- [ ] `kubectl top pods -n e-commerce` — shows CPU/memory for all pods
- [ ] `kubectl get hpa -n e-commerce` — CURRENT column shows actual values (not `<unknown>`)

---

## Relationship to Other Plans

| Document | Relationship |
|----------|-------------|
| `SECURITY_IMPLEMENTATION_PLAN.md` | After security: Zipkin traces will include auth-service spans; Prometheus will scrape auth-service (add as scrape target in `monitoring-values.yaml`) |
| `KUBERNETES_DEPLOYMENT_STEPS.md` | Extends Step 6 with Step 7 (monitoring deploy) |
| `Debug_patterns.md` | New Pattern 20 documents PromQL queries + Zipkin trace search |
| `LOAD_TESTING_GUIDE.md` | Load tests are more useful once Grafana dashboards show real-time RED metrics |
| `SCALING_TO_1000_USERS.md` | HPA effectiveness visible in Grafana with metrics-server running |
| `RoadMap.md` | Marks Week 2 deliverables (Grafana dashboard, one trace in Zipkin) as implementation-ready |

---

*Document version: 1.0 — May 2026. No code has been changed. Implement phase by phase.*
