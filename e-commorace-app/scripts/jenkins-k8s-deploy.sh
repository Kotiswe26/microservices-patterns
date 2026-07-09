#!/usr/bin/env bash
# Deploy the full e-commerce stack to Kubernetes with a specific image tag.
# Usage: ./scripts/jenkins-k8s-deploy.sh [IMAGE_TAG] [NAMESPACE] [REGISTRY_PREFIX]
#
# REGISTRY_PREFIX optional — when set, images become ${REGISTRY_PREFIX}/${service}:${IMAGE_TAG}
# When unset, images are ${service}:${IMAGE_TAG} (kind / local cluster).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
K8S_DIR="${ROOT}/k8s"
cd "$K8S_DIR"

IMAGE_TAG="${1:-${BUILD_NUMBER:-local}}"
NAMESPACE="${2:-e-commerce}"
REGISTRY_PREFIX="${3:-}"

# shellcheck source=scripts/jenkins-services.env
source "$ROOT/scripts/jenkins-services.env"

log()  { echo -e "\033[0;32m[$(date +'%H:%M:%S')]\033[0m $*"; }
warn() { echo -e "\033[1;33m[WARN]\033[0m $*"; }
err()  { echo -e "\033[0;31m[ERROR]\033[0m $*" >&2; }

image_ref() {
  local svc="$1"
  if [[ -n "$REGISTRY_PREFIX" ]]; then
    echo "${REGISTRY_PREFIX%/}/${svc}:${IMAGE_TAG}"
  else
    echo "${svc}:${IMAGE_TAG}"
  fi
}

# Replace service image lines in a deployment manifest before kubectl apply.
apply_with_image() {
  local file="$1"
  local svc="$2"
  local ref
  ref="$(image_ref "$svc")"
  log "Applying ${file} (image: ${ref})"
  sed -E "s|(image: )${svc}:[^[:space:]]+|\1${ref}|g" "$file" | kubectl apply -f -
}

wait_ready() {
  local label="$1"
  local timeout="${2:-180}"
  log "Waiting for app=${label} (timeout ${timeout}s)..."
  if kubectl wait --for=condition=ready pod -l "app=${label}" -n "$NAMESPACE" --timeout="${timeout}s" 2>/dev/null; then
    log "✓ ${label} ready"
  else
    warn "${label} not ready within ${timeout}s — check: kubectl get pods -n ${NAMESPACE} -l app=${label}"
  fi
}

preflight() {
  log "=== Pre-flight ==="
  command -v kubectl >/dev/null || { err "kubectl not found"; exit 1; }
  kubectl cluster-info >/dev/null || { err "Cannot reach Kubernetes cluster"; exit 1; }
  kubectl get namespace "$NAMESPACE" >/dev/null 2>&1 || kubectl create namespace "$NAMESPACE"
  log "Namespace: ${NAMESPACE} | Image tag: ${IMAGE_TAG}"
}

main() {
  preflight

  log "=== Phase 1: Namespace & configuration ==="
  kubectl apply -f namespace.yaml
  kubectl apply -f secret.yaml
  kubectl apply -f mysql-init-configmap.yaml
  kubectl apply -f configmap.yaml

  log "=== Phase 2: Infrastructure ==="
  kubectl apply -f mysql-deployment.yaml
  wait_ready mysql 300
  sleep 5
  kubectl apply -f redis-deployment.yaml
  wait_ready redis 120
  sleep 3
  kubectl apply -f kafka-deployment.yaml
  wait_ready zookeeper 120
  sleep 5
  kubectl wait --for=condition=ready pod -l app=kafka -n "$NAMESPACE" --timeout=180s 2>/dev/null || warn "Kafka broker slow to start"
  kubectl apply -f zipkin-deployment.yaml || warn "Zipkin deploy skipped"
  kubectl apply -f splunk-config.yaml || warn "Splunk config skipped"
  kubectl apply -f splunk-deployment.yaml || warn "Splunk deploy skipped"
  wait_ready splunk 600
  kubectl apply -f fluent-bit-daemonset.yaml || warn "Fluent Bit config skipped"
  kubectl apply -f fluent-bit-rbac-daemonset.yaml || warn "Fluent Bit DaemonSet skipped"

  log "=== Phase 3: Microservices ==="
  apply_with_image auth-service-deployment.yaml auth-service
  wait_ready auth-service 180
  sleep 3

  for svc in user-service inventory-service cart-service order-service payment-service invoice-service delivery-service notification-service; do
    apply_with_image "${svc}-deployment.yaml" "$svc"
    wait_ready "$svc" 180
    sleep 2
  done

  log "=== Phase 4: API Gateway & Frontend ==="
  apply_with_image api-gateway-deployment.yaml api-gateway
  wait_ready api-gateway 180
  sleep 2
  apply_with_image frontend-deployment.yaml ecommerce-ui
  wait_ready ecommerce-ui 120

  log "=== Phase 5: Ingress & HPA ==="
  kubectl apply -f ingress.yaml 2>/dev/null || warn "ingress.yaml apply failed (optional)"
  kubectl apply -f hpa.yaml 2>/dev/null || warn "hpa.yaml apply failed (optional)"

  log "=== Deployment summary ==="
  kubectl get pods -n "$NAMESPACE"
  kubectl get deployments -n "$NAMESPACE"
  log "Deploy complete (tag: ${IMAGE_TAG})"
}

main "$@"
