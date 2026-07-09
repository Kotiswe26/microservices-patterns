# Pull Splunk + Fluent Bit and start logging stack (retries on flaky network).
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $Root

if (-not (Test-Path .env)) {
    Copy-Item .env.example .env
    Write-Host "Created .env from .env.example - set SPLUNK_PASSWORD before production." -ForegroundColor Yellow
}

function Invoke-DockerPullWithRetry {
    param([string]$Image, [int]$MaxAttempts = 5)
    for ($i = 1; $i -le $MaxAttempts; $i++) {
        Write-Host "Pulling $Image (attempt $i/$MaxAttempts)..." -ForegroundColor Cyan
        $prev = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        docker pull $Image 2>&1 | Out-Host
        $code = $LASTEXITCODE
        $ErrorActionPreference = $prev
        if ($code -eq 0) { return $true }
        Start-Sleep -Seconds 10
    }
    return $false
}

Write-Host "Splunk needs ~2 GB download and 4 GB RAM. Ensure Docker Desktop memory is at least 6 GB." -ForegroundColor Gray

if (-not (Invoke-DockerPullWithRetry "splunk/splunk:9.1.2")) {
    Write-Error "Failed to pull splunk/splunk:9.1.2. Check internet/VPN, then re-run this script."
}

Invoke-DockerPullWithRetry "fluent/fluent-bit:3.2" | Out-Null

Write-Host "Starting Splunk (first boot ~2-3 min)..." -ForegroundColor Green
docker compose up -d splunk
Write-Host "Waiting for Splunk healthcheck..."
$deadline = (Get-Date).AddMinutes(6)
do {
    Start-Sleep -Seconds 15
    $status = docker inspect splunk --format "{{.State.Health.Status}}" 2>$null
    Write-Host "  splunk health: $status"
    if ($status -eq "healthy") { break }
} while ((Get-Date) -lt $deadline)

docker compose up -d fluent-bit
Write-Host ""
Write-Host "Splunk UI: http://localhost:8000  (admin / SPLUNK_PASSWORD from .env)" -ForegroundColor Green
Write-Host "Storefront: http://localhost:4200" -ForegroundColor Cyan
