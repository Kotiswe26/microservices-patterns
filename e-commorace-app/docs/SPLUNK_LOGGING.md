# Splunk Centralized Logging

Production-grade log aggregation for all e-commerce microservices using **Splunk Enterprise** and **Fluent Bit** as the log collector/forwarder.

## Architecture

```
┌─────────────────────────────────────────────────────────────┐
│  Microservices (Spring Boot → stdout, traceId/spanId in logs) │
└───────────────────────────────┬─────────────────────────────┘
                                │
                    ┌───────────▼───────────┐
                    │  Fluent Bit (agent)    │
                    │  Docker / K8s DaemonSet│
                    └───────────┬───────────┘
                                │ HEC (HTTP 8088)
                    ┌───────────▼───────────┐
                    │  Splunk Enterprise     │
                    │  index: ecommerce      │
                    └────────────────────────┘
```

| Component | Role |
|-----------|------|
| **Splunk** | Store, search, alert on logs |
| **Fluent Bit** | Collect container stdout, enrich metadata, forward via HEC |
| **Index `ecommerce`** | All application and infrastructure logs |

## Docker Compose (local / dev)

### Prerequisites

- Docker Desktop with **at least 6 GB RAM** allocated (Splunk alone needs ~4 GB)
- Copy env file: `copy .env.example .env` and set strong passwords for production

### Start Splunk + log collection

```powershell
cd c:\D-drive\practice\e-commorace-app
copy .env.example .env
docker compose up -d splunk
# Wait ~2–3 minutes for Splunk first boot
docker compose up -d fluent-bit
docker compose up -d
```

Or start everything at once (Fluent Bit waits for Splunk health):

```powershell
docker compose up -d
```

### Access Splunk Web UI

| Field | Value |
|-------|-------|
| URL | http://localhost:8000 |
| Username | `admin` |
| Password | value of `SPLUNK_PASSWORD` in `.env` (default `Changeme123!`) |

### Useful searches (Search & Reporting)

```spl
index=ecommerce container_name="api-gateway"
index=ecommerce container_name="order-service" level=ERROR
index=ecommerce traceId="abc123def456"
index=ecommerce service="payment-service" | stats count by level
```

### Ports

| Port | Service |
|------|---------|
| 8000 | Splunk Web UI |
| 8088 | HTTP Event Collector (HEC) — internal only |

## Kubernetes

Deploy Splunk and Fluent Bit after namespace/config:

```powershell
kubectl apply -f k8s/splunk-config.yaml
kubectl apply -f k8s/splunk-deployment.yaml
kubectl wait --for=condition=ready pod -l app=splunk -n e-commerce --timeout=600s
kubectl apply -f k8s/fluent-bit-daemonset.yaml
kubectl apply -f k8s/fluent-bit-rbac-daemonset.yaml
```

Port-forward Splunk UI:

```powershell
kubectl port-forward svc/splunk 8000:8000 -n e-commerce
```

Jenkins pipeline (`jenkins-k8s-deploy.sh`) includes Splunk in the infrastructure phase when run.

## Production recommendations

| Topic | Dev (this repo) | Production |
|-------|-----------------|------------|
| Splunk topology | Single standalone container | Indexer cluster + Search Head cluster or **Splunk Cloud** |
| HEC token | Static in `.env` / ConfigMap | Vault / AWS Secrets Manager; rotate regularly |
| TLS | HEC over HTTP (internal network) | Enable HEC SSL + mTLS |
| Retention | Default index settings | Index lifecycle (hot/warm/cold/frozen), compliance retention |
| Passwords | `Changeme123!` | Strong unique passwords; never commit `.env` |
| Resources | 4 GB Splunk limit | Size indexers by ingest volume (GB/day) |
| Alerts | Manual searches | Saved searches + Splunk Alert Manager / SOAR |

## Files

| Path | Purpose |
|------|---------|
| `docker/splunk/default.yml` | Splunk HEC + `ecommerce` index |
| `docker/fluent-bit/fluent-bit.conf` | Docker log collection → Splunk |
| `docker-compose.yml` | `splunk` + `fluent-bit` services |
| `k8s/splunk-*.yaml` | Kubernetes Splunk deployment |
| `k8s/fluent-bit-*.yaml` | Kubernetes log agent DaemonSet |
| `.env.example` | `SPLUNK_PASSWORD`, `SPLUNK_HEC_TOKEN` |

## Troubleshooting

| Issue | Fix |
|-------|-----|
| Splunk OOM / slow start | Increase Docker Desktop memory to 8 GB+ |
| No logs in Splunk | `docker logs fluent-bit` — check HEC token matches `.env` |
| Fluent Bit can't reach Splunk | Ensure both on `e-commerce-network`; Splunk healthcheck green |
| K8s Fluent Bit no logs | Confirm DaemonSet pods running; Splunk pod ready first |

## Related

- Metrics: Prometheus + Grafana (ports 9090 / 3000)
- Traces: Zipkin (`ZIPKIN_ENDPOINT` in services)
- Log pattern includes `traceId` / `spanId` for correlation with traces
