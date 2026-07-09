#!/bin/bash

# Build and Push Docker Images to Registry
# Usage: ./build-and-push-images.sh <registry-username> [tag]

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "$ROOT"

if [ $# -lt 1 ]; then
    echo "Usage: $0 <registry-username> [tag]"
    echo ""
    echo "Examples:"
    echo "  $0 myusername                    # Uses default tag 1.0.0"
    echo "  $0 myusername 2.0.0              # Uses custom tag"
    echo "  $0 gcr.io/my-project             # Uses GCR registry"
    echo "  $0 123456789.dkr.ecr.us-east-1.amazonaws.com/my-repo  # Uses ECR"
    exit 1
fi

REGISTRY_USERNAME=$1
TAG=${2:-1.0.0}

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

log_info() {
    echo -e "${GREEN}[INFO]${NC} $1"
}

log_error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

log_warn() {
    echo -e "${YELLOW}[WARN]${NC} $1"
}

# Array of services
SERVICES=(
    "auth-service"
    "api-gateway"
    "user-service"
    "cart-service"
    "order-service"
    "payment-service"
    "invoice-service"
    "inventory-service"
    "delivery-service"
    "notification-service"
)

FRONTEND_IMAGE="ecommerce-ui"

log_info "=== Building and Pushing Docker Images ==="
log_info "Registry: $REGISTRY_USERNAME"
log_info "Tag: $TAG"
echo ""

# Check Docker is running
if ! docker ps > /dev/null 2>&1; then
    log_error "Docker daemon is not running. Please start Docker first."
    exit 1
fi

log_info "Docker is running ✓"
echo ""

# Check if user is logged into Docker registry
log_info "Checking Docker registry authentication..."
if ! docker info | grep -q "Username"; then
    log_warn "You are not logged into Docker registry. Run: docker login"
    read -p "Continue anyway? (y/n) " -n 1 -r
    echo
    if [[ ! $REPLY =~ ^[Yy]$ ]]; then
        exit 1
    fi
fi

echo ""
log_info "=== Building Images ==="
echo ""

# Build each service
for service in "${SERVICES[@]}"; do
    log_info "Building $service..."
    
    if [ ! -d "$service" ]; then
        log_error "Directory $service not found"
        exit 1
    fi
    
    # Build the image
    if docker build -t "${REGISTRY_USERNAME}/${service}:${TAG}" "$service"; then
        log_info "✓ Built: ${REGISTRY_USERNAME}/${service}:${TAG}"
    else
        log_error "Failed to build $service"
        exit 1
    fi
done

log_info "Building ${FRONTEND_IMAGE}..."
if docker build -t "${REGISTRY_USERNAME}/${FRONTEND_IMAGE}:${TAG}" frontend; then
    log_info "✓ Built: ${REGISTRY_USERNAME}/${FRONTEND_IMAGE}:${TAG}"
else
    log_error "Failed to build ${FRONTEND_IMAGE}"
    exit 1
fi

echo ""
log_info "=== Pushing Images to Registry ==="
echo ""

# Push each service
for service in "${SERVICES[@]}"; do
    log_info "Pushing $service..."
    
    if docker push "${REGISTRY_USERNAME}/${service}:${TAG}"; then
        log_info "✓ Pushed: ${REGISTRY_USERNAME}/${service}:${TAG}"
    else
        log_error "Failed to push $service"
        exit 1
    fi
done

log_info "Pushing ${FRONTEND_IMAGE}..."
if docker push "${REGISTRY_USERNAME}/${FRONTEND_IMAGE}:${TAG}"; then
    log_info "✓ Pushed: ${REGISTRY_USERNAME}/${FRONTEND_IMAGE}:${TAG}"
else
    log_error "Failed to push ${FRONTEND_IMAGE}"
    exit 1
fi

echo ""
log_info "=== Update Kubernetes Manifests ==="
echo ""
echo "You need to update all deployment manifests with the new image references:"
echo ""

# Print find and replace commands for common deployment tools
echo "Option 1: Using sed (Linux/Mac)"
echo "  for file in k8s/*-deployment.yaml; do"
for service in "${SERVICES[@]}"; do
    echo "    sed -i 's|image: ${service}:1.0.0|image: ${REGISTRY_USERNAME}/${service}:${TAG}|g' \$file"
done
echo "  done"
echo ""

echo "Option 2: Using PowerShell (Windows)"
echo "  \$files = Get-ChildItem k8s/*-deployment.yaml"
echo "  foreach (\$file in \$files) {"
for service in "${SERVICES[@]}"; do
    echo "    (Get-Content \$file.FullName) -replace 'image: ${service}:1.0.0', 'image: ${REGISTRY_USERNAME}/${service}:${TAG}' | Set-Content \$file.FullName"
done
echo "  }"
echo ""

echo "Option 3: Manual - Edit each k8s/*-deployment.yaml file and replace:"
echo "  OLD: image: <service>:1.0.0"
echo "  NEW: image: ${REGISTRY_USERNAME}/<service>:${TAG}"
echo ""

log_info "=== Build and Push Complete ==="
log_info "✓ All images built and pushed successfully"
echo ""
log_info "Next steps:"
log_info "1. Update image references in k8s deployment files"
log_info "2. Run: ./deploy.sh"
echo ""
log_info "Image list:"
for service in "${SERVICES[@]}"; do
    echo "  - ${REGISTRY_USERNAME}/${service}:${TAG}"
done
echo "  - ${REGISTRY_USERNAME}/${FRONTEND_IMAGE}:${TAG}"
