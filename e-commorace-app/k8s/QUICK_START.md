# Kubernetes Deployment - Quick Start Guide

## 📋 Summary of Fixes Applied

### Critical Issues Fixed ✅

| Issue | Status | Impact | Fix |
|-------|--------|--------|-----|
| Missing Health Probes | ✅ Fixed | Kubernetes couldn't determine pod health | Added liveness & readiness probes to all 8 services + infrastructure |
| Database Connection Issues | ✅ Fixed | All services would connect to wrong DB | Removed hardcoded cart_service URL from ConfigMap |
| Service Initialization Failure | ✅ Fixed | Services crashed before DB ready | Added init containers to wait for MySQL |
| Kafka Misconfiguration | ✅ Fixed | Services couldn't connect to message broker | Fixed advertised listeners from localhost to K8s DNS |
| Image Pull Failures | ✅ Fixed | Pods stuck in ImagePullBackOff | Changed imagePullPolicy to `Always` |
| Infrastructure Health Unknown | ✅ Fixed | DB/Cache/Message broker could be down silently | Added health checks to MySQL, Redis, Kafka, Zookeeper |

---

## 🚀 Quick Start (5 minutes)

### Option 1: Deploy to Existing Kubernetes Cluster

#### Prerequisites
- Kubernetes cluster running (v1.21+)
- `kubectl` configured and connected
- Docker images available (locally or in registry)

#### Steps

**Step 1: Prepare Images**
```bash
# Choose ONE of these options:

# Option A: Use pre-built images (if available in registry)
# Just proceed to Step 2

# Option B: Build images locally
cd /path/to/e-commorace-app
./k8s/build-and-push-images.sh myregistryusername 1.0.0

# Option C: Manual build
for service in api-gateway user-service cart-service order-service payment-service invoice-service inventory-service delivery-service; do
  cd $service
  docker build -t $service:1.0.0 .
  cd ..
done
```

**Step 2: Deploy to Kubernetes**

*On Linux/Mac:*
```bash
cd k8s
chmod +x deploy.sh
./deploy.sh
```

*On Windows (PowerShell):*
```powershell
cd k8s
.\deploy.ps1 -Namespace e-commerce
```

*Or manually (all platforms):*
```bash
# Create namespace
kubectl create namespace e-commerce

# Apply manifests in order
kubectl apply -f k8s/namespace.yaml
kubectl apply -f k8s/secret.yaml
kubectl apply -f k8s/mysql-deployment.yaml
kubectl apply -f k8s/redis-deployment.yaml
kubectl apply -f k8s/kafka-deployment.yaml
kubectl apply -f k8s/configmap.yaml
kubectl apply -f k8s/user-service-deployment.yaml
# ... continue with other services
kubectl apply -f k8s/api-gateway-deployment.yaml
kubectl apply -f k8s/ingress.yaml
kubectl apply -f k8s/hpa.yaml
```

**Step 3: Verify Deployment**
```bash
# Check all pods are running
kubectl get pods -n e-commerce

# Expected output: All services should show "Running" status
# If any show "Pending" or "CrashLoopBackOff", see Troubleshooting section

# Test the API Gateway
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce &
curl http://localhost:8080/actuator/health
```

**Step 4: Access Services**

API Gateway (public entry point):
```bash
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
# Access at http://localhost:8080
```

Internal service communication:
```bash
# From within a pod:
kubectl exec -it <pod-name> -n e-commerce -- /bin/sh
curl http://user-service:8081/actuator/health
curl http://order-service:8083/actuator/health
# etc.
```

Monitoring Stack:
```bash
# Prometheus
kubectl port-forward svc/prometheus 9090:9090 -n e-commerce

# Grafana (login: admin/admin)
kubectl port-forward svc/grafana 3000:3000 -n e-commerce
```

---

