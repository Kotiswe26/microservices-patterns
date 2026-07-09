#!/usr/bin/env bash
# Build Gradle bootJars and Docker images for all microservices + frontend.
# Usage: ./scripts/jenkins-build-images.sh [IMAGE_TAG]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

IMAGE_TAG="${1:-${BUILD_NUMBER:-local}}"
export IMAGE_TAG

# shellcheck source=scripts/jenkins-services.env
source "$ROOT/scripts/jenkins-services.env"

log() { echo "[$(date +'%H:%M:%S')] $*"; }

log "=== Gradle bootJar (all backend services) ==="
GRADLE_TARGETS=""
for svc in "${BACKEND_SERVICES[@]}"; do
  GRADLE_TARGETS+=":${svc}:bootJar "
done

chmod +x ./gradlew
./gradlew clean ${GRADLE_TARGETS} --no-daemon -x test

log "=== Docker build (tag: ${IMAGE_TAG}) ==="
for svc in "${BACKEND_SERVICES[@]}"; do
  log "Building ${svc}:${IMAGE_TAG}"
  docker build -t "${svc}:${IMAGE_TAG}" "${svc}/"
  docker tag "${svc}:${IMAGE_TAG}" "${svc}:latest"
done

log "Building ecommerce-ui:${IMAGE_TAG}"
docker build -t "ecommerce-ui:${IMAGE_TAG}" frontend/
docker tag "ecommerce-ui:${IMAGE_TAG}" "ecommerce-ui:latest"

log "=== Build complete (tag: ${IMAGE_TAG}) ==="
for svc in "${ALL_IMAGE_SERVICES[@]}"; do
  echo "  - ${svc}:${IMAGE_TAG}"
done
