# Start Jenkins in Docker for local K8s deploys.
# UI: http://localhost:8088

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $Root

Write-Host "Building and starting Jenkins..." -ForegroundColor Green
docker compose -f docker-compose.jenkins.yml up -d --build

Write-Host "Waiting for Jenkins to start..." -ForegroundColor Yellow
$ready = $false
for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 3
    $logs = docker logs jenkins 2>&1 | Out-String
    if ($logs -match "Jenkins is fully up and running") {
        $ready = $true
        break
    }
}

if (-not $ready) {
    Write-Host "Jenkins is still starting. Check: docker logs jenkins -f" -ForegroundColor Yellow
} else {
    Write-Host "Jenkins is ready." -ForegroundColor Green
}

Write-Host ""
Write-Host "URL:      http://localhost:8088" -ForegroundColor Cyan
Write-Host "Password: docker exec jenkins cat /var/jenkins_home/secrets/initialAdminPassword" -ForegroundColor Cyan
Write-Host ""
Write-Host "Workspace mounted at /workspace inside the container (your repo root)." -ForegroundColor Gray
Write-Host "Pipeline: create Jenkins job from Jenkinsfile — see jenkins/README.md" -ForegroundColor Cyan
Write-Host "Run scripts/jenkins-fix-kubeconfig.ps1 after kind cluster is created." -ForegroundColor Gray
