# Kubernetes Deployment Checklist

## Critical Fixes Applied ✅

- [x] Health probes added to all services (liveness and readiness)
- [x] Database initialization waits (init containers for MySQL)
- [x] ConfigMap database URL removed (was pointing to wrong service)
- [x] Kafka advertised listeners fixed (removed localhost reference)
- [x] Image pull policy changed to `Always` (was `IfNotPresent`)
- [x] Health probes added to infrastructure (MySQL, Kafka, Zookeeper, Redis)

## Pre-Deployment Steps

### 1. Docker Image Registry Setup
Choose ONE of the following approaches:

#### Option A: Use Docker Hub (Recommended)
```bash
# Login to Docker Hub
docker login

# Build all images with registry prefix
./build-and-push-images.sh myregistryusername

# Or build individually:
cd api-gateway
docker build -t myregistryusername/api-gateway:1.0.0 .
docker push myregistryusername/api-gateway:1.0.0
# Repeat for other services

# Update image references in all deployment manifests:
# api-gateway:1.0.0 → myregistryusername/api-gateway:1.0.0
```

#### Option B: Use Private Registry (e.g., ECR, GCR)
```bash
# Follow your cloud provider's documentation
# Update image references accordingly
```

#### Option C: Local Docker Images (Dev/Test Only)
```bash
# Build images locally
# Load into all Kubernetes nodes
# Set imagePullPolicy: IfNotPresent in deployments
```

### 2. Kubernetes Cluster Setup
```bash
# Create namespace
kubectl apply -f k8s/namespace.yaml

# Verify namespace created
kubectl get namespaces | grep e-commerce
```

### 3. Create Secrets
```bash
# Apply database credentials
kubectl apply -f k8s/secret.yaml

# Verify secrets created
kubectl get secrets -n e-commerce
```

## Deployment Order

### Phase 1: Infrastructure (Core Dependencies)
```bash
# Deploy storage and database
kubectl apply -f k8s/mysql-deployment.yaml
kubectl wait --for=condition=ready pod -l app=mysql -n e-commerce --timeout=300s

# Deploy cache layer
kubectl apply -f k8s/redis-deployment.yaml
kubectl wait --for=condition=ready pod -l app=redis -n e-commerce --timeout=60s

# Deploy message broker
kubectl apply -f k8s/kafka-deployment.yaml
kubectl wait --for=condition=ready pod -l app=zookeeper -n e-commerce --timeout=120s
kubectl wait --for=condition=ready pod -l app=kafka -n e-commerce --timeout=120s
```

### Phase 2: ConfigMap
```bash
# Deploy configuration
kubectl apply -f k8s/configmap.yaml

# Verify
kubectl get configmap -n e-commerce
```

### Phase 3: Microservices (Business Logic)
```bash
# Deploy in this order (dependencies first):
kubectl apply -f k8s/user-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=user-service -n e-commerce --timeout=120s

kubectl apply -f k8s/inventory-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=inventory-service -n e-commerce --timeout=120s

kubectl apply -f k8s/cart-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=cart-service -n e-commerce --timeout=120s

kubectl apply -f k8s/order-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=order-service -n e-commerce --timeout=120s

kubectl apply -f k8s/payment-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=payment-service -n e-commerce --timeout=120s

kubectl apply -f k8s/invoice-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=invoice-service -n e-commerce --timeout=120s

kubectl apply -f k8s/delivery-service-deployment.yaml
kubectl wait --for=condition=ready pod -l app=delivery-service -n e-commerce --timeout=120s
```

### Phase 4: API Gateway (Entry Point)
```bash
# Deploy gateway after all services are ready
kubectl apply -f k8s/api-gateway-deployment.yaml
kubectl wait --for=condition=ready pod -l app=api-gateway -n e-commerce --timeout=120s
```

### Phase 5: Routing & Auto-Scaling
```bash
# Deploy ingress
kubectl apply -f k8s/ingress.yaml

# Deploy horizontal pod autoscaler
kubectl apply -f k8s/hpa.yaml

# Verify
kubectl get ingress -n e-commerce
kubectl get hpa -n e-commerce
```

## Verification Steps

### 1. Check Pod Status
```bash
# All pods should be Running
kubectl get pods -n e-commerce

# Check pod details
kubectl describe pod <pod-name> -n e-commerce
```

