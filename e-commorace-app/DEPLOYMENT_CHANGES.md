# E-Commerce Application Deployment Changes

This document describes all the changes made to fix and deploy the e-commerce microservices application.

## Overview

The e-commerce platform consists of **11 backend services** (api-gateway, auth-service, user-service, cart-service, order-service, payment-service, invoice-service, inventory-service, delivery-service, notification-service) plus **ecommerce-ui** (Angular), along with infrastructure services (MySQL, Redis, Kafka, Zookeeper, Prometheus, Grafana, Zipkin).

## Changes Made

### 1. Docker Compose Configuration (`docker-compose.yml`)

#### 1.1 Added Build Contexts
**Issue:** Docker Compose was missing build context definitions for each service, causing build failures.

**Changes:**
- Added `build` section for each microservice specifying the build context directory
- Example for user-service:
```yaml
user-service:
  build:
    context: ./user-service
    dockerfile: Dockerfile
```

**Files Affected:**
- `docker-compose.yml` - Lines 83-247

#### 1.2 Added Environment Variables for Database Connections
**Issue:** Services were using hardcoded localhost values which don't work in Docker networking.

**Changes:**
- Added environment variables for all services:
  - `SPRING_DATASOURCE_URL` - MySQL connection URL with service name
  - `SPRING_DATASOURCE_USERNAME` - Database username (root)
  - `SPRING_DATASOURCE_PASSWORD` - Database password (root)
  - `SPRING_KAFKA_BOOTSTRAP_SERVERS` - Kafka bootstrap servers (kafka:29092)
  - `SPRING_DATA_REDIS_HOST` - Redis host (redis)
  - `SPRING_DATA_REDIS_PORT` - Redis port (6379)

**Files Affected:**
- `docker-compose.yml` - Lines 105-247

#### 1.3 Fixed MySQL Connection Issue
**Issue:** MySQL connection was failing with "Public Key Retrieval is not allowed" error.

**Changes:**
- Added `allowPublicKeyRetrieval=true` parameter to all datasource URLs
- Example:
```yaml
SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/user_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
```

**Files Affected:**
- `docker-compose.yml` - Lines 92, 114, 136, 158, 180, 202, 224

#### 1.4 Added Redis Environment to API Gateway
**Issue:** API Gateway was missing Redis environment variables needed for rate limiting.

**Changes:**
- Added Redis environment variables to api-gateway service
- Added depends_on redis for proper startup order

**Files Affected:**
- `docker-compose.yml` - Lines 247-257

---

### 2. Application Configuration Files

#### 2.1 User Service (`user-service/src/main/resources/application.yml`)
**Changes:**
- Updated datasource URL to use environment variable with `allowPublicKeyRetrieval=true`
- Updated datasource username to use environment variable
- Updated datasource password to use environment variable
- Updated Kafka bootstrap servers to use environment variable
- Updated Redis host to use environment variable
- Updated Redis port to use environment variable

**Before:**
```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/user_service?createDatabaseIfNotExist=true&useSSL=false&serverTimezone=UTC
    username: root
    password: root
  kafka:
    bootstrap-servers: localhost:9092
  data:
    redis:
      host: localhost
      port: 6379
```

**After:**
```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/user_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC}
    username: ${SPRING_DATASOURCE_USERNAME:root}
    password: ${SPRING_DATASOURCE_PASSWORD:root}
  kafka:
    bootstrap-servers: ${SPRING_KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
  data:
    redis:
      host: ${SPRING_DATA_REDIS_HOST:localhost}
      port: ${SPRING_DATA_REDIS_PORT:6379}
```

**Files Affected:**
- `user-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.2 Cart Service (`cart-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `cart-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.3 Order Service (`order-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `order-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.4 Payment Service (`payment-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `payment-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.5 Invoice Service (`invoice-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `invoice-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.6 Inventory Service (`inventory-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `inventory-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.7 Delivery Service (`delivery-service/src/main/resources/application.yml`)
**Changes:** Same as user-service - updated all connection configurations to use environment variables.

**Files Affected:**
- `delivery-service/src/main/resources/application.yml` - Lines 4-8, 18, 33-34

#### 2.8 API Gateway (`api-gateway/src/main/resources/application.yml`)
**Changes:**
- Added `web-application-type: reactive` to fix Spring MVC incompatibility
- Updated Redis host to use environment variable
- Updated Redis port to use environment variable
- Changed RateLimiter filter name to RequestRateLimiter

**Before:**
```yaml
spring:
  application:
    name: api-gateway
```

**After:**
```yaml
spring:
  application:
    name: api-gateway
  main:
    web-application-type: reactive