## 📊 Architecture Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                   KUBERNETES CLUSTER                              │
│  Namespace: e-commerce                                            │
├─────────────────────────────────────────────────────────────────┤
│                                                                   │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  Ingress → API Gateway (Port 8080)                         │ │
│  │  ├─ User Service (8081)                                    │ │
│  │  ├─ Cart Service (8082)                                    │ │
│  │  ├─ Order Service (8083) ←─┐                               │ │
│  │  ├─ Payment Service (8084)  ├─ Service to Service Calls   │ │
│  │  ├─ Invoice Service (8085)  ├─ (Internal, no Ingress)     │ │
│  │  ├─ Inventory Service (8086)├─                            │ │
│  │  └─ Delivery Service (8087) ←─┘                            │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                   │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  Infrastructure Layer                                       │ │
│  │  ├─ MySQL (3306) ← All services read/write                │ │
│  │  ├─ Redis (6379) ← Caching layer                          │ │
│  │  ├─ Kafka (9092) ← Event streaming                        │ │
│  │  │  └─ Zookeeper (2181) ← Kafka coordination             │ │
│  │  ├─ Prometheus (9090) ← Metrics collection                │ │
│  │  └─ Grafana (3000) ← Dashboards                           │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                   │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  Auto-Scaling                                               │ │
│  │  ├─ HPA: API Gateway (min: 2, max: 10)                    │ │
│  │  ├─ HPA: User Service (min: 2, max: 8)                    │ │
│  │  ├─ HPA: Cart Service (min: 2, max: 8)                    │ │
│  │  └─ HPA: Order Service (min: 2, max: 8)                   │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                   │
└─────────────────────────────────────────────────────────────────┘
```

---

## 🔧 Deployment Details by Phase

### Phase 1: Infrastructure (Stateful Services)
**Duration**: ~5 minutes

```
MySQL → Redis → Kafka
 ↓       ↓       ↓
Init   Cache   Events
Data            Broker
```

- MySQL: Primary database with persistent storage
- Redis: In-memory cache for session/data caching
- Kafka & Zookeeper: Event streaming for asynchronous communication

**Health Checks**:
- MySQL: mysqladmin ping
- Redis: redis-cli ping  
- Kafka: kafka-broker-api-versions.sh

### Phase 2: Configuration
**Duration**: Immediate

Loads shared configuration into ConfigMap:
- Kafka bootstrap servers
- Redis host/port
- Shared environment variables

### Phase 3: Microservices (Business Logic)
**Duration**: ~3 minutes

Deployed in dependency order:
1. **User Service** (foundational)
2. **Inventory Service** (product data)
3. **Cart Service** (depends on inventory)
4. **Order Service** (depends on cart)
5. **Payment Service** (payment processing)
6. **Invoice Service** (billing)
7. **Delivery Service** (fulfillment)

Each waits for MySQL readiness before starting.

**Health Checks**:
- Liveness: `/actuator/health/liveness` (pod restart if unhealthy)
- Readiness: `/actuator/health/readiness` (removes from load balancing if not ready)

### Phase 4: API Gateway
**Duration**: ~1 minute

Entry point for all external traffic:
- Routes to microservices
- Handles authentication/authorization
- Circuit breaker for resilience
- Rate limiting

### Phase 5: Networking & Auto-scaling
**Duration**: Immediate

- **Ingress**: Configures external access to API Gateway
- **HPA**: Auto-scales services based on CPU usage (80% threshold)

---

## 📈 Scaling & Performance

### Current Configuration
- **Minimum Replicas**: 2 per service (high availability)
- **Maximum Replicas**: 8-10 (based on service)
- **Auto-scaling Trigger**: 80% CPU utilization
- **Scale Down Delay**: 5 minutes (to avoid rapid scaling)

### Expected Performance (Per Node)
| Metric | Value |
|--------|-------|
| Requests/sec (API Gateway) | ~1000 |
| Latency (p50) | ~100ms |
| Latency (p99) | ~500ms |
| Database Connections | 50 per pod × 2-10 pods |
| Memory Usage | ~512MB per service pod |

---

## 🚨 Troubleshooting

### Problem: Pods stuck in "Pending"
```bash
# Check events
kubectl describe pod <pod-name> -n e-commerce

# Common causes:
# 1. Not enough resources
kubectl top nodes

# 2. Image not available
kubectl logs <pod-name> -n e-commerce

# 3. Waiting for dependencies
kubectl get pods -n e-commerce -o wide
```

### Problem: Pods in "CrashLoopBackOff"
```bash
# Check logs
kubectl logs --previous <pod-name> -n e-commerce

# Common causes:
# 1. Database connection failed
#    → Verify MySQL is running: kubectl get pod -l app=mysql -n e-commerce
#    → Check credentials in k8s/secret.yaml