### 2. Check Services
```bash
# Verify all services are created and have cluster IPs
kubectl get services -n e-commerce
```

### 3. Check Logs
```bash
# Check specific pod logs
kubectl logs -f <pod-name> -n e-commerce

# Check last 100 lines
kubectl logs --tail=100 <pod-name> -n e-commerce
```

### 4. Test Connectivity
```bash
# Access API Gateway
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
curl http://localhost:8080/actuator/health

# Test service communication
kubectl exec -it <pod-name> -n e-commerce -- /bin/sh
curl http://user-service:8081/actuator/health
```

### 5. Check Health Status
```bash
# Check readiness of all pods
kubectl get pods -n e-commerce -o wide

# Detailed health check
kubectl get pods -n e-commerce -o jsonpath='{.items[*].status.conditions[?(@.type=="Ready")]}'
```

## Troubleshooting

### Pod Stuck in Pending
```bash
# Check events
kubectl describe pod <pod-name> -n e-commerce

# Check node resources
kubectl top nodes
kubectl describe nodes
```

### Pod Stuck in CrashLoopBackOff
```bash
# Check logs
kubectl logs <pod-name> -n e-commerce

# Check previous logs if crashed
kubectl logs --previous <pod-name> -n e-commerce
```

### ImagePullBackOff
```bash
# Verify images are available in registry
docker push <image-name>

# Or verify local images
docker images | grep e-commerce

# Check image pull secrets
kubectl get secrets -n e-commerce
kubectl describe secret <secret-name> -n e-commerce
```

### Database Connection Issues
```bash
# Test MySQL connectivity
kubectl run -it --rm mysql-test --image=mysql:8.0 --restart=Never -n e-commerce -- \
  mysql -h mysql -u root -proot -e "SELECT 1"

# Test from pod
kubectl exec -it <service-pod> -n e-commerce -- \
  mysql -h mysql -u root -proot -e "SHOW DATABASES"
```

### Kafka Connection Issues
```bash
# Test from pod
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-broker-api-versions.sh --bootstrap-server=localhost:9092

# Check Kafka logs
kubectl logs <kafka-pod> -n e-commerce
```

## Cleanup

```bash
# Delete all resources in namespace
kubectl delete namespace e-commerce

# Or delete specific resources
kubectl delete deployment --all -n e-commerce
kubectl delete service --all -n e-commerce
kubectl delete configmap --all -n e-commerce
```

## Monitoring Setup

### Port Forwarding to Monitoring Stack
```bash
# Prometheus
kubectl port-forward svc/prometheus 9090:9090 -n e-commerce

# Grafana
kubectl port-forward svc/grafana 3000:3000 -n e-commerce
# Access at http://localhost:3000 (admin/admin)
```

## Next Steps - Additional Improvements Needed

### Security
- [ ] Use external secret management (HashiCorp Vault, AWS Secrets Manager)
- [ ] Configure RBAC (ServiceAccounts, Roles, RoleBindings)
- [ ] Implement NetworkPolicies for service isolation
- [ ] Enable Pod Security Policies

### Configuration Management
- [ ] Add database names to ConfigMap (currently hardcoded in deployments)
- [ ] Create separate configs for dev/staging/prod environments
- [ ] Use Kustomize or Helm for template management

### Database Management
- [ ] Replace Hibernate `ddl-auto: update` with Flyway/Liquibase migrations
- [ ] Use StatefulSet for MySQL (not Deployment)
- [ ] Configure proper backup strategy for PersistentVolumes

### Infrastructure Improvements
- [ ] Increase replicas for MySQL, Kafka, Zookeeper (currently 1 = single point of failure)
- [ ] Add PersistentVolumes for Redis (currently ephemeral)
- [ ] Configure proper storage classes
- [ ] Add resource requests/limits documentation

### Networking
- [ ] Configure TLS/HTTPS in Ingress
- [ ] Add certificate management (cert-manager)
- [ ] Update Ingress host from `e-commerce.local` to actual domain
- [ ] Add NetworkPolicies

### Monitoring & Logging
- [ ] Deploy complete monitoring stack (already partially configured)
- [ ] Set up centralized logging (ELK stack or cloud-native alternative)
- [ ] Configure alerting rules

### High Availability
- [ ] Add pod disruption budgets
- [ ] Configure cluster autoscaling
- [ ] Implement cross-zone deployments
