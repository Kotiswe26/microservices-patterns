# ============================================================
#  E-Commerce — ONE script to start everything for testing
#  Run:  .\start.ps1   (same file if you type START.ps1 on Windows)
#        .\start.ps1 -BuildImages
#        .\start.ps1 -PortForwardOnly
#  Or double-click:  start.bat
#  Stop:            .\stop.ps1  or  stop.bat
# ============================================================

param(
    [switch]$BuildImages,
    [switch]$PortForwardOnly,
    [int]$MinikubeMemoryMb = 8192
)

$Namespace = "e-commerce"
$K8sDir    = Join-Path $PSScriptRoot "k8s"
$PidFile   = Join-Path $PSScriptRoot ".port-forward.pids"
$ErrorActionPreference = "Continue"

function Write-Step  { Write-Host "`n[$(Get-Date -Format 'HH:mm:ss')] $args" -ForegroundColor Cyan }
function Write-OK    { Write-Host "  OK  $args" -ForegroundColor Green }
function Write-Fail  { Write-Host "  ERR $args" -ForegroundColor Red }
function Write-Warn  { Write-Host "  WARN $args" -ForegroundColor Yellow }

$PortForwards = @(
    @{ Local = 8080; Service = "api-gateway";          Remote = 8080 },
    @{ Local = 8081; Service = "user-service";         Remote = 8081 },
    @{ Local = 8082; Service = "cart-service";         Remote = 8082 },
    @{ Local = 8083; Service = "order-service";        Remote = 8083 },
    @{ Local = 8084; Service = "payment-service";      Remote = 8084 },
    @{ Local = 8085; Service = "invoice-service";      Remote = 8085 },
    @{ Local = 8086; Service = "inventory-service";    Remote = 8086 },
    @{ Local = 8087; Service = "delivery-service";     Remote = 8087 },
    @{ Local = 8088; Service = "notification-service"; Remote = 8088 },
    @{ Local = 3307; Service = "mysql";                Remote = 3306 },
    @{ Local = 6379; Service = "redis";                Remote = 6379 },
    @{ Local = 9092; Service = "kafka";                Remote = 9092 },
    @{ Local = 9411; Service = "zipkin";               Remote = 9411 }
)

function Stop-PortForwards {
    if (Test-Path $PidFile) {
        Get-Content $PidFile | ForEach-Object {
            $procId = $_.Trim()
            if ($procId -match '^\d+$') {
                Stop-Process -Id ([int]$procId) -Force -ErrorAction SilentlyContinue
            }
        }
        Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
    }
    Get-Process kubectl -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 1
}

function Start-PortForwards {
    Stop-PortForwards

    Write-Step "Port-forwarding $($PortForwards.Count) services"
    $pids = @()

    foreach ($f in $PortForwards) {
        $local  = $f.Local
        $svc    = $f.Service
        $remote = $f.Remote

        kubectl get svc $svc -n $Namespace 2>$null | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Write-Warn "Service $svc missing - skip localhost:$local"
            continue
        }

        $inUse = Get-NetTCPConnection -LocalPort $local -State Listen -ErrorAction SilentlyContinue
        if ($inUse) {
            Write-Warn "Port $local busy - skip $svc"
            continue
        }

        $argList = @(
            "-NoProfile", "-WindowStyle", "Hidden",
            "-Command", "kubectl port-forward svc/$svc ${local}:${remote} -n $Namespace"
        )
        $proc = Start-Process powershell -ArgumentList $argList -PassThru -WindowStyle Hidden
        $pids += $proc.Id
        Write-OK "$svc -> http://localhost:$local"
        Start-Sleep -Milliseconds 600
    }

    if ($pids.Count -gt 0) {
        $pids | Set-Content $PidFile
    }
}

function Reset-KafkaZookeeper {
    Write-Step "Reset Kafka + Zookeeper (prevents cluster-id / session errors)"
    kubectl scale deployment kafka -n $Namespace --replicas=0 2>$null
    kubectl wait --for=delete pod -l app=kafka -n $Namespace --timeout=90s 2>$null
    kubectl delete pod -n $Namespace -l app=zookeeper --wait=true 2>$null
    kubectl wait --for=condition=ready pod -l app=zookeeper -n $Namespace --timeout=120s
    if ($LASTEXITCODE -ne 0) { return $false }
    Start-Sleep -Seconds 12
    kubectl scale deployment kafka -n $Namespace --replicas=1 2>$null
    kubectl wait --for=condition=ready pod -l app=kafka -n $Namespace --timeout=300s
    if ($LASTEXITCODE -ne 0) {
        kubectl logs -n $Namespace -l app=kafka --tail=20 2>$null
        return $false
    }
    Write-OK "Kafka + Zookeeper ready"
    return $true
}

