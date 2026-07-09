# Creates a kind cluster and prepares kubectl context for e-commerce deploys.
# Requires: Docker Desktop running, kind on PATH (or in %USERPROFILE%\bin\kind.exe)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $Root

$clusterName = "e-commerce"

function Get-KindExe {
    if (Get-Command kind -ErrorAction SilentlyContinue) { return "kind" }
    $userKind = Join-Path $env:USERPROFILE "bin\kind.exe"
    if (Test-Path $userKind) { return $userKind }
    Write-Error "kind not found. Install: choco install kind -y  OR download to $userKind"
}

$kind = Get-KindExe

Write-Host "=== kind cluster setup ===" -ForegroundColor Green
Write-Host "Using: $kind ($(& $kind version))" -ForegroundColor Gray

docker info *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Error "Docker is not running. Start Docker Desktop, then run this script again."
}

# kind prints "No kind clusters found." to stderr when empty — ignore that on Windows.
$existing = @()
$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'SilentlyContinue'
$clusterOutput = & $kind get clusters 2>&1
$ErrorActionPreference = $prevEap
if ($LASTEXITCODE -eq 0 -and $clusterOutput) {
    $existing = @($clusterOutput | Where-Object { $_ -is [string] -and $_.Trim() -ne '' })
}
if ($existing -contains $clusterName) {
    Write-Host "Cluster '$clusterName' already exists." -ForegroundColor Yellow
} else {
    Write-Host "Creating cluster '$clusterName'..." -ForegroundColor Cyan
    & $kind create cluster --name $clusterName --config k8s/kind-config.yaml
    if ($LASTEXITCODE -ne 0) {
        Write-Error "kind create cluster failed (exit $LASTEXITCODE). Common cause: hostPort already in use - check k8s/kind-config.yaml"
    }
}

kubectl config use-context "kind-$clusterName"
kubectl cluster-info
kubectl get nodes

Write-Host ""
Write-Host "Cluster ready. Context: kind-$clusterName" -ForegroundColor Green
Write-Host "Next steps:" -ForegroundColor Cyan
Write-Host "  1. .\scripts\kind-load-images.ps1   # build + load service images"
Write-Host "  2. cd k8s; .\deploy.ps1            # deploy all services"
Write-Host "  3. .\scripts\jenkins-fix-kubeconfig.ps1   # if using Jenkins in Docker"
