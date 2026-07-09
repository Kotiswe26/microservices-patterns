# E-Commerce Kubernetes Deployment Script (Windows PowerShell)
param(
    [string]$Namespace = "e-commerce"
)

# Colors
function Write-Info {
    Write-Host "[INFO]" -ForegroundColor Green -NoNewline
    Write-Host " $($args -join ' ')"
}

function Write-Error {
    Write-Host "[ERROR]" -ForegroundColor Red -NoNewline
    Write-Host " $($args -join ' ')"
}

function Write-Warn {
    Write-Host "[WARN]" -ForegroundColor Yellow -NoNewline
    Write-Host " $($args -join ' ')"
}

Write-Info "=== E-Commerce Kubernetes Deployment ==="
Write-Info "Namespace: $Namespace"
Write-Info ""

# Create namespace
Write-Info "Setting up namespace..."
kubectl get namespace $Namespace >$null 2>&1
if ($LASTEXITCODE -ne 0) {
    kubectl create namespace $Namespace
}

# Phase 1: Infrastructure
Write-Info "=== Phase 1: Infrastructure Services ==="
Write-Info "Deploying MySQL..."
kubectl apply -f mysql-deployment.yaml
Start-Sleep -Seconds 10

Write-Info "Deploying Redis..."
kubectl apply -f redis-deployment.yaml
Start-Sleep -Seconds 5

Write-Info "Deploying Kafka..."
kubectl apply -f kafka-deployment.yaml
Start-Sleep -Seconds 15

# Phase 2: Configuration
Write-Info ""
Write-Info "=== Phase 2: Configuration ==="
kubectl apply -f configmap.yaml

# Phase 3: Microservices
Write-Info ""
Write-Info "=== Phase 3: Microservices ==="
Write-Info "Deploying User Service..."
kubectl apply -f auth-service-deployment.yaml
kubectl apply -f user-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Inventory Service..."
kubectl apply -f inventory-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Cart Service..."
kubectl apply -f cart-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Order Service..."
kubectl apply -f order-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Payment Service..."
kubectl apply -f payment-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Invoice Service..."
kubectl apply -f invoice-service-deployment.yaml
Start-Sleep -Seconds 3

Write-Info "Deploying Delivery Service..."
kubectl apply -f delivery-service-deployment.yaml
Start-Sleep -Seconds 3

# Phase 4: API Gateway
Write-Info ""
Write-Info "=== Phase 4: API Gateway ==="
kubectl apply -f api-gateway-deployment.yaml
Start-Sleep -Seconds 5

# Phase 5: Ingress and HPA
Write-Info ""
Write-Info "=== Phase 5: Routing and Auto-scaling ==="
kubectl apply -f ingress.yaml
kubectl apply -f hpa.yaml

# Show status
Write-Info ""
Write-Info "=== Deployment Status ==="
Write-Info "Pods:"
kubectl get pods -n $Namespace -o wide

Write-Info ""
Write-Info "Services:"
kubectl get services -n $Namespace

Write-Info ""
Write-Info "Deployments:"
kubectl get deployments -n $Namespace

Write-Info ""
Write-Info "All deployments have been applied! Check pod status above."
Write-Info ""
Write-Info "To port-forward API Gateway:"
Write-Info "kubectl port-forward svc/api-gateway 8080:8080 -n $Namespace"
