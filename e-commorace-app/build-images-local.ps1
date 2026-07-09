# Build all service JARs and Docker images into Minikube's Docker daemon.
# Run from repo root:  .\build-images-local.ps1
# Requires: Docker Desktop, minikube running

param(
    [switch]$SkipGradle,
    [string[]]$ServicesOnly
)

$ErrorActionPreference = "Stop"
$Root = $PSScriptRoot

$Services = @(
    "api-gateway",
    "user-service",
    "cart-service",
    "order-service",
    "payment-service",
    "invoice-service",
    "inventory-service",
    "delivery-service",
    "notification-service"
)

if ($ServicesOnly -and $ServicesOnly.Count -gt 0) {
    $Services = @($ServicesOnly)
}

function Write-Step { Write-Host "`n[$(Get-Date -Format 'HH:mm:ss')] $args" -ForegroundColor Cyan }
function Write-OK   { Write-Host "  OK  $args" -ForegroundColor Green }
function Write-Fail { Write-Host "  ERR $args" -ForegroundColor Red }

Write-Step "Pointing Docker CLI at Minikube"
& minikube docker-env --shell powershell | Invoke-Expression
Write-OK "Using Minikube Docker daemon"

if (-not $SkipGradle) {
    Write-Step "Building JARs with Gradle (skip tests)"
    Push-Location $Root
    $gradleTasks = $Services | ForEach-Object { ":${_}:bootJar" }
    Write-Host "  Tasks: $($gradleTasks -join ' ')"
    & .\gradlew.bat @gradleTasks "-x" "test"
    if ($LASTEXITCODE -ne 0) {
        Write-Fail "Gradle build failed"
        Pop-Location
        exit 1
    }
    Pop-Location
    Write-OK "Gradle build complete"
}

Write-Step "Building Docker images (tag :1.0.0)"
foreach ($svc in $Services) {
    $dir = Join-Path $Root $svc
    if (-not (Test-Path $dir)) {
        Write-Fail "Missing directory: $svc"
        exit 1
    }
    Write-Host "  Building $svc:1.0.0 ..."
    docker build -t "${svc}:1.0.0" $dir
    if ($LASTEXITCODE -ne 0) {
        Write-Fail "Docker build failed for $svc"
        exit 1
    }
    Write-OK "$svc:1.0.0"
}

Write-Host ""
Write-Host "All images built in Minikube. Run .\start.ps1 to deploy." -ForegroundColor Green
