# Builds bootJar + Docker images and loads them into the kind cluster.

# kind does not use your host Docker registry by default — images must be loaded explicitly.



$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)

Set-Location $Root



$clusterName = "e-commerce"

$tag = if ($args.Count -ge 1) { $args[0] } else { "1.0.0" }



function Get-KindExe {

    if (Get-Command kind -ErrorAction SilentlyContinue) { return "kind" }

    $userKind = Join-Path $env:USERPROFILE "bin\kind.exe"

    if (Test-Path $userKind) { return $userKind }

    Write-Error "kind not found. Run .\scripts\kind-setup.ps1 first."

}



$kind = Get-KindExe



$backendServices = @(

    "auth-service",

    "user-service",

    "cart-service",

    "order-service",

    "payment-service",

    "invoice-service",

    "inventory-service",

    "delivery-service",

    "notification-service",

    "api-gateway"

)



$allImages = $backendServices + @("ecommerce-ui")



if (-not ((& $kind get clusters 2>$null) -contains $clusterName)) {

    Write-Error "kind cluster '$clusterName' not found. Run: .\scripts\kind-setup.ps1"

}



Write-Host "=== Building Gradle jars ===" -ForegroundColor Green

$gradleTargets = ($backendServices | ForEach-Object { ":${_}:bootJar" }) -join " "

Invoke-Expression ".\gradlew $gradleTargets"



Write-Host ""

Write-Host "=== Building and loading Docker images (tag: $tag) ===" -ForegroundColor Green

foreach ($svc in $backendServices) {

    $imageTag = "${svc}:${tag}"

    Write-Host "Building $imageTag ..." -ForegroundColor Cyan

    docker build -t $imageTag $svc

    Write-Host "Loading $imageTag into kind ..." -ForegroundColor Cyan

    & $kind load docker-image $imageTag --name $clusterName

}



$uiTag = "ecommerce-ui:${tag}"

Write-Host "Building $uiTag ..." -ForegroundColor Cyan

docker build -t $uiTag frontend

Write-Host "Loading $uiTag into kind ..." -ForegroundColor Cyan

& $kind load docker-image $uiTag --name $clusterName



Write-Host ""

Write-Host "All images loaded into kind cluster '$clusterName' (tag: $tag)." -ForegroundColor Green

Write-Host "Deploy: cd k8s; .\deploy.ps1   OR run Jenkins pipeline with DEPLOY_TARGET=kind" -ForegroundColor Cyan