function Show-TestingSummary {
    Write-Step "Ready for testing"
    Write-Host "  Gateway:      http://localhost:8080/actuator/health" -ForegroundColor Yellow
    Write-Host "  Users API:    http://localhost:8080/api/users" -ForegroundColor Yellow
    Write-Host "  User direct:  http://localhost:8081/api/users" -ForegroundColor Yellow
    Write-Host "  MySQL:        localhost:3307  (root / root)" -ForegroundColor Yellow
    Write-Host "  Zipkin:       http://localhost:9411" -ForegroundColor Yellow
    Write-Host "  Stop:         .\stop.ps1  or  stop.bat" -ForegroundColor Gray
}

if ($PortForwardOnly) {
    kubectl get namespace $Namespace 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Fail "Namespace $Namespace not found. Run .\start.ps1 without -PortForwardOnly first."
        exit 1
    }
    Start-PortForwards
    Show-TestingSummary
    exit 0
}

Write-Step "STEP 1 - Minikube"
if (-not (Get-Command minikube -ErrorAction SilentlyContinue)) {
    Write-Fail "minikube not found"
    exit 1
}
if ((minikube status --format='{{.Host}}' 2>$null) -eq "Running") {
    Write-OK "Minikube running"
} else {
    minikube start --driver=docker --memory=$MinikubeMemoryMb --cpus=4
    if ($LASTEXITCODE -ne 0) {
        Write-Fail "Minikube start failed. Start Docker Desktop first."
        exit 1
    }
    Write-OK "Minikube started"
}

if ($BuildImages) {
    Write-Step "STEP 2 - Build Docker images"
    $buildScript = Join-Path $PSScriptRoot "build-images-local.ps1"
    if (-not (Test-Path $buildScript)) {
        Write-Fail "build-images-local.ps1 not found"
        exit 1
    }
    & $buildScript
    if ($LASTEXITCODE -ne 0) { exit 1 }
} else {
    Write-Step "STEP 2 - Docker images (use -BuildImages to rebuild)"
    minikube docker-env --shell powershell | Invoke-Expression 2>$null
    if (-not (docker images notification-service:1.0.0 -q 2>$null)) {
        Write-Warn "notification-service:1.0.0 missing - run: .\start.ps1 -BuildImages"
    }
}

Write-Step "STEP 3 - Config"
kubectl get namespace $Namespace 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) { kubectl apply -f "$K8sDir\namespace.yaml" }
kubectl apply -f "$K8sDir\secret.yaml"
kubectl apply -f "$K8sDir\configmap.yaml"
kubectl apply -f "$K8sDir\mysql-init-configmap.yaml"
Write-OK "Config applied"

Write-Step "STEP 4 - Infrastructure"
kubectl apply -f "$K8sDir\mysql-deployment.yaml"
kubectl apply -f "$K8sDir\redis-deployment.yaml"
kubectl apply -f "$K8sDir\kafka-deployment.yaml"
kubectl apply -f "$K8sDir\zipkin-deployment.yaml"
kubectl wait --for=condition=ready pod -l app=mysql -n $Namespace --timeout=180s
kubectl wait --for=condition=ready pod -l app=redis -n $Namespace --timeout=120s
kubectl wait --for=condition=ready pod -l app=zookeeper -n $Namespace --timeout=120s
Reset-KafkaZookeeper | Out-Null
kubectl wait --for=condition=ready pod -l app=zipkin -n $Namespace --timeout=120s 2>$null
Write-OK "Infrastructure up"

Write-Step "STEP 5 - Microservices"
@(
    "user-service-deployment.yaml",
    "inventory-service-deployment.yaml",
    "cart-service-deployment.yaml",
    "order-service-deployment.yaml",
    "payment-service-deployment.yaml",
    "invoice-service-deployment.yaml",
    "delivery-service-deployment.yaml",
    "notification-service-deployment.yaml",
    "api-gateway-deployment.yaml",
    "ingress.yaml",
    "hpa.yaml"
) | ForEach-Object {
    kubectl apply -f (Join-Path $K8sDir $_)
}

Write-Step "STEP 6 - Wait for apps (up to 6 min)"
kubectl wait --for=condition=ready pod -l app=user-service -n $Namespace --timeout=360s 2>$null
kubectl wait --for=condition=ready pod -l app=api-gateway -n $Namespace --timeout=360s 2>$null
$bad = kubectl get pods -n $Namespace --no-headers 2>$null | Where-Object { $_ -notmatch "Running|Completed" }
if ($bad) {
    Write-Warn "Some pods not ready:"
    $bad | ForEach-Object { Write-Host "    $_" }
} else {
    Write-OK "All pods Running"
}

Start-PortForwards

Write-Step "STEP 7 - Health check"
Start-Sleep -Seconds 3
try {
    $gw = (Invoke-WebRequest -Uri "http://localhost:8080/actuator/health" -UseBasicParsing -TimeoutSec 10).StatusCode
    Write-OK "Gateway health HTTP $gw"
} catch {
    Write-Warn "Gateway not reachable yet on :8080 - wait 30s and retry in browser"
}

kubectl get pods -n $Namespace
Show-TestingSummary
