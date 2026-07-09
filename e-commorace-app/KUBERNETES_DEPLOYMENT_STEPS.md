# Kubernetes Deployment Steps

Ordered runbook for deploying the e-commerce platform to Kubernetes. For architecture, troubleshooting, scaling, and cleanup, see [KUBERNETES_DEPLOYMENT_GUIDE.md](KUBERNETES_DEPLOYMENT_GUIDE.md).

**Windows / Minikube:** Prefer `START.ps1` or `k8s/deploy.ps1` for automated deploy.

---

## Pre-flight checklist

| # | Check | Command |
|---|--------|---------|
| 1 | Cluster reachable | `kubectl cluster-info` |
| 2 | Docker running | `docker version` |
| 3 | Images built | `docker images` (core services + gateway + auth; see `k8s/`) |
| 4 | Minikube images loaded (if Minikube) | `minikube image load <image>:<tag>` per service |
| 5 | Manifests reviewed | Files under `k8s/` |

---

## Step 1: Review manifests

Confirm these files exist under `k8s/`:

| File | Purpose |
|------|---------|
| `namespace.yaml` | `e-commerce` namespace |
| `configmap.yaml` | App config (Redis, Kafka, etc.) |
| `secret.yaml` | DB credentials |
| `mysql-init-configmap.yaml` | DB init scripts |
| `mysql-deployment.yaml` | MySQL |
| `redis-deployment.yaml` | Redis |
| `kafka-deployment.yaml` | Kafka + Zookeeper |
| `*-service-deployment.yaml` | Core microservices + api-gateway + auth-service (notification-service optional) |
| `hpa.yaml` | Horizontal Pod Autoscaler |
| `ingress.yaml` | Ingress (optional) |

---

## Step 2: Manifest fixes applied (changelog)

MySQL URLs must include `allowPublicKeyRetrieval=true` (see [KUBERNETES_FIXES_APPLIED.md](KUBERNETES_FIXES_APPLIED.md) Fix #3).

| File | Change |
|------|--------|
| `k8s/configmap.yaml` | `allowPublicKeyRetrieval=true` in datasource URL |
| `k8s/user-service-deployment.yaml` | Same on `SPRING_DATASOURCE_URL` |
| `k8s/cart-service-deployment.yaml` | Same |
| `k8s/order-service-deployment.yaml` | Same |
| `k8s/payment-service-deployment.yaml` | Same |
| `k8s/invoice-service-deployment.yaml` | Same |
| `k8s/inventory-service-deployment.yaml` | Same |
| `k8s/delivery-service-deployment.yaml` | Same |

Additional cluster fixes (Redis env keys, Kafka probes, gateway routes, image tags) are documented in `KUBERNETES_FIXES_APPLIED.md`.

---

## Step 3: Build and load images

```powershell
# From repo root
.\gradlew.bat bootJar -x test

# Example: one service (repeat for all 8 + api-gateway)
.\gradlew.bat :api-gateway:clean :api-gateway:bootJar -x test
docker build -t api-gateway:1.0.3 ./api-gateway
minikube image load api-gateway:1.0.3
```

Update image tags in `k8s/*-deployment.yaml` to match built tags before deploy.

---

## Step 4: Deploy infrastructure

```bash
kubectl apply -f k8s/namespace.yaml
kubectl apply -f k8s/secret.yaml
kubectl apply -f k8s/configmap.yaml
kubectl apply -f k8s/mysql-init-configmap.yaml
kubectl apply -f k8s/mysql-deployment.yaml
kubectl apply -f k8s/redis-deployment.yaml
kubectl apply -f k8s/kafka-deployment.yaml

kubectl wait --for=condition=ready pod -l app=mysql -n e-commerce --timeout=300s
kubectl wait --for=condition=ready pod -l app=redis -n e-commerce --timeout=120s
kubectl wait --for=condition=ready pod -l app=kafka -n e-commerce --timeout=300s
```

If Kafka CrashLoopBackOff: `kubectl delete pod -l app=kafka -n e-commerce` (see `KUBERNETES_FIXES_APPLIED.md`).

---

## Step 5: Deploy microservices

```bash
kubectl apply -f k8s/user-service-deployment.yaml
kubectl apply -f k8s/cart-service-deployment.yaml
kubectl apply -f k8s/order-service-deployment.yaml
kubectl apply -f k8s/payment-service-deployment.yaml
kubectl apply -f k8s/invoice-service-deployment.yaml
kubectl apply -f k8s/inventory-service-deployment.yaml
kubectl apply -f k8s/delivery-service-deployment.yaml
kubectl apply -f k8s/api-gateway-deployment.yaml
```

Wait for readiness (Spring Boot startup can take 2–3 minutes):

```bash
kubectl wait --for=condition=available deployment --all -n e-commerce --timeout=600s
```

---

## Step 6: Deploy HPA and Ingress (optional)

```bash
kubectl apply -f k8s/hpa.yaml
kubectl apply -f k8s/ingress.yaml   # optional
```

---

## Step 7: Verify deployment

```bash
kubectl get pods -n e-commerce
kubectl get svc -n e-commerce
kubectl get deployments -n e-commerce
```

All pods should be `Running` / `1/1` (or expected replica count). No `CrashLoopBackOff` or `ImagePullBackOff`.

---

## Step 8: Port-forward and health check

```powershell
# Gateway only (Postman E2E)
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce

# All services (health folder 00 in api-collection.json)
.\port-forward-all.bat
```

```bash
curl http://localhost:8080/actuator/health
curl http://localhost:8086/actuator/health   # inventory direct
```

---

## Step 9: Smoke test APIs

Use `api-collection.json` (E2E folder) with `baseUrl` = `http://localhost:8080`. After each create response, set collection variables `userId`, `productId`, `orderId`.

---

## Deployment checklist

### Before deploy
- [ ] Cluster up (`minikube start` or cloud cluster)
- [ ] Images built and loaded into cluster
- [ ] Image tags match `k8s/*-deployment.yaml`
- [ ] Manifest fixes from Step 2 present

### After deploy
- [ ] All pods Running
- [ ] Gateway health UP on 8080
- [ ] POST `/api/inventory/products` returns 201 (not 405/503)
- [ ] E2E flow steps 1–8 pass in Postman

---

## Related docs

| Document | Use for |
|----------|---------|
| [KUBERNETES_DEPLOYMENT_GUIDE.md](KUBERNETES_DEPLOYMENT_GUIDE.md) | Architecture, troubleshooting, scaling, cleanup, monitoring |
| [KUBERNETES_FIXES_APPLIED.md](KUBERNETES_FIXES_APPLIED.md) | All K8s/gateway fixes (17 issues, index + guide) |
| [REMOTE_DEBUGGING.md](REMOTE_DEBUGGING.md) | Remote debug K8s pods (IntelliJ + VS Code) |
| `START.ps1` | Full automated startup (Windows) |
