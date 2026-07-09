<div align="center">

# ⚓ Helm Setup Plan — E-Commerce Platform

### *From Docker Compose → Kind → Kubernetes → Helm-managed deployments*

<br/>

| Document | Version | Target environment |
|:--------:|:-------:|:------------------:|
| `docs/HELM_SETUP_PLAN.md` | **1.0** | **Kind** (`e-commerce` cluster) + local dev |

<br/>

<span style="background:#1e3a5f;color:#7dd3fc;padding:4px 12px;border-radius:6px;font-weight:600">📦 Docker</span>
<span style="background:#14532d;color:#86efac;padding:4px 12px;border-radius:6px;font-weight:600">☸️ Kubernetes</span>
<span style="background:#4c1d95;color:#c4b5fd;padding:4px 12px;border-radius:6px;font-weight:600">🐳 Kind</span>
<span style="background:#7c2d12;color:#fdba74;padding:4px 12px;border-radius:6px;font-weight:600">⚓ Helm 3</span>

</div>

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [What Is Helm?](#2-what-is-helm)
3. [Where & When to Use Helm](#3-where--when-to-use-helm)
4. [How Docker, Kind, Kubernetes & Helm Fit Together](#4-how-docker-kind-kubernetes--helm-fit-together)
5. [Current State of This Repository](#5-current-state-of-this-repository)
6. [Target Architecture with Helm](#6-target-architecture-with-helm)
7. [Prerequisites & Tool Installation](#7-prerequisites--tool-installation)
8. [Phase 1 — Docker & Kind Cluster](#8-phase-1--docker--kind-cluster)
9. [Phase 2 — Install & Configure Helm](#9-phase-2--install--configure-helm)
10. [Phase 3 — Helm Chart Structure for E-Commerce](#10-phase-3--helm-chart-structure-for-e-commerce)
11. [Phase 4 — Deploy with Helm on Kind](#11-phase-4--deploy-with-helm-on-kind)
12. [Phase 5 — Observability via Helm Charts](#12-phase-5--observability-via-helm-charts)
13. [Environment Values Strategy](#13-environment-values-strategy)
14. [Day-2 Operations](#14-day-2-operations)
15. [Migration Path from `k8s/*.yaml`](#15-migration-path-from-k8syaml)
16. [Verification Checklist](#16-verification-checklist)
17. [Troubleshooting](#17-troubleshooting)
18. [Quick Reference](#18-quick-reference)

---

## 1. Executive Summary

> <span style="color:#22d3ee">**Goal:**</span> Use **Helm 3** to deploy and manage the full e-commerce stack on a **Kind** Kubernetes cluster — replacing repetitive `kubectl apply -f` runs with versioned, configurable **Helm releases**.

| Today | With Helm |
|-------|-----------|
| 30+ flat YAML files in `k8s/` | One umbrella chart + subcharts |
| Manual ordered deploy via `deploy.ps1` | `helm upgrade --install` with dependency ordering |
| Hard-coded image tags (`order-service:1.0.0`) | `values.yaml` per environment |
| No Prometheus/Grafana on K8s | `kube-prometheus-stack` Helm chart |
| Duplicate config across services | Shared templates + `values-dev.yaml` |

**Recommended rollout:** Kind (local) → Helm charts validated → same charts reused on cloud K8s (EKS/GKE/AKS) later.

---

## 2. What Is Helm?

<div style="border-left:4px solid #a78bfa;padding:12px 16px;background:#1e1b4b33;border-radius:0 8px 8px 0">

**Helm** is the **package manager for Kubernetes**. It bundles Kubernetes manifests into a **Chart** — a versioned, templated package you install as a **Release**.

</div>

### Core concepts

| Concept | Analogy | In this project |
|---------|---------|-----------------|
| **Chart** | `.deb` / npm package | `helm/ecommerce/` — all microservices + infra |
| **Release** | Installed app instance | `helm install ecommerce` → release name `ecommerce` |
| **Values** | Config file | `values-kind.yaml` — image tag, replicas, Kafka URL |
| **Template** | Parameterized YAML | `templates/order-service-deployment.yaml` |
| **Repository** | App store | `prometheus-community`, `bitnami`, local `file://` |

### What Helm does under the hood

```mermaid
flowchart LR
    subgraph inputs [Inputs]
        V[values.yaml]
        C[Chart templates]
    end
    subgraph helm [Helm CLI]
        R[helm template / install]
    end
    subgraph k8s [Kubernetes]
        P[Pods]
        S[Services]
        I[Ingress]
        H[HPA]
    end
    V --> R
    C --> R
    R -->|rendered manifests| k8s
```

1. Reads **values** + **templates**
2. Renders final YAML (Go templates)
3. Sends to Kubernetes API
4. Tracks **release revision history** (`helm history`, `helm rollback`)

---

## 3. Where & When to Use Helm

### ✅ Use Helm when…

| Scenario | Why Helm helps |
|----------|----------------|
| **Multiple environments** (Kind dev, staging, prod) | One chart, different `values-*.yaml` |
| **Many similar services** (10+ microservices) | Shared deployment template, DRY |
| **Third-party stacks** (Prometheus, Kafka, NGINX Ingress) | Official community charts, battle-tested |
| **Repeatable CI/CD** (Jenkins → K8s) | `helm upgrade --install --atomic --wait` |
| **Rollbacks** | `helm rollback ecommerce 3` in seconds |
| **Dependency ordering** | Chart `dependencies` in `Chart.yaml` |

### ⛔ Skip Helm when…

| Scenario | Better alternative |
|----------|-------------------|
| **Single-container local dev** | `docker compose up` (already in this repo) |
| **One-off debugging** | `kubectl apply -f` / `kubectl port-forward` |
| **Learning K8s basics** | Plain YAML in `k8s/` first (you already have this) |
| **Tiny project (1–2 manifests)** | Helm overhead not worth it |

### Where Helm fits in *this* e-commerce project

```mermaid
flowchart TB
    subgraph dev [Local development]
        DC[docker-compose.yml]
        DC -->|fast iteration| DEV[Developer laptop]
    end
    subgraph k8s_local [Local Kubernetes]
        KIND[kind cluster e-commerce]
        HELM[Helm releases]
        KIND --> HELM
    end
    subgraph cicd [CI/CD]
        JENKINS[Jenkins pipeline]
        JENKINS -->|helm upgrade| KIND
    end
    DEV -.->|integration test| KIND
```

| Layer | Tool | Purpose |
|-------|------|---------|
| **Build** | Docker + Gradle | Create JARs and container images |
| **Runtime (dev)** | Docker Compose | Full stack on laptop without K8s |
| **Runtime (K8s)** | Kind | Lightweight local cluster in Docker |
| **Deploy (K8s)** | **Helm** | Install, upgrade, rollback the stack |
| **Ingress** | NGINX Ingress Controller (Helm) | `e-commerce.local` on port **9080** |

---

## 4. How Docker, Kind, Kubernetes & Helm Fit Together

### The stack explained

```
┌─────────────────────────────────────────────────────────────────┐
│  Your machine (Windows)                                         │
│  ┌──────────────┐    ┌──────────────────────────────────────┐  │
│  │ Docker Desktop│───▶│ kind node container (K8s control plane)│  │
│  │              │    │  + worker loads your app images       │  │
│  └──────────────┘    └──────────────────────────────────────┘  │
│         ▲                        ▲                              │
│         │ build images           │ kubectl / helm talks here     │
│  ┌──────┴───────┐         ┌──────┴──────┐                       │
│  │ docker build │         │ helm install │                       │
│  └──────────────┘         └─────────────┘                       │
└─────────────────────────────────────────────────────────────────┘
```

| Component | Role | Repo artifact |
|-----------|------|---------------|
| **Docker** | Builds images (`order-service:1.0.0`), runs Kind nodes | `*/Dockerfile`, `docker-compose.yml` |
| **Kind** | K8s cluster inside Docker — no cloud needed | `k8s/kind-config.yaml`, `scripts/kind-setup.ps1` |
| **Kubernetes** | Orchestrates pods, services, ingress | Cluster API (via `kubectl`) |
| **Helm** | Packages and deploys manifests as releases | `helm/ecommerce/` *(planned)* |

### Port map (avoid conflicts)

| Service | Docker Compose | Kind (host) |
|---------|----------------|-------------|
| API Gateway | `8080` | port-forward or Ingress `9080` |
| Frontend | `4200` | Ingress `http://e-commerce.local:9080` |
| MySQL | `3306` | Cluster-internal only |
| Kafka | `9092` | Cluster-internal only |

> <span style="color:#fbbf24">**Note:**</span> Kind maps host port **9080 → 80** on the ingress controller (`k8s/kind-config.yaml`) so it does not clash with Docker Compose on `8080`.

---

## 5. Current State of This Repository

### What exists today

| Area | Status | Location |
|------|--------|----------|
| Docker Compose (full dev stack) | ✅ Ready | `docker-compose.yml` |
| Plain K8s manifests | ✅ Ready | `k8s/*.yaml` (35 files) |
| Kind cluster config | ✅ Ready | `k8s/kind-config.yaml` |
| Kind setup script | ✅ Ready | `scripts/kind-setup.ps1` |
| Image load script | ✅ Ready | `scripts/kind-load-images.ps1` |
| Ordered deploy script | ✅ Ready | `k8s/deploy.ps1` |
| **Helm charts** | ⬜ **Not yet created** | — |
| Prometheus/Grafana on K8s | ⬜ Missing (Docker only) | `docker/prometheus/` |
| Helm install in CI | ⬜ Pending | `OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md` |

### Services to package in Helm

| Tier | Components |
|------|------------|
| **Infrastructure** | MySQL, Redis, Kafka, Zookeeper |
| **Microservices** | auth, user, cart, order, payment, invoice, inventory, delivery, notification |
| **Edge** | api-gateway, frontend (`ecommerce-ui`) |
| **Observability** | Zipkin *(manifest exists)*, Prometheus + Grafana *(via Helm)* |
| **Optional** | Splunk, Fluent Bit, HPA, Ingress |

---

## 6. Target Architecture with Helm

### Proposed chart layout

```
helm/
├── ecommerce/                    # Umbrella chart (main release)
│   ├── Chart.yaml
│   ├── values.yaml               # defaults
│   ├── values-kind.yaml          # Kind-specific overrides
│   ├── values-docker-registry.yaml
│   └── charts/
│       ├── infrastructure/       # mysql, redis, kafka
│       ├── microservices/        # all Spring Boot services
│       ├── gateway/              # api-gateway + frontend
│       └── observability/        # zipkin; or external chart deps
└── README.md
```

### Release topology on Kind

```mermaid
flowchart TB
    subgraph ns_obs [namespace: observability]
        PROM[Prometheus]
        GRAF[Grafana]
    end
    subgraph ns_ingress [namespace: ingress-nginx]
        NGX[NGINX Ingress Controller]
    end
    subgraph ns_app [namespace: e-commerce]
        GW[api-gateway]
        UI[ecommerce-ui]
        OS[order-service]
        PS[payment-service]
        MY[(MySQL)]
        KF{{Kafka}}
        RD[(Redis)]
    end
    HELM[Helm release: ecommerce] --> ns_app
    HELM_OBS[Helm release: kube-prometheus-stack] --> ns_obs
    HELM_ING[Helm release: ingress-nginx] --> ns_ingress
    NGX -->|e-commerce.local:9080| UI
    UI --> GW
    GW --> OS
    OS --> KF
    PS --> KF
    OS --> MY
```

### Helm dependency order (mirrors `deploy.ps1`)

| Order | Phase | Chart section |
|:-----:|-------|---------------|
| 1 | Secrets + ConfigMaps | `templates/secrets.yaml`, `configmap.yaml` |
| 2 | MySQL → Redis → Kafka/ZK | `infrastructure` subchart |
| 3 | Microservices (auth first) | `microservices` subchart |
| 4 | API Gateway + Frontend | `gateway` subchart |
| 5 | Ingress + HPA | `templates/ingress.yaml`, `hpa.yaml` |
| 6 | Observability | Separate Helm release (recommended) |

---

## 7. Prerequisites & Tool Installation

### Required versions

| Tool | Minimum | Verify command |
|------|---------|----------------|
| Docker Desktop | 20.10+ | `docker version` |
| kubectl | 1.24+ | `kubectl version --client` |
| Kind | 0.20+ | `kind version` |
| **Helm** | **3.12+** | `helm version` |
| Gradle | 8+ | `gradle --version` *(image builds)* |

### Install Helm on Windows

<details>
<summary><strong>Option A — Chocolatey (recommended)</strong></summary>

```powershell
choco install kubernetes-helm -y
helm version
```

</details>

<details>
<summary><strong>Option B — winget</strong></summary>

```powershell
winget install Helm.Helm
helm version
```

</details>

<details>
<summary><strong>Option C — Manual download</strong></summary>

1. Download from [https://helm.sh/docs/intro/install/](https://helm.sh/docs/intro/install/)
2. Extract `helm.exe` to `%USERPROFILE%\bin`
3. Add to PATH

</details>

### Post-install Helm setup

```powershell
# Add common chart repositories
helm repo add ingress-nginx https://kubernetes.github.io/ingress-nginx
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo add bitnami https://charts.bitnami.com/bitnami
helm repo update

# Verify repos
helm repo list
```

---

## 8. Phase 1 — Docker & Kind Cluster

### Step 1.1 — Start Docker Desktop

```powershell
docker info
# Must show Server running — Kind nodes are Docker containers
```

### Step 1.2 — Create Kind cluster

```powershell
cd c:\D-drive\practice\e-commorace-app
.\scripts\kind-setup.ps1
```

| What it does | Detail |
|--------------|--------|
| Creates cluster | Name: `e-commerce` |
| Config file | `k8s/kind-config.yaml` |
| Ingress ready | Label `ingress-ready=true` on control-plane |
| Host access | Port **9080** → ingress port 80 |
| kubectl context | `kind-e-commerce` |

### Step 1.3 — Build & load images into Kind

> Kind clusters **do not** see images on your host Docker daemon unless you **load** them.

```powershell
.\scripts\kind-load-images.ps1 1.0.0
```

This builds and loads:

`auth-service`, `user-service`, `cart-service`, `order-service`, `payment-service`, `invoice-service`, `inventory-service`, `delivery-service`, `notification-service`, `api-gateway`, `frontend`

### Step 1.4 — Verify cluster

```powershell
kubectl config use-context kind-e-commerce
kubectl get nodes
kubectl cluster-info
```

Expected:

```
NAME                       STATUS   ROLES           AGE   VERSION
e-commerce-control-plane   Ready    control-plane   ...   v1.x.x
```

---

## 9. Phase 2 — Install & Configure Helm

### Step 2.1 — Install NGINX Ingress (required for `ingress.yaml`)

```powershell
helm upgrade --install ingress-nginx ingress-nginx/ingress-nginx `
  --namespace ingress-nginx `
  --create-namespace `
  --set controller.service.type=NodePort `
  --wait
```

### Step 2.2 — Map local hostname

Add to `C:\Windows\System32\drivers\etc\hosts`:

```
127.0.0.1  e-commerce.local
```

### Step 2.3 — Confirm ingress controller

```powershell
kubectl get pods -n ingress-nginx
kubectl get svc -n ingress-nginx
```

Access UI after app deploy: **http://e-commerce.local:9080**

---

## 10. Phase 3 — Helm Chart Structure for E-Commerce

### Step 3.1 — Scaffold the umbrella chart

```powershell
mkdir helm\ecommerce
cd helm\ecommerce
helm create ecommerce
# Then replace boilerplate with project-specific templates
```

### Step 3.2 — Key `Chart.yaml`

```yaml
apiVersion: v2
name: ecommerce
description: E-Commerce microservices platform
type: application
version: 0.1.0
appVersion: "1.0.0"
dependencies:
  - name: ingress-nginx
    version: "4.x.x"
    repository: https://kubernetes.github.io/ingress-nginx
    condition: ingress.enabled
```

### Step 3.3 — Example `values-kind.yaml` (critical overrides)

```yaml
global:
  namespace: e-commerce
  imageRegistry: ""          # empty = local images loaded into Kind
  imageTag: "1.0.0"
  imagePullPolicy: IfNotPresent

infrastructure:
  mysql:
    enabled: true
    rootPassword: root       # dev only — use secrets in prod
  redis:
    enabled: true
  kafka:
    enabled: true

microservices:
  order-service:
    enabled: true
    replicas: 1
    port: 8083
    resources:
      requests: { memory: "512Mi", cpu: "250m" }
  payment-service:
    enabled: true
    replicas: 1
    port: 8084
  # ... repeat pattern for all services

gateway:
  apiGateway:
    enabled: true
    port: 8080
  frontend:
    enabled: true

ingress:
  enabled: true
  host: e-commerce.local
  className: nginx

config:
  kafkaBootstrapServers: "kafka:9092"
  redisHost: "redis"
  zipkinEndpoint: "http://zipkin:9411/api/v2/spans"
  authServiceUrl: "http://auth-service:8090"

hpa:
  enabled: false             # enable on cloud clusters
```

### Step 3.4 — Template pattern (DRY microservice deploy)

Instead of 10 nearly identical files in `k8s/`, one template:

```yaml
# templates/microservice-deployment.yaml
{{- range $name, $svc := .Values.microservices }}
{{- if $svc.enabled }}
apiVersion: apps/v1
kind: Deployment
metadata:
  name: {{ $name }}
  namespace: {{ $.Values.global.namespace }}
spec:
  replicas: {{ $svc.replicas }}
  selector:
    matchLabels:
      app: {{ $name }}
  template:
    metadata:
      labels:
        app: {{ $name }}
        prometheus.io/scrape: "true"
    spec:
      initContainers:
        - name: wait-for-mysql
          image: busybox:1.28
          command: ['sh', '-c', 'until nc -zv mysql 3306; do sleep 2; done']
      containers:
        - name: {{ $name }}
          image: "{{ $name }}:{{ $.Values.global.imageTag }}"
          imagePullPolicy: {{ $.Values.global.imagePullPolicy }}
          ports:
            - containerPort: {{ $svc.port }}
          envFrom:
            - configMapRef:
                name: app-config
            - secretRef:
                name: app-secrets
{{- end }}
{{- end }}
```

### Step 3.5 — Migrate existing manifests

| Source file | Helm destination |
|-------------|------------------|
| `k8s/secret.yaml` | `templates/secrets.yaml` + `values` (SealedSecrets for prod) |
| `k8s/configmap.yaml` | `templates/configmap.yaml` |
| `k8s/mysql-deployment.yaml` | `charts/infrastructure/templates/mysql.yaml` |
| `k8s/*-service-deployment.yaml` | `templates/microservice-deployment.yaml` (loop) |
| `k8s/ingress.yaml` | `templates/ingress.yaml` |
| `k8s/hpa.yaml` | `templates/hpa.yaml` (conditional) |

---

## 11. Phase 4 — Deploy with Helm on Kind

### Full deployment workflow

```mermaid
sequenceDiagram
    participant Dev as Developer
    participant Docker as Docker
    participant Kind as Kind cluster
    participant Helm as Helm CLI
    participant K8s as Kubernetes

    Dev->>Docker: docker build (or kind-load-images.ps1)
    Docker->>Kind: kind load docker-image
    Dev->>Helm: helm upgrade --install ecommerce
    Helm->>K8s: apply rendered manifests
    K8s->>Kind: schedule pods
    Dev->>K8s: kubectl get pods -n e-commerce
```

### Commands (once chart exists)

```powershell
# 1. Context
kubectl config use-context kind-e-commerce

# 2. Load images (after code changes)
.\scripts\kind-load-images.ps1 1.0.0

# 3. Lint chart
helm lint helm/ecommerce

# 4. Dry-run — inspect rendered YAML without applying
helm upgrade --install ecommerce helm/ecommerce `
  -f helm/ecommerce/values-kind.yaml `
  --namespace e-commerce `
  --create-namespace `
  --dry-run --debug

# 5. Install / upgrade
helm upgrade --install ecommerce helm/ecommerce `
  -f helm/ecommerce/values-kind.yaml `
  --namespace e-commerce `
  --create-namespace `
  --atomic `
  --wait `
  --timeout 15m

# 6. Verify
kubectl get pods -n e-commerce
helm list -n e-commerce
helm status ecommerce -n e-commerce
```

### Upgrade after image tag change

```powershell
.\scripts\kind-load-images.ps1 1.0.1

helm upgrade ecommerce helm/ecommerce `
  -f helm/ecommerce/values-kind.yaml `
  --namespace e-commerce `
  --set global.imageTag=1.0.1 `
  --wait
```

### Rollback

```powershell
helm history ecommerce -n e-commerce
helm rollback ecommerce 2 -n e-commerce
```

---

## 12. Phase 5 — Observability via Helm Charts

> Complements existing Docker Compose Prometheus/Grafana with a **Kubernetes-native** stack.

### Install kube-prometheus-stack

```powershell
helm upgrade --install monitoring prometheus-community/kube-prometheus-stack `
  --namespace observability `
  --create-namespace `
  -f helm/observability/values-kind.yaml `
  --wait
```

### Example scrape config snippet (`values-kind.yaml`)

```yaml
prometheus:
  prometheusSpec:
    serviceMonitorSelectorNilUsesHelmValues: false
    podMonitorSelectorNilUsesHelmValues: false
    additionalScrapeConfigs:
      - job_name: ecommerce-spring
        metrics_path: /actuator/prometheus
        kubernetes_sd_configs:
          - role: pod
            namespaces:
              names: [e-commerce]
        relabel_configs:
          - source_labels: [__meta_kubernetes_pod_annotation_prometheus_io_scrape]
            action: keep
            regex: true
```

### Access Grafana on Kind

```powershell
kubectl port-forward svc/monitoring-grafana 3000:80 -n observability
# http://localhost:3000  (default user: admin / see chart notes)
```

| Pillar | Tool | Helm chart |
|--------|------|------------|
| **Metrics** | Prometheus + Grafana | `kube-prometheus-stack` |
| **Traces** | Zipkin | Existing `k8s/zipkin-deployment.yaml` or Bitnami chart |
| **Logs** | Splunk + Fluent Bit | Optional; `k8s/splunk-*.yaml` exists |

---

## 13. Environment Values Strategy

| File | Use case | Key differences |
|------|----------|-----------------|
| `values.yaml` | Defaults | Safe baselines |
| `values-kind.yaml` | Local Kind | `imagePullPolicy: IfNotPresent`, 1 replica, HPA off |
| `values-staging.yaml` | Cloud staging | Container registry URL, 2 replicas |
| `values-prod.yaml` | Production | HPA on, sealed secrets, resource limits, PDB |

### Example: switching from Kind to cloud

```powershell
# Kind (local images)
helm upgrade --install ecommerce helm/ecommerce -f helm/ecommerce/values-kind.yaml

# Cloud (registry images)
helm upgrade --install ecommerce helm/ecommerce `
  -f helm/ecommerce/values-prod.yaml `
  --set global.imageRegistry=ghcr.io/yourorg `
  --set global.imageTag=1.0.0
```

---

## 14. Day-2 Operations

| Task | Helm / kubectl command |
|------|------------------------|
| List releases | `helm list -A` |
| See deployed values | `helm get values ecommerce -n e-commerce` |
| Diff before upgrade | `helm diff upgrade ecommerce helm/ecommerce` *(plugin)* |
| Uninstall | `helm uninstall ecommerce -n e-commerce` |
| Pod logs | `kubectl logs -f deploy/order-service -n e-commerce` |
| Scale service | `helm upgrade ecommerce --set microservices.order-service.replicas=3` |
| Template only | `helm template ecommerce helm/ecommerce -f values-kind.yaml` |

### Jenkins integration (future)

Replace `k8s/deploy.ps1` in `scripts/jenkins-k8s-deploy.sh` with:

```bash
helm upgrade --install ecommerce ./helm/ecommerce \
  -f ./helm/ecommerce/values-staging.yaml \
  --namespace e-commerce \
  --create-namespace \
  --atomic --wait --timeout 20m
```

---

## 15. Migration Path from `k8s/*.yaml`

### Recommended phased migration

| Phase | Action | Risk |
|:-----:|--------|:----:|
| **0** | Keep `k8s/deploy.ps1` working | — |
| **1** | Add `helm/ecommerce`, copy one service (e.g. zipkin) | Low |
| **2** | Move infrastructure (mysql, redis, kafka) | Medium |
| **3** | Move all microservices via loop template | Medium |
| **4** | Add ingress + HPA to chart | Low |
| **5** | Add observability Helm release | Low |
| **6** | Deprecate `deploy.ps1` → `helm-upgrade.ps1` | Low |

### Side-by-side validation

```powershell
# Render Helm output to file
helm template ecommerce helm/ecommerce -f helm/ecommerce/values-kind.yaml > helm-rendered.yaml

# Compare mentally or with diff tools against k8s manifests
```

---

## 16. Verification Checklist

### Infrastructure

- [ ] `kubectl get nodes` — node `Ready`
- [ ] `helm list -A` — releases show `deployed`
- [ ] `kubectl get pods -n ingress-nginx` — ingress controller running
- [ ] `kubectl get pods -n e-commerce` — all pods `Running`

### Application

- [ ] `kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce`
- [ ] `curl http://localhost:8080/actuator/health` → `UP`
- [ ] Browser: `http://e-commerce.local:9080` — frontend loads
- [ ] Place test order — saga reaches `CONFIRMED` (see `docs/saga-flow.md`)

### Helm-specific

- [ ] `helm lint helm/ecommerce` — no errors
- [ ] `helm history ecommerce -n e-commerce` — revision 1 recorded
- [ ] Change `imageTag` → upgrade → pods use new image
- [ ] `helm rollback` restores previous revision

### Observability

- [ ] Prometheus targets show Spring Boot pods UP
- [ ] Grafana dashboards display JVM / HTTP metrics
- [ ] Zipkin shows traces across order → payment → invoice

---

## 17. Troubleshooting

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `ImagePullBackOff` | Image not loaded into Kind | Run `.\scripts\kind-load-images.ps1` |
| `CrashLoopBackOff` on services | MySQL/Kafka not ready | Check init containers; verify infra pods |
| Ingress 404 | NGINX not installed or wrong host | Install ingress-nginx; check `hosts` file |
| `helm upgrade` hangs | `--wait` timeout too short | Increase `--timeout 20m`; check pod events |
| Port 9080 in use | Docker Compose or other app | Stop conflicting service or edit `kind-config.yaml` |
| Kafka connection errors | Wrong bootstrap URL | `kafka:9092` in ConfigMap (not `localhost`) |
| Helm release `failed` | Bad template or RBAC | `helm status ecommerce`; `kubectl describe pod` |

### Useful debug commands

```powershell
kubectl describe pod <pod> -n e-commerce
kubectl logs <pod> -n e-commerce --previous
helm get manifest ecommerce -n e-commerce
kubectl get events -n e-commerce --sort-by='.lastTimestamp'
```

---

## 18. Quick Reference

### One-page deploy (Kind + Helm) — target state

```powershell
# Prerequisites: Docker running
.\scripts\kind-setup.ps1
.\scripts\kind-load-images.ps1 1.0.0

helm repo add ingress-nginx https://kubernetes.github.io/ingress-nginx
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo update

helm upgrade --install ingress-nginx ingress-nginx/ingress-nginx `
  --namespace ingress-nginx --create-namespace --wait

helm upgrade --install ecommerce helm/ecommerce `
  -f helm/ecommerce/values-kind.yaml `
  --namespace e-commerce --create-namespace --atomic --wait

# Open app
# http://e-commerce.local:9080
```

### Related documentation

| Document | Topic |
|----------|-------|
| [`k8s/QUICK_START.md`](../k8s/QUICK_START.md) | Plain YAML deploy today |
| [`KUBERNETES_DEPLOYMENT_GUIDE.md`](../KUBERNETES_DEPLOYMENT_GUIDE.md) | Full K8s operations |
| [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](../OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) | Prometheus/Grafana detail |
| [`docs/saga-flow.md`](saga-flow.md) | Saga choreography debugging |
| [`docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md`](CI_CD_JENKINS_KUBERNETES_GUIDE.md) | Jenkins → K8s pipeline |

---

<div align="center">

<br/>

### Implementation status

| Phase | Description | Status |
|:-----:|-------------|:------:|
| 1 | Install Helm CLI + repos | ⬜ Planned |
| 2 | Kind cluster + image load | ✅ Scripts exist |
| 3 | NGINX Ingress via Helm | ⬜ Planned |
| 4 | `helm/ecommerce` umbrella chart | ⬜ Planned |
| 5 | Observability Helm stack | ⬜ Planned |
| 6 | Jenkins `helm upgrade` | ⬜ Planned |

<br/>

<span style="color:#94a3b8">*E-Commerce Platform — Helm Setup Plan v1.0*</span>

</div>
