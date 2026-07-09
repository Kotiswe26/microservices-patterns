# 🔍 Splunk Setup Guide — E-Commerce Platform

> **Goal:** Collect logs from **all microservices** (cart, order, payment, gateway, etc.) into one searchable place — **Splunk Enterprise**.

| | |
|---|---|
| 📦 **Stack** | Splunk 9.1.2 + Fluent Bit 3.2 |
| 🗂️ **Index** | `ecommerce` |
| 🐳 **Docker** | Fully supported (this guide) |
| ☸️ **Kubernetes** | Separate manifests — see [Part 2](#-part-2-kubernetes-setup) |

---

## 🏗️ How It Works

```mermaid
flowchart LR
    subgraph Apps["Microservices"]
        GW[api-gateway]
        CART[cart-service]
        ORD[order-service]
        PAY[payment-service]
    end

    subgraph Docker["Docker Host"]
        STDOUT[Container stdout]
        FB[Fluent Bit]
    end

    subgraph SplunkStack["Splunk"]
        HEC[HEC :8088]
        IDX[(index: ecommerce)]
        UI[Web UI :8000]
    end

    GW --> STDOUT
    CART --> STDOUT
    ORD --> STDOUT
    PAY --> STDOUT
    STDOUT --> FB
    FB -->|HTTP| HEC
    HEC --> IDX
    IDX --> UI
```

| Component | What it does |
|-----------|--------------|
| **Spring Boot services** | Write logs to **stdout** (console) — no Splunk code in each app |
| **Docker** | Captures every container's stdout to log files |
| **Fluent Bit** | Reads container logs, adds `container_name`, forwards to Splunk |
| **Splunk HEC** | HTTP Event Collector — receives logs on port **8088** (internal) |
| **Splunk UI** | Search & report on logs at port **8000** |

> 💡 **You do NOT configure Splunk inside each microservice.** One Fluent Bit agent handles all containers.

---

## ✅ Prerequisites

| Requirement | Minimum | Recommended |
|-------------|---------|-------------|
| **Docker Desktop RAM** | 6 GB | 8 GB+ |
| **Disk space** | 5 GB free | 10 GB+ (Splunk image ~3 GB) |
| **Network** | Stable internet (first image pull) | WiFi / wired — avoid flaky VPN |
| **OS** | Windows 10/11, macOS, Linux | — |

### Step 0 — Check Docker Desktop memory

1. Open **Docker Desktop** → **Settings** → **Resources**
2. Set **Memory** to at least **6 GB** (Splunk alone uses ~4 GB)
3. Click **Apply & Restart**

> ⚠️ **Warning:** If Splunk keeps restarting or stays unhealthy, increase RAM to **8 GB**.

---

# 🐳 Part 1: Docker Compose Setup

Follow these steps in order. By the end you will see application logs in Splunk.

---

## Step 1 — Clone & open the project

```powershell
cd c:\D-drive\practice\e-commorace-app
```

---

## Step 2 — Create your `.env` file

Copy the example environment file and set Splunk credentials:

```powershell
copy .env.example .env
```

Open `.env` and ensure these lines exist (add them if missing):

```env
# Splunk (centralized logging)
SPLUNK_PASSWORD=Changeme123!
SPLUNK_HEC_TOKEN=ecommerce-hec-dev-change-in-prod
```

| Variable | Purpose | Default (dev) |
|----------|---------|---------------|
| `SPLUNK_PASSWORD` | Splunk Web UI login for user `admin` | `Changeme123!` |
| `SPLUNK_HEC_TOKEN` | Shared secret between Fluent Bit and Splunk HEC | `ecommerce-hec-dev-change-in-prod` |

> 🔐 **Production:** Use strong, unique values. Never commit `.env` to git.

> ⚠️ **Important:** `SPLUNK_HEC_TOKEN` in `.env` must **match** the token in `docker/splunk/default.yml` and what Fluent Bit uses.

---

## Step 3 — Pull images (first time only)

Splunk is a large image (~3 GB). Use the helper script with automatic retries:

```powershell
.\scripts\splunk-start.ps1
```

**Or pull manually:**

```powershell
docker pull splunk/splunk:9.1.2
docker pull fluent/fluent-bit:3.2
```

> 💡 **Tip:** If pull fails with `EOF` or `connection refused`, check WiFi/VPN and retry. See `docs/SPLUNK_DOCKER_PULL_FIX.md`.

---

## Step 4 — Start Splunk

```powershell
docker compose up -d splunk
```

**First boot takes 2–3 minutes.** Watch until healthy:

```powershell
docker compose ps splunk
```

Expected status:

```
STATUS
Up X minutes (healthy)
```

Wait for healthy before continuing:

```powershell
# PowerShell — poll every 15 seconds
do { Start-Sleep 15; docker compose ps splunk } until ((docker inspect splunk --format "{{.State.Health.Status}}") -eq "healthy")
```

> ✅ **Success:** Splunk UI responds at http://localhost:8000 (you may see a redirect — that's normal).

---

## Step 5 — Verify the `ecommerce` index exists

This is **critical**. Without the index, logs are silently dropped and searches return **0 events**.

```powershell
docker exec -u splunk splunk /opt/splunk/bin/splunk list index -auth admin:Changeme123!
```

Look for `ecommerce` in the output.

**If `ecommerce` is missing**, create it:

```powershell
docker exec -u splunk splunk /opt/splunk/bin/splunk add index ecommerce -auth admin:Changeme123!
```

> ⚠️ **Why this happens:** If Splunk was started before with an old volume, `default.yml` index settings may not have been applied. Creating the index once fixes it permanently.

---

## Step 6 — Start Fluent Bit (log forwarder)

```powershell
docker compose up -d fluent-bit
```

Verify it is running (not restarting):

```powershell
docker compose ps fluent-bit
docker logs fluent-bit --tail 20
```

Healthy output includes:

```
[input:tail:tail.0] initializing
[output:splunk:splunk.0] worker #0 started
```

No `error`, `400`, or `401` lines.

---

## Step 7 — Start the full application stack

```powershell
docker compose up -d
```

This starts all microservices, Kafka, MySQL, Grafana, etc. Their stdout logs are picked up automatically by Fluent Bit.

---

## Step 8 — Log in to Splunk Web UI

| Field | Value |
|-------|-------|
| 🌐 **URL** | http://localhost:8000 |
| 👤 **Username** | `admin` |
| 🔑 **Password** | Value of `SPLUNK_PASSWORD` in `.env` (default: `Changeme123!`) |

1. Open http://localhost:8000 in your browser
2. Log in with `admin` / your password
3. Go to **Search & Reporting** (or **Search** in the top nav)

---

## Step 9 — Run your first search

Set the time range (top right) to **Last 24 hours** or **All time**.

Paste this in the search bar:

```spl
index=ecommerce | head 20
```

Click the **Search** button (magnifying glass) or press Enter.

> ✅ **Success:** You see log lines from containers like `api-gateway`, `cart-service`, `order-service`.

---

## 🔎 Useful Splunk Queries

Copy-paste these into **Search & Reporting**.

### All logs

```spl
index=ecommerce
```

### By microservice

```spl
index=ecommerce container_name="api-gateway"
index=ecommerce container_name="cart-service"
index=ecommerce container_name="order-service"
index=ecommerce container_name="payment-service"
```

### API gateway requests (view, cart, checkout)

```spl
index=ecommerce container_name="api-gateway" ("Incoming Request" OR "Outgoing Response")
```

### Errors only

```spl
index=ecommerce level=ERROR
index=ecommerce container_name="order-service" level=ERROR
```

### All application services at once

```spl
index=ecommerce (
  container_name="api-gateway" OR
  container_name="auth-service" OR
  container_name="cart-service" OR
  container_name="order-service" OR
  container_name="payment-service" OR
  container_name="inventory-service" OR
  container_name="delivery-service" OR
  container_name="user-service" OR
  container_name="invoice-service" OR
  container_name="notification-service"
)
```

### Count logs per service

```spl
index=ecommerce | stats count by container_name
```

### Trace correlation (when traceId is in logs)

```spl
index=ecommerce traceId="YOUR_TRACE_ID_HERE"
```

---

## 🧪 Verify end-to-end (quick test)

1. Open the storefront: http://localhost:4200
2. Log in (`admin` / `admin123`)
3. Browse products → **Add to cart** → place an order
4. Wait **30 seconds**
5. In Splunk, run:

```spl
index=ecommerce container_name="cart-service" OR container_name="order-service" | head 50
```

You should see fresh log lines from your transaction.

---

## 📌 Ports & Credentials Cheat Sheet

| Service | URL / Port | Credentials |
|---------|------------|-------------|
| **Splunk UI** | http://localhost:8000 | `admin` / `SPLUNK_PASSWORD` |
| **Splunk HEC** | `splunk:8088` (Docker internal only) | Token: `SPLUNK_HEC_TOKEN` |
| **Storefront** | http://localhost:4200 | `admin` / `admin123` |
| **Grafana** | http://localhost:3000 | `admin` / `admin` |
| **API Gateway** | http://localhost:8080 | — |

> 💡 HEC port **8088** is **not** exposed on the host (avoids conflict with Jenkins). Fluent Bit talks to `splunk:8088` inside the Docker network.

---

## 🛠️ Troubleshooting

### ❌ Splunk not healthy / keeps restarting

| Check | Fix |
|-------|-----|
| Docker RAM < 6 GB | Increase to 8 GB in Docker Desktop |
| First boot | Wait up to **5 minutes** |
| Logs | `docker logs splunk --tail 50` |

---

### ❌ `index=ecommerce` returns 0 events

| Cause | Fix |
|-------|-----|
| **Index missing** | Run Step 5 — `splunk add index ecommerce` |
| **Fluent Bit not running** | `docker compose up -d fluent-bit` |
| **Time range too narrow** | Set Splunk time picker to **Last 24 hours** or **All time** |
| **Stale empty result** | Click **Search** again after fixing the index |
| **HEC token mismatch** | Ensure `.env` token matches `docker/splunk/default.yml` |

Verify event count from CLI:

```powershell
docker exec -u splunk splunk /opt/splunk/bin/splunk search "index=ecommerce | stats count" -auth admin:Changeme123!
```

---

### ❌ Fluent Bit restarting (exit 255)

```powershell
docker logs fluent-bit --tail 30
```

| Error | Fix |
|-------|-----|
| `unknown configuration property` | Config updated for Fluent Bit 3.2 — pull latest `docker/fluent-bit/fluent-bit.conf` |
| `http_status=400 No data` | `splunk_send_raw` must be `Off` in fluent-bit.conf |
| Splunk not ready | Wait for Splunk healthy, then `docker compose up -d fluent-bit` |

---

### ❌ Image pull fails (EOF / timeout)

```powershell
.\scripts\splunk-start.ps1
```

Or switch to a stable network (WiFi), disable VPN, and retry:

```powershell
docker pull splunk/splunk:9.1.2
```

See `docs/SPLUNK_DOCKER_PULL_FIX.md` for details.

---

### ❌ Permission denied inside Splunk container

Use the `splunk` user for CLI commands:

```powershell
docker exec -u splunk splunk /opt/splunk/bin/splunk <command> -auth admin:Changeme123!
```

---

## 🔄 Daily Commands

```powershell
# Start logging stack only
docker compose up -d splunk fluent-bit

# Start everything
docker compose up -d

# Check status
docker compose ps splunk fluent-bit

# Watch Fluent Bit logs
docker logs fluent-bit -f

# Restart log forwarding after config change
docker compose up -d --force-recreate fluent-bit
```

---

## 📁 Project Files Reference

| File | Purpose |
|------|---------|
| `docker-compose.yml` | `splunk` + `fluent-bit` service definitions |
| `docker/splunk/default.yml` | HEC + `ecommerce` index bootstrap |
| `docker/fluent-bit/fluent-bit.conf` | Tail Docker logs → Splunk HEC |
| `docker/fluent-bit/parsers.conf` | Spring Boot log line parser |
| `docker/fluent-bit/docker-metadata.lua` | Adds `container_name` to each log |
| `.env.example` | Template for `SPLUNK_PASSWORD` and `SPLUNK_HEC_TOKEN` |
| `scripts/splunk-start.ps1` | Pull images + start Splunk + Fluent Bit |

---

# ☸️ Part 2: Kubernetes Setup

> ⚠️ **Docker Splunk does NOT collect logs from Kubernetes pods.** You must deploy Splunk + Fluent Bit **inside the cluster**.

## Architecture difference

| | Docker Compose | Kubernetes |
|---|----------------|--------------|
| Log source | `/var/lib/docker/containers/*.log` | `/var/log/containers/*.log` |
| Fluent Bit mode | Tail + Lua metadata | DaemonSet + **kubernetes** filter |
| Splunk access | http://localhost:8000 | `kubectl port-forward` |

## Step 1 — Deploy Splunk config & deployment

```powershell
kubectl apply -f k8s/splunk-config.yaml
kubectl apply -f k8s/splunk-deployment.yaml
kubectl wait --for=condition=ready pod -l app=splunk -n e-commerce --timeout=600s
```

## Step 2 — Verify `ecommerce` index (first deploy)

On a **fresh** Splunk pod, `default.yml` should create the index. If searches return 0 events:

```powershell
kubectl exec -n e-commerce deploy/splunk -u splunk -- /opt/splunk/bin/splunk add index ecommerce -auth admin:Changeme123!
```

## Step 3 — Deploy Fluent Bit DaemonSet

```powershell
kubectl apply -f k8s/fluent-bit-rbac-daemonset.yaml
kubectl apply -f k8s/fluent-bit-daemonset.yaml
kubectl get pods -n e-commerce -l app=fluent-bit
```

## Step 4 — Access Splunk UI

```powershell
kubectl port-forward svc/splunk 8000:8000 -n e-commerce
```

Open http://localhost:8000 — same login and searches as Docker.

## K8s search example

```spl
index=ecommerce kubernetes.container_name="order-service"
```

> 💡 If K8s logs don't appear, set `splunk_send_raw Off` in `k8s/fluent-bit-daemonset.yaml` (same fix as Docker).

---

# 🚀 Production Checklist

| Topic | Dev (this repo) | Production |
|-------|-----------------|------------|
| Passwords | `Changeme123!` | Strong unique passwords in secrets manager |
| HEC token | Static in `.env` | Rotate regularly; use Vault / K8s Secrets |
| TLS | HEC over HTTP (internal) | Enable HEC SSL |
| Splunk topology | Single container | Indexer cluster or **Splunk Cloud** |
| Retention | Default | Index lifecycle (hot/warm/cold/frozen) |
| Alerts | Manual searches | Saved searches + alert actions |

---

# 🔗 Related Observability

| Tool | URL | Purpose |
|------|-----|---------|
| **Grafana** | http://localhost:3000 | Metrics dashboards |
| **Prometheus** | http://localhost:9090 | Metrics collection |
| **Zipkin** | (configured in services) | Distributed tracing |

Logs include `traceId` / `spanId` when present — correlate with traces using:

```spl
index=ecommerce traceId="abc123..."
```

---

## ✅ Setup Complete Checklist

- [ ] Docker Desktop RAM ≥ 6 GB
- [ ] `.env` created with `SPLUNK_PASSWORD` and `SPLUNK_HEC_TOKEN`
- [ ] `docker compose up -d splunk` → **healthy**
- [ ] `ecommerce` index exists
- [ ] `docker compose up -d fluent-bit` → **Up** (not restarting)
- [ ] `docker compose up -d` → all services running
- [ ] Splunk UI login works at http://localhost:8000
- [ ] `index=ecommerce | head 20` returns events
- [ ] Transaction test (add to cart) shows logs in Splunk

---

> 📖 **See also:** `docs/SPLUNK_LOGGING.md` (architecture overview) · `docs/SPLUNK_DOCKER_PULL_FIX.md` (image pull issues)
