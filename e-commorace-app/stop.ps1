# ============================================================
#  E-Commerce — ONE script to stop local testing setup
#  Run:  .\stop.ps1              # port-forwards only (default)
#        .\stop.ps1 -Minikube    # also stop Minikube cluster
#  Or double-click:  stop.bat
# ============================================================

param(
    [switch]$Minikube
)

$PidFile = Join-Path $PSScriptRoot ".port-forward.pids"

function Write-Step { Write-Host "`n[$(Get-Date -Format 'HH:mm:ss')] $args" -ForegroundColor Cyan }
function Write-OK   { Write-Host "  OK  $args" -ForegroundColor Green }
function Write-Warn { Write-Host "  WARN $args" -ForegroundColor Yellow }

Write-Step "Stopping port-forwards"

$stopped = 0
if (Test-Path $PidFile) {
    Get-Content $PidFile | ForEach-Object {
        $procId = $_.Trim()
        if ($procId -match '^\d+$') {
            Stop-Process -Id ([int]$procId) -Force -ErrorAction SilentlyContinue
            $stopped++
        }
    }
    Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
}

$kubectlProcs = Get-Process kubectl -ErrorAction SilentlyContinue
if ($kubectlProcs) {
    $kubectlProcs | Stop-Process -Force -ErrorAction SilentlyContinue
    $stopped += $kubectlProcs.Count
}

Write-OK "Stopped $stopped process(es). Ports 8080-8088, 3307, 6379, 9092, 9411 should be free."

if ($Minikube) {
    Write-Step "Stopping Minikube"
    if (Get-Command minikube -ErrorAction SilentlyContinue) {
        minikube stop
        if ($LASTEXITCODE -eq 0) {
            Write-OK "Minikube stopped"
        } else {
            Write-Warn "minikube stop returned exit code $LASTEXITCODE"
        }
    } else {
        Write-Warn "minikube not installed"
    }
} else {
    Write-Host "  Cluster still running. To stop Minikube too:  .\stop.ps1 -Minikube" -ForegroundColor Gray
}

Write-Host ""
Write-Host "  Start again:  .\start.ps1  or  start.bat" -ForegroundColor Green
