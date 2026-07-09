# Generates a kubeconfig for Jenkins to reach a kind cluster from inside Docker.
# Run after: .\scripts\kind-setup.ps1

$ErrorActionPreference = "Stop"

$kubeConfigPath = Join-Path $env:USERPROFILE ".kube\config"
$outPath = Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "..\docker\jenkins\kubeconfig"
$contextName = "kind-e-commerce"

if (-not (Test-Path $kubeConfigPath)) {
    Write-Error "Kubeconfig not found at $kubeConfigPath. Run .\scripts\kind-setup.ps1 first."
}

$content = Get-Content $kubeConfigPath -Raw

# kind embeds server https://127.0.0.1:<port> — from Jenkins container use host.docker.internal
$content = $content -replace 'https://127\.0\.0\.1:', 'https://host.docker.internal:'
$content = $content -replace '\\', '/'

# Export only the kind-e-commerce context to avoid stale minikube entries
$tempFile = New-TemporaryFile
Set-Content -Path $tempFile -Value $content -NoNewline
kubectl config --kubeconfig=$tempFile use-context $contextName 2>$null
if ($LASTEXITCODE -ne 0) {
    Remove-Item $tempFile -Force
    Write-Error "Context '$contextName' not found. Run .\scripts\kind-setup.ps1 first."
}
kubectl config --kubeconfig=$tempFile view --minify --flatten | Set-Content -Path $outPath -Encoding utf8

# Jenkins runs in Docker; host.docker.internal is not in the kind API cert SAN list.
# Dev-only: skip TLS verify for in-container kubectl (host kubectl still uses full verification).
$kubeYaml = Get-Content $outPath -Raw
if ($kubeYaml -match 'host\.docker\.internal') {
    $kubeYaml = $kubeYaml -replace '(?m)^(\s*)certificate-authority-data:.*\r?\n', ''
    if ($kubeYaml -notmatch 'insecure-skip-tls-verify') {
        $kubeYaml = $kubeYaml -replace '(?m)(^\s*server: https://host\.docker\.internal:\d+\s*$)', "`$1`n    insecure-skip-tls-verify: true"
    }
    Set-Content -Path $outPath -Value $kubeYaml -Encoding utf8
}
Remove-Item $tempFile -Force

Write-Host "Wrote Jenkins kubeconfig for $contextName : $outPath" -ForegroundColor Green
Write-Host "Restart Jenkins: docker compose -f docker-compose.jenkins.yml restart jenkins"
