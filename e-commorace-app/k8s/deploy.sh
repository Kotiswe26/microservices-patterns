#!/bin/bash

# E-Commerce Kubernetes Deployment Script
# Automatically deploys all services in correct order with proper wait conditions

set -e

NAMESPACE="e-commerce"
TIMEOUT=300

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

log_info() { echo -e "${GREEN}[INFO]${NC} $1"; }
log_error() { echo -e "${RED}[ERROR]${NC} $1"; }
log_warn() { echo -e "${YELLOW}[WARN]${NC} $1"; }

check_kubectl() {
    if ! command -v kubectl &> /dev/null; then
        log_error "kubectl not found. Please install kubectl first."
        exit 1
    fi
    log_info "kubectl found"
}

check_cluster() {
    if ! kubectl cluster-info &> /dev/null; then
        log_error "Cannot connect to Kubernetes cluster. Please configure kubectl context."
        exit 1
    fi
    log_info "Connected to Kubernetes cluster"
}

check_namespace() {
    if ! kubectl get namespace $NAMESPACE &> /dev/null; then
        log_info "Creating namespace $NAMESPACE..."
        kubectl create namespace $NAMESPACE
    else
        log_info "Namespace $NAMESPACE already exists"
    fi
}

deploy_file() {
    local file=$1
    local wait_label=$2
    local wait_timeout=${3:-120}

    if [ -f "$file" ]; then
        log_info "Deploying: $file"
        kubectl apply -f "$file"

        if [ -n "$wait_label" ]; then
            log_info "Waiting for $wait_label to be ready (${wait_timeout}s timeout)..."
            if kubectl wait --for=condition=ready pod -l "app=$wait_label" -n $NAMESPACE --timeout=${wait_timeout}s; then
                log_info "✓ $wait_label is ready"
            else
                log_warn "✗ $wait_label did not reach ready state within timeout"
            fi
        fi
    else
        log_error "File not found: $file"
        return 1
    fi
}

main() {
    log_info "=== E-Commerce Kubernetes Deployment ==="
    log_info "Namespace: $NAMESPACE"
    echo ""

    log_info "=== Pre-flight Checks ==="
    check_kubectl
    check_cluster
    kubectl apply -f namespace.yaml 2>/dev/null || check_namespace
    echo ""

    log_info "=== Phase 1: Configuration ==="
    deploy_file "secret.yaml" "" 0
    deploy_file "mysql-init-configmap.yaml" "" 0
    deploy_file "configmap.yaml" "" 0
    echo ""

    log_info "=== Phase 2: Infrastructure Services ==="
    deploy_file "mysql-deployment.yaml" "mysql" 300
    sleep 10
    deploy_file "redis-deployment.yaml" "redis" 120
    sleep 5
    deploy_file "kafka-deployment.yaml" "zookeeper" 120
    sleep 10
    kubectl wait --for=condition=ready pod -l "app=kafka" -n $NAMESPACE --timeout=120s || log_warn "Kafka not ready yet"
    deploy_file "zipkin-deployment.yaml" "zipkin" 120 2>/dev/null || log_warn "Zipkin skipped"
    echo ""

    log_info "=== Phase 3: Microservices ==="
    deploy_file "auth-service-deployment.yaml" "auth-service" 180
    sleep 5
    deploy_file "user-service-deployment.yaml" "user-service" 120
    sleep 5
    deploy_file "inventory-service-deployment.yaml" "inventory-service" 120
    sleep 5
    deploy_file "cart-service-deployment.yaml" "cart-service" 120
    sleep 5
    deploy_file "order-service-deployment.yaml" "order-service" 120
    sleep 5
    deploy_file "payment-service-deployment.yaml" "payment-service" 120
    sleep 5
    deploy_file "invoice-service-deployment.yaml" "invoice-service" 120
    sleep 5
    deploy_file "delivery-service-deployment.yaml" "delivery-service" 120
    sleep 5
    deploy_file "notification-service-deployment.yaml" "notification-service" 120
    echo ""

    log_info "=== Phase 4: API Gateway & Frontend ==="
    deploy_file "api-gateway-deployment.yaml" "api-gateway" 120
    sleep 5
    deploy_file "frontend-deployment.yaml" "ecommerce-ui" 120
    echo ""

    log_info "=== Phase 5: Routing & Auto-scaling ==="
    deploy_file "ingress.yaml" "" 0
    deploy_file "hpa.yaml" "" 0
    echo ""

    log_info "=== Deployment Verification ==="
    kubectl get pods -n $NAMESPACE
    kubectl get services -n $NAMESPACE
    kubectl get deployments -n $NAMESPACE
    echo ""

    log_info "=== Deployment Complete ==="
    log_info "Port-forward UI:  kubectl port-forward svc/ecommerce-ui 4200:80 -n $NAMESPACE"
    log_info "Port-forward API:   kubectl port-forward svc/api-gateway 8080:8080 -n $NAMESPACE"
}

main "$@"
