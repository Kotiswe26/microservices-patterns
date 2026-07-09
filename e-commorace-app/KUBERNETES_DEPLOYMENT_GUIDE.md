# Kubernetes Deployment Guide

Reference guide for the e-commerce platform on Kubernetes: architecture, build, operations, troubleshooting, and cleanup.

**To deploy in order**, use the runbook: [KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md) (or `START.ps1` on Windows).

## Table of Contents

1. [Prerequisites](#prerequisites)
2. [Architecture Overview](#architecture-overview)
3. [Pre-Deployment Setup](#pre-deployment-setup)
4. [Building and Pushing Docker Images](#building-and-pushing-docker-images)
5. [Deploy to Cluster](#deploy-to-cluster)
6. [Verification and Testing](#verification-and-testing)
7. [Scaling and Management](#scaling-and-management)
8. [Troubleshooting](#troubleshooting)
9. [Monitoring and Observability](#monitoring-and-observability)
10. [Advanced Configuration](#advanced-configuration)
11. [Cleanup](#cleanup)
12. [Best Practices](#best-practices)

---

## Prerequisites

### Required Software

- **Kubernetes Cluster** (v1.20+)
  - Minikube, Kind, or cloud provider (AWS EKS, GKE, AKS)
- **kubectl** (v1.20+)
- **Docker** (v20.10+)
- **Helm** (v3.0+) - Optional for advanced deployments
- **Gradle** (v8.0+) - For building applications

### Verify Prerequisites

```bash
# Check kubectl version
kubectl version --client

# Check Docker version
docker --version

# Check Gradle version
gradle --version

# Check cluster connection
kubectl cluster-info
kubectl get nodes
```

---

## Architecture Overview

### Microservices

| Service | Port | Description |
|---------|------|-------------|
| api-gateway | 8080 | API Gateway (routes via K8s service DNS) |
| user-service | 8081 | User management |
| cart-service | 8082 | Shopping cart management |
| order-service | 8083 | Order processing |
| payment-service | 8084 | Payment processing |
| invoice-service | 8085 | Invoice generation |
| inventory-service | 8086 | Inventory management |
| delivery-service | 8087 | Delivery tracking |

Replica counts and resource limits are defined in `k8s/*-deployment.yaml` (often `1` for local Minikube).

### Infrastructure Services

| Service | Port | Description |
|---------|------|-------------|
| MySQL | 3306 | Database |
| Redis | 6379 | Caching and rate limiting |
| Kafka | 9092 | Message broker |
| Zookeeper | 2181 | Kafka coordination |

---

## Pre-Deployment Setup

### 1. Clone the Repository

```bash
cd /path/to/workspace
git clone <repository-url>
cd e-commorace-app
```

### 2. Configure Environment Variables

Create a `.env` file for local testing:

```bash
cat > .env << EOF
MYSQL_ROOT_PASSWORD=root
MYSQL_DATABASE=user_service
KAFKA_BROKER_ID=1
ZOOKEEPER_CLIENT_PORT=2181
REDIS_PORT=6379
EOF
```

### 3. Update Kubernetes Configurations

Review and modify the following files in the `k8s/` directory:

- `configmap.yaml` - Update configuration values
- `secret.yaml` - Update sensitive data (passwords, API keys)
- `hpa.yaml` - Adjust Horizontal Pod Autoscaler settings
- `ingress.yaml` - Configure ingress rules for your domain

---

## Building and Pushing Docker Images

### 1. Build JAR Files

```bash
# Build all services
gradle bootJar -x test

# Or build individual services
gradle :user-service:bootJar -x test
gradle :cart-service:bootJar -x test
gradle :order-service:bootJar -x test
gradle :payment-service:bootJar -x test
gradle :invoice-service:bootJar -x test
gradle :inventory-service:bootJar -x test
gradle :delivery-service:bootJar -x test
gradle :api-gateway:bootJar -x test
```

### 2. Build Docker Images

```bash
# Build all images using docker-compose
docker-compose build

# Or build individual images
docker build -t user-service:1.0.0 ./user-service
docker build -t cart-service:1.0.0 ./cart-service
docker build -t order-service:1.0.0 ./order-service
docker build -t payment-service:1.0.0 ./payment-service
docker build -t invoice-service:1.0.0 ./invoice-service
docker build -t inventory-service:1.0.0 ./inventory-service
docker build -t delivery-service:1.0.0 ./delivery-service
docker build -t api-gateway:1.0.0 ./api-gateway
```

### 3. Tag Images for Registry

Replace `<your-registry>` with your Docker registry (Docker Hub, ECR, GCR, etc.)

```bash
# Tag images
docker tag user-service:1.0.0 <your-registry>/user-service:1.0.0
docker tag cart-service:1.0.0 <your-registry>/cart-service:1.0.0
docker tag order-service:1.0.0 <your-registry>/order-service:1.0.0
docker tag payment-service:1.0.0 <your-registry>/payment-service:1.0.0
docker tag invoice-service:1.0.0 <your-registry>/invoice-service:1.0.0
docker tag inventory-service:1.0.0 <your-registry>/inventory-service:1.0.0
docker tag delivery-service:1.0.0 <your-registry>/delivery-service:1.0.0
docker tag api-gateway:1.0.0 <your-registry>/api-gateway:1.0.0
```

### 4. Push Images to Registry

```bash
# Login to registry (if needed)
docker login <your-registry>

# Push images
docker push <your-registry>/user-service:1.0.0
docker push <your-registry>/cart-service:1.0.0
docker push <your-registry>/order-service:1.0.0
docker push <your-registry>/payment-service:1.0.0
docker push <your-registry>/invoice-service:1.0.0
docker push <your-registry>/inventory-service:1.0.0
docker push <your-registry>/delivery-service:1.0.0
docker push <your-registry>/api-gateway:1.0.0
```

### 5. Update Kubernetes Manifests

Update the image references in all deployment manifests in the `k8s/` directory:

```bash
# Example for user-service-deployment.yaml
# Change: image: user-service:1.0.0
# To: image: <your-registry>/user-service:1.0.0

# Use sed to update all manifests (Linux/Mac)
find k8s -name "*-deployment.yaml" -exec sed -i 's|image: .*:1.0.0|image: <your-registry>/\1:1.0.0|g' {} \;

# Or manually update each file
```

---

## Deploy to Cluster

Ordered `kubectl` commands, checklist, and manifest changelog live in **[KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md)**.

| Method | When to use |
|--------|-------------|
| `KUBERNETES_DEPLOYMENT_STEPS.md` | Manual step-by-step deploy |
| `START.ps1` | Windows + Minikube full startup |
| `k8s/deploy.ps1` / `k8s/deploy.sh` | Scripted apply of all manifests |

**Default secret** (`k8s/secret.yaml`): base64 `cm9vdA==` decodes to `root` / `root`. Override before production.

---

## Verification and Testing

### 1. Check All Pods

```bash
# Get all pods in the namespace
kubectl get pods -n e-commerce

# Watch pod status
kubectl get pods -n e-commerce -w

# Check pod details
kubectl describe pod <pod-name> -n e-commerce
```

### 2. Check Services

```bash
# Get all services
kubectl get svc -n e-commerce

# Get service details
kubectl describe svc <service-name> -n e-commerce
```

### 3. Check Deployments

```bash
# Get all deployments
kubectl get deployments -n e-commerce

# Check deployment status
kubectl rollout status deployment/<deployment-name> -n e-commerce
```

### 4. Test Service Connectivity

#### 4.1 Port Forwarding for Local Testing

```bash
# Forward API Gateway
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce

# Forward individual services (for testing)
kubectl port-forward svc/user-service 8081:8081 -n e-commerce
kubectl port-forward svc/cart-service 8082:8082 -n e-commerce
kubectl port-forward svc/order-service 8083:8083 -n e-commerce
```

#### 4.2 Test Health Endpoints

```bash
# Test API Gateway health
curl http://localhost:8080/actuator/health

# Test user service health
curl http://localhost:8081/actuator/health

# Test cart service health
curl http://localhost:8082/actuator/health
```

#### 4.3 Test API Endpoints

```bash
# Create a user
curl -X POST http://localhost:8080/api/users \
  -H "Content-Type: application/json" \
  -d '{
    "username": "testuser",
    "email": "test@example.com",
    "password": "password123",
    "firstName": "Test",
    "lastName": "User",
    "phoneNumber": "1234567890"
  }'

# Get user by ID
curl http://localhost:8080/api/users/1

# Get all users
curl http://localhost:8080/api/users
```

### 5. Check Logs

```bash
# Get logs for all pods
kubectl logs -l app=user-service -n e-commerce --tail=100
kubectl logs -l app=cart-service -n e-commerce --tail=100
kubectl logs -l app=order-service -n e-commerce --tail=100
kubectl logs -l app=payment-service -n e-commerce --tail=100
kubectl logs -l app=invoice-service -n e-commerce --tail=100
kubectl logs -l app=inventory-service -n e-commerce --tail=100
kubectl logs -l app=delivery-service -n e-commerce --tail=100
kubectl logs -l app=api-gateway -n e-commerce --tail=100

# Follow logs in real-time
kubectl logs -f -l app=user-service -n e-commerce
```

### 6. Check Resource Usage

```bash
# Get resource usage for pods
kubectl top pods -n e-commerce

# Get resource usage for nodes
kubectl top nodes
```

---

## Scaling and Management

### 1. Manual Scaling

```bash
# Scale a deployment
kubectl scale deployment user-service --replicas=3 -n e-commerce

# Scale multiple deployments
kubectl scale deployment user-service,cart-service,order-service --replicas=3 -n e-commerce

# Verify scaling
kubectl get pods -n e-commerce
```

### 2. Horizontal Pod Autoscaler (HPA)

The HPA is configured in `k8s/hpa.yaml`. To modify:

```bash
# Edit HPA configuration
kubectl edit hpa user-service -n e-commerce

# View HPA status
kubectl get hpa -n e-commerce

# View HPA details
kubectl describe hpa user-service -n e-commerce
```

### 3. Rolling Updates

```bash
# Update image
kubectl set image deployment/user-service user-service=<your-registry>/user-service:1.0.1 -n e-commerce

# Watch rollout status
kubectl rollout status deployment/user-service -n e-commerce

# Rollback if needed
kubectl rollout undo deployment/user-service -n e-commerce

# View rollout history
kubectl rollout history deployment/user-service -n e-commerce
```

### 4. ConfigMap and Secret Updates

```bash
# Update ConfigMap
kubectl edit configmap app-config -n e-commerce

# Update Secret
kubectl edit secret db-secret -n e-commerce

# Restart pods to pick up changes
kubectl rollout restart deployment/user-service -n e-commerce
kubectl rollout restart deployment/cart-service -n e-commerce
kubectl rollout restart deployment/order-service -n e-commerce
kubectl rollout restart deployment/payment-service -n e-commerce
kubectl rollout restart deployment/invoice-service -n e-commerce
kubectl rollout restart deployment/inventory-service -n e-commerce
kubectl rollout restart deployment/delivery-service -n e-commerce
kubectl rollout restart deployment/api-gateway -n e-commerce
```

---

## Troubleshooting

### 1. Pod Not Starting

```bash
# Check pod status
kubectl get pods -n e-commerce

# Describe pod for detailed information
kubectl describe pod <pod-name> -n e-commerce

# Check pod logs
kubectl logs <pod-name> -n e-commerce

# Check previous container logs if pod crashed
kubectl logs <pod-name> -n e-commerce --previous
```

### 2. Service Not Accessible

```bash
# Check service endpoints
kubectl get endpoints <service-name> -n e-commerce

# Check service configuration
kubectl describe svc <service-name> -n e-commerce

# Test from within cluster
kubectl run -it --rm debug --image=busybox --restart=Never -- wget -O- http://<service-name>:<port>/actuator/health
```

### 3. Database Connection Issues

```bash
# Check MySQL pod status
kubectl get pods -l app=mysql -n e-commerce

# Check MySQL logs
kubectl logs -l app=mysql -n e-commerce

# Connect to MySQL pod
kubectl exec -it <mysql-pod-name> -n e-commerce -- mysql -uroot -proot

# Test connection from application pod
kubectl exec -it <app-pod-name> -n e-commerce -- nc -zv mysql 3306
```

### 4. Kafka Connection Issues

```bash
# Check Kafka pod status
kubectl get pods -l app=kafka -n e-commerce

# Check Kafka logs
kubectl logs -l app=kafka -n e-commerce

# Check Zookeeper status
kubectl get pods -l app=zookeeper -n e-commerce

# Test Kafka connection
kubectl exec -it <kafka-pod-name> -n e-commerce -- kafka-topics --bootstrap-server localhost:9092 --list
```

### 5. Resource Limits

```bash
# Check pod resource usage
kubectl top pods -n e-commerce

# Check if pods are being evicted
kubectl get events -n e-commerce --sort-by='.lastTimestamp'

# Adjust resource limits in deployment manifests
kubectl edit deployment <deployment-name> -n e-commerce
```

### 6. Common Issues and Solutions

#### Issue: ImagePullBackOff
**Solution:**
```bash
# Check if image exists
docker pull <your-registry>/user-service:1.0.0

# Check image pull secrets (if using private registry)
kubectl get secrets -n e-commerce

# Create image pull secret if needed
kubectl create secret docker-registry regcred \
  --docker-server=<your-registry> \
  --docker-username=<username> \
  --docker-password=<password> \
  -n e-commerce

# Add image pull secret to service account
kubectl patch serviceaccount default -p '{"imagePullSecrets": [{"name": "regcred"}]}' -n e-commerce
```

#### Issue: CrashLoopBackOff
**Solution:**
```bash
# Check logs
kubectl logs <pod-name> -n e-commerce --previous

# Check if application is trying to connect to unavailable services
kubectl describe pod <pod-name> -n e-commerce

# Ensure dependencies are running before deploying application
kubectl wait --for=condition=ready pod -l app=mysql -n e-commerce
```

#### Issue: Service Not Resolving
**Solution:**
```bash
# Check DNS
kubectl run -it --rm debug --image=busybox --restart=Never -- nslookup mysql.e-commerce

# Check service DNS
kubectl run -it --rm debug --image=busybox --restart=Never -- nslookup mysql.e-commerce.svc.cluster.local

# Verify service selector
kubectl describe svc <service-name> -n e-commerce
```

---

## Monitoring and Observability

### 1. Enable Metrics

The application includes Spring Boot Actuator endpoints for monitoring:

```bash
# Access metrics endpoint
kubectl port-forward svc/user-service 8081:8081 -n e-commerce
curl http://localhost:8081/actuator/metrics

# Access Prometheus metrics
curl http://localhost:8081/actuator/prometheus
```

### 2. Install Prometheus (Optional)

```bash
# Add Prometheus Helm repository
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo update

# Install Prometheus
helm install prometheus prometheus-community/kube-prometheus-stack -n monitoring --create-namespace

# Configure Prometheus to scrape application pods
# Update prometheus values to include service discovery for e-commerce namespace
```

### 3. Install Grafana (Optional)

```bash
# Grafana is included with kube-prometheus-stack
# Access Grafana dashboard
kubectl port-forward svc/prometheus-grafana 3000:80 -n monitoring

# Default credentials: admin / prom-operator
```

---

## Advanced Configuration

### 1. Using Helm Chart

Create a Helm chart for easier deployment:

```bash
# Create Helm chart structure
helm create e-commerce-chart

# Copy Kubernetes manifests to templates/
cp k8s/*.yaml e-commerce-chart/templates/

# Update values.yaml for configuration
# Customize the Helm chart as needed

# Install using Helm
helm install e-commerce e-commerce-chart -n e-commerce --create-namespace

# Upgrade using Helm
helm upgrade e-commerce e-commerce-chart -n e-commerce

# Uninstall using Helm
helm uninstall e-commerce -n e-commerce
```

### 2. Configuring Persistent Storage

For production, use proper storage classes:

```bash
# List available storage classes
kubectl get storageclass

# Update PVCs to use appropriate storage class
# Edit deployment manifests to use production storage
```

### 3. Configuring TLS/SSL

```bash
# Create TLS secret
kubectl create secret tls tls-secret \
  --cert=path/to/cert.crt \
  --key=path/to/cert.key \
  -n e-commerce

# Update ingress to use TLS
# Add TLS configuration to ingress.yaml
```

### 4. Configuring Network Policies

```bash
# Create network policy to restrict traffic
cat > k8s/network-policy.yaml << EOF
apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
metadata:
  name: e-commerce-network-policy
  namespace: e-commerce
spec:
  podSelector: {}
  policyTypes:
  - Ingress
  - Egress
  ingress:
  - from:
    - namespaceSelector:
        matchLabels:
          name: e-commerce
  egress:
  - to:
    - namespaceSelector:
        matchLabels:
          name: e-commerce
  - to:
    - namespaceSelector: {}
    ports:
    - protocol: TCP
      port: 53
    - protocol: UDP
      port: 53
EOF

kubectl apply -f k8s/network-policy.yaml
```

---

## Cleanup

### 1. Delete All Resources

```bash
# Delete all resources in namespace
kubectl delete namespace e-commerce

# Or delete individual resources
kubectl delete -f k8s/ -n e-commerce
```

### 2. Delete Persistent Volumes

```bash
# Delete PVCs (this will delete data!)
kubectl delete pvc -n e-commerce --all

# Delete PVs if they are dynamically provisioned
kubectl delete pv -l app=mysql
```

### 3. Clean Up Local Resources

```bash
# Remove Docker images
docker rmi user-service:1.0.0
docker rmi cart-service:1.0.0
docker rmi order-service:1.0.0
docker rmi payment-service:1.0.0
docker rmi invoice-service:1.0.0
docker rmi inventory-service:1.0.0
docker rmi delivery-service:1.0.0
docker rmi api-gateway:1.0.0

# Remove build artifacts
gradle clean
```

---

## Best Practices

1. **Use Namespaces**: Organize resources in namespaces for better isolation
2. **Resource Limits**: Always set resource requests and limits
3. **Health Checks**: Configure liveness and readiness probes
4. **Secrets Management**: Use Kubernetes secrets for sensitive data
5. **Image Tags**: Use specific image tags, not `latest`
6. **Rolling Updates**: Use rolling updates for zero-downtime deployments
7. **Monitoring**: Implement monitoring and alerting
8. **Backup**: Regularly backup databases and configuration
9. **Security**: Use network policies and RBAC for security
10. **Documentation**: Keep deployment documentation up to date

---

## Support and Resources

- [Kubernetes Documentation](https://kubernetes.io/docs/)
- [Spring Boot on Kubernetes](https://spring.io/guides/topicals/spring-boot-kubernetes/)
- [Docker Documentation](https://docs.docker.com/)
- [Helm Documentation](https://helm.sh/docs/)

---

## Summary

| Document | Purpose |
|----------|---------|
| **This guide** | Architecture, build, verify, troubleshoot, scale, cleanup |
| **[KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md)** | Ordered deploy runbook and checklist |
| **[KUBERNETES_FIXES_APPLIED.md](KUBERNETES_FIXES_APPLIED.md)** | All fixes applied (17 issues) |

For production deployments, consider:
- Using a managed Kubernetes service (EKS, GKE, AKS)
- Implementing proper CI/CD pipelines
- Setting up monitoring and alerting
- Configuring backup and disaster recovery
- Implementing security best practices
- Using service mesh (Istio, Linkerd) for advanced traffic management
