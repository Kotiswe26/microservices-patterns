#!/usr/bin/env bash
# Load locally built Docker images into a kind cluster.
# Usage: ./scripts/jenkins-load-kind-images.sh [IMAGE_TAG] [KIND_CLUSTER]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

IMAGE_TAG="${1:-${BUILD_NUMBER:-local}}"
KIND_CLUSTER="${2:-e-commerce}"

# shellcheck source=scripts/jenkins-services.env
source "$ROOT/scripts/jenkins-services.env"

if ! command -v kind >/dev/null 2>&1; then
  echo "ERROR: kind CLI not found. Install kind or use the Jenkins Docker image." >&2
  exit 1
fi

if ! kind get clusters 2>/dev/null | grep -qx "${KIND_CLUSTER}"; then
  echo "ERROR: kind cluster '${KIND_CLUSTER}' not found. Run scripts/kind-setup.ps1 first." >&2
  exit 1
fi

log() { echo "[$(date +'%H:%M:%S')] $*"; }

log "Loading images into kind cluster '${KIND_CLUSTER}' (tag: ${IMAGE_TAG})"
for svc in "${ALL_IMAGE_SERVICES[@]}"; do
  log "  kind load docker-image ${svc}:${IMAGE_TAG}"
  kind load docker-image "${svc}:${IMAGE_TAG}" --name "${KIND_CLUSTER}"
done

log "All images loaded into kind."
