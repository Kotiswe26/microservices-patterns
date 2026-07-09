# E-Commerce Microservices Platform - Application Guide

## Table of Contents

1. [Project Overview](#project-overview)
2. [Architecture](#architecture)
3. [Tech Stack](#tech-stack)
4. [Prerequisites](#prerequisites)
5. [Project Structure](#project-structure)
6. [Setup Instructions](#setup-instructions)
7. [Running with Docker Compose](#running-with-docker-compose)
8. [Running with Kubernetes](#running-with-kubernetes)
9. [API Documentation](#api-documentation)
10. [Monitoring and Observability](#monitoring-and-observability)
11. [Kafka Topics and Events](#kafka-topics-and-events)
12. [Troubleshooting](#troubleshooting)

---

## Project Overview

This is a production-grade e-commerce microservices platform built with Spring Boot 3.x, JDK 17, and modern cloud-native technologies. The platform implements a distributed architecture with **11 backend services** (plus Angular UI), API Gateway, OAuth2/JWT security, Kafka saga orchestration with transactional outbox, and comprehensive observability.

> **Last synced:** June 2026 — see [`MICROSERVICES_PATTERNS.md`](MICROSERVICES_PATTERNS.md), [`docs/saga-flow.md`](docs/saga-flow.md), and [`PENDING_GAPS_MASTER.md`](PENDING_GAPS_MASTER.md) for open items.

### Microservices

- **API Gateway** (Port 8080): Single entry point — routing, JWT validation, Redis rate limiting, circuit breaker
- **Auth Service** (Port 8090): OAuth2 Authorization Server — issues JWT access tokens (password grant in dev)
- **User Service** (Port 8081): User profiles and registration (syncs credentials to auth-service)
- **Cart Service** (Port 8082): Shopping cart operations (Redis cache on writes; read cache pending)
- **Order Service** (Port 8083): Order processing, saga orchestration, compensation
- **Payment Service** (Port 8084): Payment processing (Kafka consumer + outbox publisher)
- **Invoice Service** (Port 8085): Invoice generation (Kafka consumer + outbox publisher)
- **Inventory Service** (Port 8086): Product catalog and stock (Feign reserve + distributed lock)
- **Delivery Service** (Port 8087): Delivery tracking (Kafka consumer + outbox publisher)
- **Notification Service** (Port 8088): Kafka-only email/SMS side effects (log/Mailpit in dev)
- **Ecommerce UI** (Port 4200): Angular customer + admin storefront

---

## Architecture

### Architectural Patterns

- **Database per Service**: Each microservice has its own MySQL database
- **API Gateway Pattern**: Single entry point with Spring Cloud Gateway
- **Client-side Load Balancing**: Spring Cloud LoadBalancer
- **Server-side Load Balancing**: Kubernetes Services
- **Distributed Logging & Tracing**: Micrometer Tracing with Brave
- **Event-driven Communication**: Apache Kafka — checkout saga (order → payment → invoice + delivery) with transactional outbox, idempotency, DLT, and compensation
- **REST Communication**: Synchronous communication between services
- **Centralized Configuration**: application.yml with profile support

### Resilience4j Patterns

All services implement the following resilience patterns:

- **Circuit Breaker**: Prevents cascading failures
- **Retry**: Automatic retry on transient failures
- **Bulkhead**: Limits concurrent calls
- **Timeout**: Prevents hanging requests
- **Rate Limiter**: Prevents API abuse
- **Cache**: Reduces database load with Redis

---

## Tech Stack

### Core Technologies

- **JDK**: 17
- **Spring Boot**: 3.2.0
- **Gradle**: Groovy DSL
- **MySQL**: 8.0
- **Apache Kafka**: 7.5.0
- **Redis**: 7-alpine
- **Resilience4j**: 2.1.0

### Cloud & DevOps

- **Docker**: Containerization
- **Kubernetes**: Orchestration
- **Prometheus**: Metrics collection
- **Grafana**: Visualization and dashboards

### Observability

- **Spring Boot Actuator**: Health checks and metrics
- **Micrometer**: Metrics abstraction
- **Micrometer Tracing**: Distributed tracing

---

## Prerequisites

### Required Software

- JDK 17 or higher
- Gradle 8.x
- Docker 20.x or higher
- Docker Compose 2.x
- kubectl (for Kubernetes deployment)
- Minikube or Kubernetes cluster (optional)

### System Requirements

- Minimum 8GB RAM
- 20GB free disk space
- Modern multi-core processor

---

## Project Structure

```
e-commorace-app/
├── api-gateway/              # API Gateway Service
│   ├── src/main/java/com/key/gateway/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── user-service/             # User Service
│   ├── src/main/java/com/key/userservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── cart-service/             # Cart Service
│   ├── src/main/java/com/key/cartservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── order-service/            # Order Service
│   ├── src/main/java/com/key/orderservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── payment-service/          # Payment Service
│   ├── src/main/java/com/key/paymentservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── invoice-service/          # Invoice Service
│   ├── src/main/java/com/key/invoiceservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── inventory-service/        # Inventory Service
│   ├── src/main/java/com/key/inventoryservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── delivery-service/         # Delivery Service
│   ├── src/main/java/com/key/deliveryservice/
│   ├── src/main/resources/
│   ├── build.gradle
│   └── Dockerfile
├── docker/                   # Docker configurations
│   ├── mysql/init/
│   ├── prometheus/
│   └── grafana/
├── k8s/                      # Kubernetes manifests
│   ├── namespace.yaml
│   ├── configmap.yaml
│   ├── secret.yaml
│   ├── *-deployment.yaml
│   ├── hpa.yaml
│   └── ingress.yaml
├── docker-compose.yml        # Infrastructure orchestration
├── settings.gradle           # Gradle settings
├── build.gradle              # Root build configuration
└── APPLICATION_GUIDE.md      # This file
```

---

## Setup Instructions

### 1. Clone the Repository

```bash
git clone <repository-url>
cd e-commorace-app
```

### 2. Build All Services

```bash
./gradlew clean build
```

This will build all microservices and create JAR files in the `build/libs/` directory of each service.

### 3. Build Docker Images

```bash
# Build all service images
docker build -t api-gateway:1.0.0 ./api-gateway
docker build -t user-service:1.0.0 ./user-service
docker build -t cart-service:1.0.0 ./cart-service
docker build -t order-service:1.0.0 ./order-service
docker build -t payment-service:1.0.0 ./payment-service
docker build -t invoice-service:1.0.0 ./invoice-service
docker build -t inventory-service:1.0.0 ./inventory-service
docker build -t delivery-service:1.0.0 ./delivery-service
```

---

## Running with Docker Compose

### 1. Start Infrastructure

```bash
docker-compose up -d zookeeper kafka mysql redis prometheus grafana
```

This starts the infrastructure components:
- Zookeeper (Kafka dependency)
- Kafka (Event streaming)
- MySQL (Databases)
- Redis (Caching)
- Prometheus (Metrics)
- Grafana (Visualization)

### 2. Verify Infrastructure

```bash
docker-compose ps
```

### 3. Start Microservices

```bash
docker-compose up -d
```

This starts all microservices with their dependencies.

### 4. Verify Services

```bash
# Check all services are running
docker-compose ps

# Check logs for a specific service
docker-compose logs -f api-gateway
```

### 5. Access Services

- **API Gateway**: http://localhost:8080
- **Prometheus**: http://localhost:9090
- **Grafana**: http://localhost:3000 (admin/admin)

### 6. Stop Services

```bash
docker-compose down
```

### 7. Stop and Remove Volumes

```bash
docker-compose down -v
```

---

## Running with Kubernetes

### 1. Start Minikube (if using local cluster)

```bash
minikube start
minikube addons enable ingress
```

### 2. Build and Push Images

```bash
# Build images
docker build -t api-gateway:1.0.0 ./api-gateway
docker build -t user-service:1.0.0 ./user-service
docker build -t cart-service:1.0.0 ./cart-service
docker build -t order-service:1.0.0 ./order-service
docker build -t payment-service:1.0.0 ./payment-service
docker build -t invoice-service:1.0.0 ./invoice-service
docker build -t inventory-service:1.0.0 ./inventory-service
docker build -t delivery-service:1.0.0 ./delivery-service

# Tag for Minikube (if using Minikube)
minikube image load api-gateway:1.0.0
minikube image load user-service:1.0.0
minikube image load cart-service:1.0.0
minikube image load order-service:1.0.0
minikube image load payment-service:1.0.0
minikube image load invoice-service:1.0.0
minikube image load inventory-service:1.0.0
minikube image load delivery-service:1.0.0
```

### 3. Apply Kubernetes Manifests

```bash
# Create namespace
kubectl apply -f k8s/namespace.yaml

# Create ConfigMap and Secret
kubectl apply -f k8s/configmap.yaml
kubectl apply -f k8s/secret.yaml

# Deploy services (order matters - infrastructure first)
kubectl apply -f k8s/user-service-deployment.yaml
kubectl apply -f k8s/cart-service-deployment.yaml
kubectl apply -f k8s/order-service-deployment.yaml
kubectl apply -f k8s/payment-service-deployment.yaml
kubectl apply -f k8s/invoice-service-deployment.yaml
kubectl apply -f k8s/inventory-service-deployment.yaml
kubectl apply -f k8s/delivery-service-deployment.yaml
kubectl apply -f k8s/api-gateway-deployment.yaml

# Apply HPA
kubectl apply -f k8s/hpa.yaml

# Apply Ingress
kubectl apply -f k8s/ingress.yaml
```

### 4. Verify Deployment

```bash
# Check all pods
kubectl get pods -n e-commerce

# Check services
kubectl get svc -n e-commerce

# Check HPA
kubectl get hpa -n e-commerce

# Check ingress
kubectl get ingress -n e-commerce
```

### 5. Access Services

```bash
# Get API Gateway URL
minikube service api-gateway -n e-commerce --url

# Or use Ingress (add to /etc/hosts)
echo "$(minikube ip) e-commerce.local" | sudo tee -a /etc/hosts
```

### 6. Scale Services

```bash
# Manual scaling
kubectl scale deployment user-service --replicas=3 -n e-commerce

# HPA will auto-scale based on metrics
```

### 7. Delete Deployment

```bash
kubectl delete namespace e-commerce
```

---

## API Documentation

### API Gateway Endpoints

All requests go through the API Gateway at http://localhost:8080

#### User Service

```
POST   /api/users                    Create user
GET    /api/users/{id}               Get user by ID
GET    /api/users/username/{username} Get user by username
GET    /api/users                    Get all users
PUT    /api/users/{id}               Update user
DELETE /api/users/{id}               Delete user
```

#### Cart Service

```
GET    /api/carts/user/{userId}           Get user's cart
POST   /api/carts/user/{userId}/items     Add item to cart
PUT    /api/carts/user/{userId}/items/{productId}  Update item quantity
DELETE /api/carts/user/{userId}/items/{productId}  Remove item from cart
DELETE /api/carts/user/{userId}           Clear cart
```

#### Order Service

```
POST   /api/orders                    Create order
GET    /api/orders/{id}               Get order by ID
GET    /api/orders/number/{orderNumber} Get order by number
GET    /api/orders/user/{userId}       Get user's orders
PUT    /api/orders/{id}/status        Update order status
POST   /api/orders/{id}/cancel        Cancel order
```

#### Payment Service

```
POST   /api/payments                  Create payment
GET    /api/payments/{id}             Get payment by ID
GET    /api/payments/transaction/{transactionId} Get by transaction ID
GET    /api/payments/order/{orderId}  Get order payments
GET    /api/payments/user/{userId}    Get user payments
POST   /api/payments/{id}/refund      Refund payment
```

#### Invoice Service

```
POST   /api/invoices                  Create invoice
GET    /api/invoices/{id}             Get invoice by ID
GET    /api/invoices/number/{invoiceNumber} Get by invoice number
GET    /api/invoices/order/{orderId}  Get order invoices
GET    /api/invoices/user/{userId}    Get user invoices
POST   /api/invoices/{id}/issue       Issue invoice
POST   /api/invoices/{id}/pay        Mark as paid
```

#### Inventory Service

```
POST   /api/inventory/products        Create product
GET    /api/inventory/products/{id}   Get product by ID
GET    /api/inventory/products/sku/{sku} Get by SKU
GET    /api/inventory/products        Get all products
POST   /api/inventory/stock           Update stock
POST   /api/inventory/stock/{productId}/reserve Reserve stock
```

#### Delivery Service

```
POST   /api/delivery                  Create delivery
GET    /api/delivery/{id}             Get delivery by ID
GET    /api/delivery/tracking/{trackingNumber} Get by tracking number
GET    /api/delivery/order/{orderId}  Get order deliveries
GET    /api/delivery/user/{userId}    Get user deliveries
PUT    /api/delivery/{id}/status      Update delivery status
```

### Sample API Calls

#### Create User

```bash
curl -X POST http://localhost:8080/api/users \
  -H "Content-Type: application/json" \
  -d '{
    "username": "john_doe",
    "email": "john@example.com",
    "password": "SecurePass123",
    "firstName": "John",
    "lastName": "Doe",
    "phoneNumber": "+1234567890",
    "address": "123 Main St",
    "city": "New York",
    "state": "NY",
    "postalCode": "10001",
    "country": "USA"
  }'
```

#### Add Item to Cart

```bash
curl -X POST http://localhost:8080/api/carts/user/1/items \
  -H "Content-Type: application/json" \
  -d '{
    "productId": 1,
    "productName": "Laptop",
    "price": 999.99,
    "quantity": 2
  }'
```

#### Create Order

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "userId": 1,
    "shippingAddress": "123 Main St",
    "shippingCity": "New York",
    "shippingState": "NY",
    "shippingPostalCode": "10001",
    "shippingCountry": "USA",
    "items": [
      {
        "productId": 1,
        "productName": "Laptop",
        "price": 999.99,
        "quantity": 2
      }
    ]
  }'
```

---

## Monitoring and Observability

### Prometheus Metrics

All services expose Prometheus metrics at `/actuator/prometheus`

Access Prometheus at: http://localhost:9090

### Grafana Dashboards

Access Grafana at: http://localhost:3000

**Default credentials**: admin / admin

Import dashboards from the `docker/grafana/dashboards/` directory.

### Health Checks

Each service exposes health endpoints:

```
GET /actuator/health
GET /actuator/info
GET /actuator/metrics
```

### Distributed Tracing

The platform uses Micrometer Tracing with Brave for distributed tracing. Correlation IDs are automatically added to all requests for tracking across services.

### Log Aggregation

Logs include application name, trace ID, and span ID for distributed tracing:

```
%5p [${spring.application.name},%X{traceId},%X{spanId}]
```

---

## Kafka Topics and Events

> **Saga flow:** After `POST /api/orders`, Kafka drives payment, invoice, and delivery. Producers use **transactional outbox** on order, payment, invoice, and delivery services. See [`docs/saga-flow.md`](docs/saga-flow.md) and [`KAFKA_IMPLEMENTATION.md`](KAFKA_IMPLEMENTATION.md).

### Topics

- **user-events**: User-related events (CREATED, UPDATED, DELETED)
- **cart-events**: Cart-related events (ITEM_ADDED, ITEM_UPDATED, ITEM_REMOVED, CART_CLEARED)
- **order-events**: Order-related events (ORDER_CREATED, ORDER_CONFIRMED, ORDER_SHIPPED, ORDER_DELIVERED, ORDER_CANCELLED)
- **payment-events**: Payment-related events (PAYMENT_INITIATED, PAYMENT_COMPLETED, PAYMENT_FAILED, PAYMENT_REFUNDED)
- **invoice-events**: Invoice-related events (INVOICE_CREATED, INVOICE_ISSUED, INVOICE_PAID, INVOICE_CANCELLED)
- **inventory-events**: Inventory-related events (STOCK_UPDATED, STOCK_RESERVED, STOCK_RELEASED, LOW_STOCK_ALERT)
- **delivery-events**: Delivery-related events (DELIVERY_CREATED, DELIVERY_SHIPPED, DELIVERY_IN_TRANSIT, DELIVERY_DELIVERED, DELIVERY_CANCELLED)

### Event Structure

All events follow a common structure:

```json
{
  "eventId": "unique-event-id",
  "eventType": "EVENT_TYPE",
  "timestamp": "2024-01-01T00:00:00",
  "service-specific-fields": "..."
}
```

---

## Troubleshooting

### Common Issues

#### Services Won't Start

1. Check if infrastructure is running:
   ```bash
   docker-compose ps
   ```

2. Check service logs:
   ```bash
   docker-compose logs <service-name>
   ```

3. Verify database connectivity:
   ```bash
   docker-compose exec mysql mysql -uroot -proot
   ```

#### Database Connection Issues

1. Verify MySQL is running:
   ```bash
   docker-compose ps mysql
   ```

2. Check database initialization:
   ```bash
   docker-compose exec mysql mysql -uroot -proot -e "SHOW DATABASES;"
   ```

3. Check connection string in application.yml

#### Kafka Connection Issues

1. Verify Kafka is running:
   ```bash
   docker-compose ps kafka
   ```

2. Check Kafka logs:
   ```bash
   docker-compose logs kafka
   ```

3. Verify topic creation:
   ```bash
   docker-compose exec kafka kafka-topics --list --bootstrap-server localhost:9092
   ```

#### Memory Issues

1. Increase Docker memory allocation in Docker Desktop settings
2. Reduce service replicas in Kubernetes
3. Check resource limits in deployment manifests

### Health Check Commands

```bash
# Check all service health
for service in api-gateway user-service cart-service order-service payment-service invoice-service inventory-service delivery-service; do
  echo "Checking $service..."
  curl -f http://localhost:8080/actuator/health || echo "$service is down"
done
```

### Kubernetes Troubleshooting

```bash
# Check pod status
kubectl get pods -n e-commerce

# Check pod logs
kubectl logs <pod-name> -n e-commerce

# Describe pod for events
kubectl describe pod <pod-name> -n e-commerce

# Check service endpoints
kubectl get endpoints -n e-commerce

# Port forward to local
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
```

---

## Best Practices

### Development

1. Always run tests before committing
2. Use proper Git branching strategy
3. Follow Java coding conventions
4. Add JavaDoc comments for public APIs
5. Keep services loosely coupled

### Production

1. Use environment-specific configurations
2. Enable SSL/TLS for all communications
3. Implement proper authentication and authorization
4. Use secrets management for sensitive data
5. Enable auto-scaling based on metrics
6. Set up proper backup and disaster recovery
7. Monitor all services continuously
8. Implement proper logging and alerting

### Security

1. Change default passwords in production
2. Use Kubernetes secrets for sensitive data
3. Implement API authentication
4. Enable network policies in Kubernetes
5. Regularly update dependencies
6. Scan images for vulnerabilities

---

## Support

For issues, questions, or contributions, please refer to the project repository or contact the development team.

---

**Version**: 1.0.0  
**Last Updated**: 2024  
**License**: Proprietary
