# E-Commerce Kubernetes Deployment Script (Windows PowerShell)
# Usage: .\deploy.ps1

param(
    [string]$Namespace = "e-commerce",
    [string]$Timeout = "300"
)

# Configuration
$ErrorActionPreference = "Stop"
$WarningPreference = "Continue"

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

# Pre-flight checks
function Check-Prerequisites {
    Write-Info "=== Pre-flight Checks ==="
    
    # Check kubectl
    if (-not (Get-Command kubectl -ErrorAction SilentlyContinue)) {
        Write-Error "kubectl not found. Please install kubectl first."
        exit 1
    }
    Write-Info "kubectl found: $(kubectl version --short)"
    
    # Check cluster connection
    try {
        kubectl cluster-info *> $null
        Write-Info "Connected to Kubernetes cluster"
    } catch {
        Write-Error "Cannot connect to Kubernetes cluster. Please configure kubectl context."
        exit 1
    }
    
    # Check namespace
    $ns = kubectl get namespace $Namespace -ErrorAction SilentlyContinue
    if (-not $ns) {
        Write-Info "Creating namespace $Namespace..."
        kubectl create namespace $Namespace | Out-Null
    } else {
        Write-Info "Namespace $Namespace already exists"
    }
    
    Write-Info ""
}

# Deploy function
function Deploy-File {
    param(
        [string]$FilePath,
        [string]$WaitLabel = "",
        [int]$WaitTimeout = 120
    )
    
    if (Test-Path $FilePath) {
        Write-Info "Deploying: $FilePath"
        kubectl apply -f $FilePath | Out-Null
        
        if ($WaitLabel) {
            Write-Info "Waiting for $WaitLabel to be ready (${WaitTimeout}s timeout)..."
            try {
                $timer = 0
                while ($timer -lt $WaitTimeout) {
                    $ready = kubectl get pods -l "app=$WaitLabel" -n $Namespace -o "jsonpath={.items[0].status.conditions[?(@.type=='Ready')].status}" 2>$null
                    if ($ready -eq "True") {
                        Write-Info "OK $WaitLabel is ready"
                        return
                    }
                    Start-Sleep -Seconds 5
                    $timer += 5
                }
                Write-Warn "WARN $WaitLabel did not reach ready state within timeout"
            } catch {
                Write-Warn "Error waiting for $WaitLabel : $_"
            }
        }
    } else {
        Write-Error "File not found: $FilePath"
        exit 1
    }
}

# Main deployment
function Start-Deployment {
    Write-Info "=== E-Commerce Kubernetes Deployment (PowerShell) ==="
    Write-Info "Namespace: $Namespace"
    Write-Info "Timeout: ${Timeout}s"
    Write-Info ""
    
    # Pre-flight checks
    Check-Prerequisites
    
    # Get k8s directory
    $ScriptDir = Split-Path $MyInvocation.MyCommand.Path
    Push-Location $ScriptDir
    
    try {
        # Phase 2: Configuration (secrets + DB init first)
        Write-Info "=== Phase 2: Configuration ==="
        Deploy-File "secret.yaml"
        Deploy-File "mysql-init-configmap.yaml"
        Deploy-File "configmap.yaml"
        Write-Info ""
        
        # Phase 3: Infrastructure
        Write-Info "=== Phase 3: Infrastructure Services ==="
        Deploy-File "mysql-deployment.yaml" "mysql" 300
        Start-Sleep -Seconds 10
        Deploy-File "redis-deployment.yaml" "redis" 120
        Start-Sleep -Seconds 5
        Deploy-File "kafka-deployment.yaml" "zookeeper" 120
        Start-Sleep -Seconds 10
        Write-Info "Waiting for Kafka broker..."
        kubectl wait --for=condition=ready pod -l "app=kafka" -n $Namespace --timeout=120s 2>$null | Out-Null
        Write-Info ""
        
        # Phase 4: Microservices
        Write-Info "=== Phase 4: Microservices ==="
        Deploy-File "auth-service-deployment.yaml" "auth-service" 180
        Start-Sleep -Seconds 5
        Deploy-File "user-service-deployment.yaml" "user-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "inventory-service-deployment.yaml" "inventory-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "cart-service-deployment.yaml" "cart-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "order-service-deployment.yaml" "order-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "payment-service-deployment.yaml" "payment-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "invoice-service-deployment.yaml" "invoice-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "delivery-service-deployment.yaml" "delivery-service" 120
        Start-Sleep -Seconds 5
        Deploy-File "notification-service-deployment.yaml" "notification-service" 120
        Write-Info ""
        
        # Phase 5: API Gateway + Frontend
        Write-Info "=== Phase 5: API Gateway and Frontend ==="
        Deploy-File "api-gateway-deployment.yaml" "api-gateway" 120
        Start-Sleep -Seconds 5
        Deploy-File "frontend-deployment.yaml" "ecommerce-ui" 120
        Write-Info ""
        
        # Phase 6: Routing & Auto-scaling
        Write-Info "=== Phase 6: Routing and Auto-scaling ==="
        Deploy-File "ingress.yaml"
        Deploy-File "hpa.yaml"
        Write-Info ""
        
        # Verification
        Write-Info "=== Deployment Verification ==="
        Write-Info "Checking all pods..."
        kubectl get pods -n $Namespace
        Write-Info ""
        
        Write-Info "Checking services..."
        kubectl get services -n $Namespace
        Write-Info ""
        
        Write-Info "Checking deployments..."
        kubectl get deployments -n $Namespace
        Write-Info ""
        
        # Final status
        $readyCount = (kubectl get pods -n $Namespace --field-selector=status.phase=Running --no-headers 2>$null | Measure-Object -Line).Lines
        $totalCount = (kubectl get pods -n $Namespace --no-headers 2>$null | Measure-Object -Line).Lines
        
        Write-Info "=== Deployment Status ==="
        Write-Info "Pods Ready: $readyCount / $totalCount"
        
        if ($readyCount -eq $totalCount -and $totalCount -gt 0) {
            Write-Info "OK All services deployed successfully!"
            Write-Info ""
            Write-Info "Next steps:"
            Write-Info "1. Open frontend (port-forward UI service):"
            Write-Info "   kubectl port-forward svc/ecommerce-ui 4200:80 -n $Namespace"
            Write-Info "   Open http://localhost:4200"
            Write-Info ""
            Write-Info "2. Or port-forward API Gateway directly:"
            Write-Info "   kubectl port-forward svc/api-gateway 8080:8080 -n $Namespace"
            Write-Info "   kubectl logs -f <pod-name> -n $Namespace"
        } else {
            Write-Warn "Some services are not yet ready. Please check pod logs for details."
            Write-Warn "kubectl logs -f <pod-name> -n $Namespace"
        }
        
    } finally {
        Pop-Location
    }
}

# Run deployment
Start-Deployment
