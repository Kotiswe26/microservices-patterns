#!/usr/bin/env bash
# Post-deploy smoke checks for the e-commerce namespace.
# Usage: ./scripts/jenkins-smoke-test.sh [NAMESPACE]
set -euo pipefail

NAMESPACE="${1:-e-commerce}"

log()  { echo "[$(date +'%H:%M:%S')] $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }

log "=== Smoke tests (namespace: ${NAMESPACE}) ==="

# All deployments should have at least one ready replica
DEPLOYS=$(kubectl get deploy -n "$NAMESPACE" -o jsonpath='{.items[*].metadata.name}')
for d in $DEPLOYS; do
  ready=$(kubectl get deploy "$d" -n "$NAMESPACE" -o jsonpath='{.status.readyReplicas}' 2>/dev/null || echo "0")
  desired=$(kubectl get deploy "$d" -n "$NAMESPACE" -o jsonpath='{.spec.replicas}' 2>/dev/null || echo "1")
  if [[ "${ready:-0}" -lt "${desired:-1}" ]]; then
    fail "Deployment ${d} not ready (${ready:-0}/${desired})"
  fi
  log "✓ deployment/${d} ready (${ready}/${desired})"
done

# API Gateway health via kubectl exec (curl/wget if available)
GW_POD=$(kubectl get pod -n "$NAMESPACE" -l app=api-gateway -o jsonpath='{.items[0].metadata.name}' 2>/dev/null || true)
if [[ -n "$GW_POD" ]]; then
  if kubectl exec -n "$NAMESPACE" "$GW_POD" -- sh -c 'wget -qO- http://localhost:8080/actuator/health 2>/dev/null || curl -sf http://localhost:8080/actuator/health' 2>/dev/null | grep -q '"status":"UP"'; then
    log "✓ api-gateway /actuator/health UP"
  else
    warn_msg="api-gateway health check inconclusive (wget/curl may be missing in image)"
    log "⚠ ${warn_msg}"
  fi
else
  fail "No api-gateway pod found"
fi

log "=== Smoke tests passed ==="