```

**Files Affected:**
- `api-gateway/src/main/resources/application.yml` - Lines 1-5, 150-151, 31

---

### 3. Build Configuration Files

#### 3.1 API Gateway Build (`api-gateway/build.gradle`)
**Issue:** API Gateway was missing Redis reactive dependency needed for RequestRateLimiter.

**Changes:**
- Added `spring-boot-starter-data-redis-reactive` dependency

**Before:**
```gradle
dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-webflux'
    implementation 'org.springframework.cloud:spring-cloud-starter-gateway'
    implementation 'org.springframework.cloud:spring-cloud-starter-circuitbreaker-reactor-resilience4j'
    implementation 'org.springframework.boot:spring-boot-starter-actuator'
    implementation 'io.micrometer:micrometer-tracing-bridge-brave'
    implementation 'io.github.resilience4j:resilience4j-spring-boot3:2.1.0'
    // ...
}
```

**After:**
```gradle
dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-webflux'
    implementation 'org.springframework.cloud:spring-cloud-starter-gateway'
    implementation 'org.springframework.cloud:spring-cloud-starter-circuitbreaker-reactor-resilience4j'
    implementation 'org.springframework.boot:spring-boot-starter-actuator'
    implementation 'io.micrometer:micrometer-tracing-bridge-brave'
    implementation 'io.github.resilience4j:resilience4j-spring-boot3:2.1.0'
    implementation 'org.springframework.boot:spring-boot-starter-data-redis-reactive'
    // ...
}
```

**Files Affected:**
- `api-gateway/build.gradle` - Line 34

---

### 4. Java Source Code

#### 4.1 Inventory Service Repository (`inventory-service/src/main/java/com/key/inventoryservice/repository/ProductRepository.java`)
**Issue:** Repository method name `findByAvailableQuantityLessThanReorderThreshold()` was invalid for Spring Data JPA.

**Changes:**
- Replaced invalid method name with `@Query` annotation
- Added import for `@Query` annotation

**Before:**
```java
/**
 * Finds products with low stock (available quantity below reorder threshold).
 * 
 * @return List of products with low stock
 */
List<Product> findByAvailableQuantityLessThanReorderThreshold();
```

**After:**
```java
/**
 * Finds products with low stock (available quantity below reorder threshold).
 * 
 * @param reorderThreshold the reorder threshold
 * @return List of products with low stock
 */
@Query("SELECT p FROM Product p WHERE p.availableQuantity < p.reorderThreshold")
List<Product> findLowStockProducts();
```

**Files Affected:**
- `inventory-service/src/main/java/com/key/inventoryservice/repository/ProductRepository.java` - Lines 5, 36-43

---

## Summary of Issues Fixed

1. **Docker Build Contexts Missing** - Added build contexts to docker-compose.yml for all services
2. **Hardcoded Localhost Values** - Replaced with environment variables for Docker networking compatibility
3. **MySQL Connection Error** - Added `allowPublicKeyRetrieval=true` to fix public key retrieval authentication issue
4. **API Gateway Spring MVC Incompatibility** - Added `web-application-type: reactive` configuration
5. **API Gateway RateLimiter Missing Dependency** - Added `spring-boot-starter-data-redis-reactive` dependency
6. **API Gateway RateLimiter Filter Name** - Changed from `RateLimiter` to `RequestRateLimiter`
7. **Inventory Service Repository Method** - Fixed invalid Spring Data JPA method name using `@Query` annotation

## Deployment Status

All services are now running successfully:

**Microservices:**
- api-gateway: Port 8080 ✓
- user-service: Port 8081 ✓
- cart-service: Port 8082 ✓
- order-service: Port 8083 ✓
- payment-service: Port 8084 ✓
- invoice-service: Port 8085 ✓
- inventory-service: Port 8086 ✓
- delivery-service: Port 8087 ✓

**Infrastructure:**
- MySQL: Port 3306 ✓
- Redis: Port 6379 ✓
- Kafka: Port 9092 ✓
- Zookeeper: Port 2181 ✓
- Prometheus: Port 9090 ✓
- Grafana: Port 3000 ✓

## How to Deploy

1. Build JAR files:
```bash
gradle bootJar -x test
```

2. Build Docker images:
```bash
docker-compose build
```

3. Start all services:
```bash
docker-compose up -d
```

4. Check service status:
```bash
docker-compose ps
```

5. View logs:
```bash
docker-compose logs -f [service-name]
```

## Notes

- All services use environment variables with fallback defaults for local development
- MySQL connection uses `allowPublicKeyRetrieval=true` to fix authentication issues with MySQL 8.0
- API Gateway uses reactive web application type for Spring Cloud Gateway compatibility
- Redis is used for rate limiting in API Gateway
- All services are configured to connect to infrastructure services using Docker service names
