#!/usr/bin/env bash
# Tag and push all service images to a Docker registry.
# Usage: ./scripts/jenkins-push-registry.sh <REGISTRY_PREFIX> [IMAGE_TAG]
# Example: ./scripts/jenkins-push-registry.sh harbor.example.com/ecommerce 42-abc1234
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <REGISTRY_PREFIX> [IMAGE_TAG]" >&2
  exit 1
fi

REGISTRY_PREFIX="${1%/}"
IMAGE_TAG="${2:-${BUILD_NUMBER:-local}}"

# shellcheck source=scripts/jenkins-services.env
source "$ROOT/scripts/jenkins-services.env"

log() { echo "[$(date +'%H:%M:%S')] $*"; }

for svc in "${ALL_IMAGE_SERVICES[@]}"; do
  remote="${REGISTRY_PREFIX}/${svc}:${IMAGE_TAG}"
  log "Pushing ${remote}"
  docker tag "${svc}:${IMAGE_TAG}" "${remote}"
  docker push "${remote}"
  docker tag "${remote}" "${REGISTRY_PREFIX}/${svc}:latest"
  docker push "${REGISTRY_PREFIX}/${svc}:latest"
done

log "Push complete."