# 2. Missing environment variables
#    → Verify ConfigMap: kubectl get configmap -n e-commerce
#    → Check pod env: kubectl exec <pod-name> -n e-commerce -- env | grep SPRING

# 3. Port conflicts
#    → Verify port uniqueness in *-deployment.yaml files
```

### Problem: Services can't communicate
```bash
# Test DNS resolution
kubectl exec -it <pod-name> -n e-commerce -- nslookup user-service

# Test connectivity
kubectl exec -it <pod-name> -n e-commerce -- nc -zv user-service 8081

# Check network policies
kubectl get networkpolicies -n e-commerce
```

### Problem: Database connection failed
```bash
# Verify MySQL
kubectl exec -it mysql-<pod-id> -n e-commerce -- \
  mysql -u root -proot -e "SHOW DATABASES;"

# Check from service pod
kubectl exec -it <service-pod> -n e-commerce -- \
  mysql -h mysql -u root -proot -e "SELECT 1;"
```

### Problem: Out of Memory
```bash
# Check resource usage
kubectl top pods -n e-commerce
kubectl top nodes

# Increase limits in *-deployment.yaml:
# resources:
#   limits:
#     memory: "2Gi"  # increased from 1Gi
```

---

## 📋 Files Overview

| File | Purpose |
|------|---------|
| `deploy.sh` | Linux/Mac deployment automation |
| `deploy.ps1` | Windows PowerShell deployment automation |
| `build-and-push-images.sh` | Docker image build & push to registry |
| `DEPLOYMENT_CHECKLIST.md` | Detailed deployment steps & verification |
| `configmap.yaml` | Shared environment configuration |
| `secret.yaml` | Database credentials |
| `mysql-deployment.yaml` | MySQL database with persistent storage |
| `redis-deployment.yaml` | Redis cache layer |
| `kafka-deployment.yaml` | Kafka + Zookeeper for event streaming |
| `*-service-deployment.yaml` | Individual microservice deployments |
| `api-gateway-deployment.yaml` | External API entry point |
| `ingress.yaml` | External routing configuration |
| `hpa.yaml` | Auto-scaling policies |

---

## ✅ Health Check Endpoints

After deployment, test these endpoints:

```bash
# API Gateway (external)
curl http://localhost:8080/actuator/health

# Services (port-forward required)
kubectl port-forward svc/user-service 8081:8081 -n e-commerce
curl http://localhost:8081/actuator/health

# Full health details
curl http://localhost:8080/actuator/health/liveness
curl http://localhost:8080/actuator/health/readiness

# Metrics
curl http://localhost:8080/actuator/metrics
```

---

## 🔐 Security Notes

⚠️ **Before Production Deployment:**

1. **Secrets Management**
   - Replace Base64-encoded secrets with HashiCorp Vault or cloud-native secret managers
   - Current setup in `secret.yaml` is for development only

2. **RBAC Configuration**
   - Create ServiceAccounts per service
   - Define Role and RoleBinding for least privilege access
   - Current setup uses default service account

3. **Network Policies**
   - Restrict pod-to-pod communication
   - Allow only necessary traffic between services
   - Example: Only API Gateway should accept external traffic

4. **TLS/HTTPS**
   - Enable HTTPS in Ingress with SSL certificates
   - Use cert-manager for automatic certificate management
   - Current `ingress.yaml` uses HTTP only

5. **Credentials Rotation**
   - Implement regular password rotation for MySQL
   - Use external identity providers for authentication

---

## 📚 Additional Resources

- [Kubernetes Documentation](https://kubernetes.io/docs/)
- [Spring Boot on Kubernetes](https://spring.io/guides/gs/spring-boot-kubernetes/)
- [Docker Best Practices](https://docs.docker.com/develop/dev-best-practices/)
- [Helm Charts](https://helm.sh/) - For advanced templating

---

## 📞 Support

For deployment issues:
1. Check logs: `kubectl logs -f <pod-name> -n e-commerce`
2. Review this checklist: `DEPLOYMENT_CHECKLIST.md`
3. Check service events: `kubectl describe pod <pod-name> -n e-commerce`
4. Verify networking: `kubectl get svc -n e-commerce`

---

**Deployment Date**: 2026-05-19
**Last Updated**: 2026-05-19
**Status**: ✅ Ready for Deployment
