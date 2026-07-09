# Start full stack via Docker Compose (no Minikube required)
# Usage: .\start-docker.ps1
#        .\start-docker.ps1 -SkipBuild   # if images already built

param(
    [switch]$SkipBuild,
    [switch]$ResetVolumes
)

$ErrorActionPreference = "Stop"
$Root = $PSScriptRoot

function Write-Step { Write-Host "`n[$(Get-Date -Format 'HH:mm:ss')] $args" -ForegroundColor Cyan }
function Write-OK   { Write-Host "  OK  $args" -ForegroundColor Green }
function Write-Fail { Write-Host "  ERR $args" -ForegroundColor Red }

Push-Location $Root
try {
    if ($ResetVolumes) {
        Write-Step "Stopping stack and removing volumes"
        docker compose down -v
    }

    if (-not $SkipBuild) {
        Write-Step "Building JARs (Gradle bootJar, skip tests)"
        & .\gradlew.bat `
            :auth-service:bootJar `
            :api-gateway:bootJar `
            :user-service:bootJar `
            :cart-service:bootJar `
            :order-service:bootJar `
            :payment-service:bootJar `
            :invoice-service:bootJar `
            :inventory-service:bootJar `
            :delivery-service:bootJar `
            :notification-service:bootJar `
            "-x" "test" "--no-daemon"
        if ($LASTEXITCODE -ne 0) { Write-Fail "Gradle build failed"; exit 1 }
        Write-OK "Gradle build complete"

        Write-Step "Building Docker images"
        docker compose build auth-service user-service cart-service order-service payment-service invoice-service inventory-service delivery-service notification-service api-gateway
        if ($LASTEXITCODE -ne 0) { Write-Fail "Docker build failed"; exit 1 }
        Write-OK "Backend images built"

        Write-Step "Building frontend image (may take a few minutes)"
        docker compose build ecommerce-ui
        if ($LASTEXITCODE -ne 0) { Write-Fail "Frontend build failed"; exit 1 }
        Write-OK "Frontend image built"
    }

    Write-Step "Starting infrastructure (MySQL, Redis, Kafka)"
    docker compose up -d zookeeper kafka mysql redis
    Start-Sleep -Seconds 20

    Write-Step "Ensuring auth_service database exists"
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    docker exec mysql mysql -uroot -proot -e "CREATE DATABASE IF NOT EXISTS auth_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;" | Out-Null
    $ErrorActionPreference = $prevEap

    Write-Step "Starting microservices + gateway + UI"
    docker compose up -d auth-service user-service inventory-service cart-service order-service payment-service invoice-service delivery-service notification-service api-gateway ecommerce-ui

    Write-Step "Waiting for API Gateway health (up to 3 min)"
    $ready = $false
    for ($i = 0; $i -lt 36; $i++) {
        try {
            $r = Invoke-WebRequest -Uri "http://localhost:8080/actuator/health" -UseBasicParsing -TimeoutSec 5
            if ($r.StatusCode -eq 200) { $ready = $true; break }
        } catch {}
        Start-Sleep -Seconds 5
    }

    Write-Host ""
    if ($ready) {
        Write-OK "API Gateway is healthy"
    } else {
        Write-Host "  WARN Gateway not ready yet - check: docker compose logs api-gateway" -ForegroundColor Yellow
    }

    Write-Host ""
    Write-Host "========================================" -ForegroundColor Green
    Write-Host "  CommerceRace is starting" -ForegroundColor Green
    Write-Host "========================================" -ForegroundColor Green
    Write-Host "  UI:       http://localhost:4200" -ForegroundColor Yellow
    Write-Host "  API:      http://localhost:8080" -ForegroundColor Yellow
    Write-Host "  Auth:     http://localhost:8090" -ForegroundColor Yellow
    Write-Host "  Login:    admin / admin123" -ForegroundColor Yellow
    Write-Host "  Stop:     docker compose down" -ForegroundColor Gray
    Write-Host ""

    docker compose ps
}
finally {
    Pop-Location
}
