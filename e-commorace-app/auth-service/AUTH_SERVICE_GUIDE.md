# Auth Service — Complete Guide

> **Port:** `8090` · **Database:** `auth_service` · **Stack:** Spring Boot 3.2 · Spring Authorization Server · MySQL · JWT (RSA)

---

## Table of Contents

1. [What Is the Auth Service?](#1-what-is-the-auth-service)
2. [Where It Fits in the Platform](#2-where-it-fits-in-the-platform)
3. [Architecture Overview](#3-architecture-overview)
4. [Project Structure](#4-project-structure)
5. [Complete Request Flows](#5-complete-request-flows)
6. [Configuration Files (Detailed)](#6-configuration-files-detailed)
7. [Java Components Explained](#7-java-components-explained)
8. [JWT Token Anatomy](#8-jwt-token-anatomy)
9. [Public & Internal Endpoints](#9-public--internal-endpoints)
10. [Deployment Configuration](#10-deployment-configuration)
11. [Local Development Quick Start](#11-local-development-quick-start)
12. [Security Notes & Known Limits](#12-security-notes--known-limits)

> **Flow diagrams (with dotted lines for optional/internal paths):** see [AUTH_SERVICE_FLOW_DIAGRAMS.md](./AUTH_SERVICE_FLOW_DIAGRAMS.md)

---

## 1. What Is the Auth Service?

The **Auth Service** is the **identity and token issuer** for the entire e-commerce platform. In simple terms:

| It does | It does **not** do |
|---------|-------------------|
| Verify usernames and passwords | Store user profiles (address, phone, email details) |
| Issue **JWT access tokens** after successful login | Handle shopping carts, orders, or payments |
| Publish a **public signing key** (JWKS) so other services can verify tokens | Replace the API Gateway (clients still go through the gateway) |
| Store login credentials and roles in its own database | Expose registration to the public internet directly |

Think of it as the **bouncer + ID card printer** of the system:

1. A user (or Postman) proves who they are with username + password.
2. Auth Service checks credentials against the `auth_users` table.
3. If valid, it mints a signed **JWT** containing the username and roles.
4. The client sends that JWT on every API call.
5. The **API Gateway** and business services verify the JWT signature using the public key from Auth Service — **without calling Auth Service on every request**.

---

## 2. Where It Fits in the Platform

```mermaid
flowchart LR
    subgraph Clients
        PM[Postman / Frontend]
    end

    subgraph Edge
        GW[API Gateway :8080]
    end

    subgraph Auth
        AUTH[Auth Service :8090]
        AUTHDB[(auth_service DB)]
    end

    subgraph Business
        US[user-service]
        CS[cart-service]
        OS[order-service]
        MORE[... other services]
    end

    PM -->|1. POST /oauth2/token| GW
    GW -->|proxy| AUTH
    AUTH --> AUTHDB

    PM -->|2. API calls + Bearer JWT| GW
    GW -->|verify JWT via JWKS| AUTH
    GW --> US & CS & OS & MORE

    US -.->|POST /internal/users on registration| AUTH
```

| Service | Relationship to Auth Service |
|---------|---------------------------|
| **API Gateway** | Proxies `/oauth2/token`; validates JWTs using JWKS from Auth Service |
| **user-service** | Calls `POST /internal/users` after registration to create login credentials |
| **All 7 business services** | Configure `issuer-uri: http://auth-service:8090` to validate JWTs |
| **MySQL** | Hosts the dedicated `auth_service` database |

---

## 3. Architecture Overview

### 3.1 Internal Component Map

```mermaid
flowchart TB
    subgraph Config["config/"]
        ASC["AuthorizationServerConfig\n• OAuth2 client\n• RSA key pair → JWKS\n• Issuer URI"]
        SC["SecurityConfig\n• 2 security filter chains\n• Password grant wiring\n• JWT claim customizer\n• BCrypt encoder"]
        ADM["AdminUserInitializer\n• Seeds admin user on startup"]
    end

    subgraph OAuth2["oauth2/ (custom password grant)"]
        CONV["ResourceOwnerPasswordAuthenticationConverter"]
        TOK["ResourceOwnerPasswordAuthenticationToken"]
        PROV["ResourceOwnerPasswordAuthenticationProvider"]
    end

    subgraph Service["service/"]
        UDS["UserDetailsServiceImpl"]
    end

    subgraph Controller["controller/"]
        IUC["InternalUserController\nPOST /internal/users"]
    end

    subgraph Data["data layer"]
        REPO["AuthUserRepository"]
        ENT["AuthUser entity"]
        DB[(auth_users table)]
    end

    ASC --> SC
    CONV --> PROV
    PROV --> UDS
    SC --> CONV & PROV
    UDS --> REPO --> ENT --> DB
    IUC --> REPO
    SC --> IUC
    ADM --> REPO
```

### 3.2 Two Security Filter Chains

Auth Service runs **two separate Spring Security chains** (order matters):

| Chain | Order | Handles | Access |
|-------|-------|---------|--------|
| **Authorization Server chain** | 1 | `/oauth2/token`, `/.well-known/jwks.json`, OIDC endpoints | Client must authenticate (Basic auth with client id/secret) |
| **Default chain** | 2 | Everything else (`/actuator/health`, `/internal/**`, `/login`) | Health + internal endpoints are public; rest requires login |

---

## 4. Project Structure

```
auth-service/
├── build.gradle                          # Dependencies & build settings
├── Dockerfile                            # Container image definition
├── AUTH_SERVICE_GUIDE.md                 # This document
└── src/main/
    ├── java/com/key/authservice/
    │   ├── AuthServiceApplication.java   # Spring Boot entry point
    │   ├── config/
    │   │   ├── AuthorizationServerConfig.java
    │   │   ├── SecurityConfig.java
    │   │   └── AdminUserInitializer.java
    │   ├── controller/
    │   │   └── InternalUserController.java
    │   ├── entity/
    │   │   └── AuthUser.java
    │   ├── oauth2/                       # Custom password-grant support
    │   │   ├── ResourceOwnerPasswordAuthenticationConverter.java
    │   │   ├── ResourceOwnerPasswordAuthenticationToken.java
    │   │   └── ResourceOwnerPasswordAuthenticationProvider.java
    │   ├── repository/
    │   │   └── AuthUserRepository.java
    │   └── service/
    │       └── UserDetailsServiceImpl.java
    └── resources/
        └── application.yml               # Runtime configuration
```

---

## 5. Complete Request Flows

### 5.1 Flow A — User Login (Get JWT Token)

This is the main flow used by Postman and backend clients.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (Postman)
    participant GW as API Gateway :8080
    participant AUTH as Auth Service :8090
    participant DB as auth_service DB

    C->>GW: POST /oauth2/token<br/>Authorization: Basic ecommerce-client:secret<br/>Body: grant_type=password&username=admin&password=admin123
    GW->>AUTH: Forward request

    Note over AUTH: Chain 1 — OAuth2 token endpoint
    AUTH->>AUTH: Validate OAuth2 client (ecommerce-client)
    AUTH->>AUTH: ResourceOwnerPasswordAuthenticationConverter<br/>extracts username + password
    AUTH->>DB: UserDetailsServiceImpl.loadUserByUsername()
    DB-->>AUTH: AuthUser (BCrypt hash + roles)
    AUTH->>AUTH: BCrypt compare password
    AUTH->>AUTH: ResourceOwnerPasswordAuthenticationProvider<br/>builds token context
    AUTH->>AUTH: Sign JWT with RSA private key<br/>Add claims: roles, username, jti
    AUTH-->>GW: 200 OK { access_token, refresh_token, ... }
    GW-->>C: JWT access token
```

**Step-by-step in plain English:**

1. Client sends username, password, and grant type `password` to the token endpoint.
2. Client also proves it is an allowed application using `ecommerce-client` / `secret` (HTTP Basic).
3. Auth Service loads the user from `auth_users` and checks the BCrypt password hash.
4. If correct, it builds a JWT, signs it with the RSA private key, and returns it.
5. Client stores the token and sends `Authorization: Bearer <token>` on all later API calls.

---

### 5.2 Flow B — New User Registration (user-service → auth-service)

When someone registers via `POST /api/users`, credentials must exist in **both** databases.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as API Gateway
    participant US as user-service
    participant USERDB as user_service DB
    participant AUTH as Auth Service
    participant AUTHDB as auth_service DB

    C->>GW: POST /api/users { username, password, email, ... }
    GW->>US: Forward (public endpoint — no JWT required)
    US->>USERDB: Save user profile (BCrypt password in user DB)
    US->>AUTH: POST /internal/users<br/>{ username, rawPassword, roles }
    AUTH->>AUTHDB: BCrypt encode password, save AuthUser
    AUTH-->>US: 201 Created
    US-->>GW: 201 + UserDto
    GW-->>C: Registration success

    Note over C,AUTHDB: User can now login via Flow A
```

> **Important:** user-service sends the **raw** password to Auth Service. Auth Service encodes it independently with BCrypt. Sending an already-encoded password would cause double-hashing and login would always fail.

---

### 5.3 Flow C — Protected API Call (JWT Validation)

After login, Auth Service is **not** called on every request. Other services validate the JWT locally.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as API Gateway
    participant SVC as Business Service
    participant AUTH as Auth Service

    Note over AUTH: On startup, Gateway fetched JWKS once<br/>from /.well-known/jwks.json

    C->>GW: GET /api/users/1<br/>Authorization: Bearer eyJhbG...
    GW->>GW: Verify JWT signature (RSA public key from JWKS cache)
    GW->>GW: Check iss, exp, roles
    GW->>SVC: Forward request (+ optional X-User-Id header)
    SVC->>SVC: Resource server validates JWT again
    SVC-->>GW: 200 OK
    GW-->>C: Response
```

---

### 5.4 Flow D — Startup Admin Bootstrap

On first startup, if no admin user exists, one is created automatically.

```
Application starts
    → AdminUserInitializer.run()
    → Check auth_users for username "admin"
    → If missing: insert admin with ROLE_ADMIN, BCrypt password
    → Log: "Seeded default admin user 'admin'"
```

Default credentials (overridable via env vars): **`admin` / `admin123`**

---

## 6. Configuration Files (Detailed)

### 6.1 `build.gradle`

**What it does:** Declares how the project is built and which libraries it depends on.

| Setting | Value | Why |
|---------|-------|-----|
| `java { sourceCompatibility = '17' }` | Java 17 | Matches all other microservices in the platform |
| `spring-boot 3.2.0` | Boot version | Provides auto-configuration and embedded Tomcat |
| `group / version` | `com.key` / `1.0.0` | Used for Docker image tagging (`auth-service:1.0.0`) |

**Key dependencies and why each is needed:**

| Dependency | Purpose | Effect if removed |
|------------|---------|-------------------|
| `spring-boot-starter-oauth2-authorization-server` | Core OAuth2 / JWT issuer | Service cannot issue tokens at all |
| `spring-boot-starter-security` | Spring Security framework | No authentication, no security filters |
| `spring-boot-starter-web` | REST endpoints, embedded Tomcat | No HTTP server; JWKS and token endpoints unavailable |
| `spring-boot-starter-actuator` | `/actuator/health` probes | Kubernetes liveness/readiness probes fail |
| `spring-boot-starter-data-jpa` | Database access via Hibernate | Cannot load users from MySQL |
| `mysql-connector-j` | MySQL JDBC driver | Cannot connect to `auth_service` database |
| `lombok` | Reduces boilerplate (`@Data`, `@Builder`) | More verbose entity/repository code |

---

### 6.2 `application.yml`

**What it does:** Controls runtime behavior — database, port, issuer URI, admin seed, logging, and health endpoints.

#### Spring Application Name

```yaml
spring:
  application:
    name: auth-service
```

| Aspect | Detail |
|--------|--------|
| **What** | Registers the service name with Spring Cloud / logging / metrics |
| **Why** | Identifies this instance in logs and service discovery |
| **Effect** | Log lines and actuator info show `auth-service` as the application name |

---

#### Data Source (MySQL)

```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/auth_service?...}
    username: ${SPRING_DATASOURCE_USERNAME:root}
    password: ${SPRING_DATASOURCE_PASSWORD:root}
    driver-class-name: com.mysql.cj.jdbc.Driver
```

| Property | Default | What it does | Why needed |
|----------|---------|--------------|------------|
| `SPRING_DATASOURCE_URL` | `localhost:3306/auth_service` | JDBC connection string | Points to the dedicated auth database |
| `createDatabaseIfNotExist=true` | in URL | Auto-creates DB if missing | Simplifies first-time local setup |
| `username / password` | `root / root` | DB credentials | Overridden in K8s via `db-secret` |
| `driver-class-name` | MySQL 8 driver | Tells JPA which JDBC driver to load | Required for MySQL connectivity |

> **K8s override:** `jdbc:mysql://mysql:3306/auth_service?...` (host `mysql` = cluster service name)

---

#### JPA / Hibernate

```yaml
spring:
  jpa:
    hibernate:
      ddl-auto: update
    show-sql: true
    properties:
      hibernate:
        dialect: org.hibernate.dialect.MySQLDialect
```

| Property | Value | What it does | Why / Impact |
|----------|-------|--------------|--------------|
| `ddl-auto: update` | Auto schema sync | Creates/updates `auth_users` table on startup | **Dev-friendly** — no manual SQL migrations needed |
| `show-sql: true` | Logs all SQL | Prints INSERT/SELECT to console | Helps debugging; **disable in production** |
| `dialect: MySQLDialect` | MySQL-specific SQL | Generates correct SQL for MySQL 8 | Wrong dialect → SQL errors at runtime |

> **Production note:** Change `ddl-auto` to `validate` so Hibernate never alters schema in prod.

---

#### Auth Custom Properties

```yaml
auth:
  issuer-uri: ${AUTH_SERVICE_ISSUER_URI:http://auth-service:8090}
  admin:
    username: ${AUTH_ADMIN_USERNAME:admin}
    password: ${AUTH_ADMIN_PASSWORD:admin123}
```

| Property | Default | What it does | Why needed |
|----------|---------|--------------|------------|
| `auth.issuer-uri` | `http://auth-service:8090` | Embedded in every JWT as the `iss` claim | **Must exactly match** `issuer-uri` configured in Gateway and all resource servers |
| `auth.admin.username` | `admin` | Username for bootstrap admin | Allows first login without manual DB insert |
| `auth.admin.password` | `admin123` | Password for bootstrap admin | Overridden in K8s via `auth-secret` |

> **Critical:** If `iss` in the JWT does not match what the Gateway expects, **every protected API call returns 401**.

| Environment | Recommended `AUTH_SERVICE_ISSUER_URI` |
|-------------|--------------------------------------|
| Kubernetes | `http://auth-service:8090` |
| Local `bootRun` + Postman | `http://localhost:8090` |

---

#### Server Port

```yaml
server:
  port: 8090
```

| Aspect | Detail |
|--------|--------|
| **What** | HTTP port the embedded Tomcat listens on |
| **Why 8090** | Avoids conflict with API Gateway (8080) and business services (8081–8087) |
| **Effect** | All endpoints (`/oauth2/token`, JWKS, health) are on port 8090 |

---

#### Actuator (Health Checks)

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      show-details: always
```

| Aspect | Detail |
|--------|--------|
| **What** | Exposes Spring Boot Actuator endpoints |
| **Why** | Kubernetes uses `/actuator/health` for liveness and readiness probes |
| **`show-details: always`** | Returns full health JSON (DB status, disk, etc.) |
| **Effect if removed** | K8s probes fail → pod marked unhealthy → restart loop |

---

#### Logging

```yaml
logging:
  level:
    com.key: DEBUG
    org.springframework.security: DEBUG
```

| Aspect | Detail |
|--------|--------|
| **What** | Verbose logging for app code and Spring Security |
| **Why (dev)** | See token requests, authentication decisions, SQL issues |
| **Production** | Reduce to `INFO` or `WARN` — DEBUG logs may expose security details |

---

### 6.3 `Dockerfile`

```dockerfile
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY build/libs/*.jar app.jar
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "app.jar"]
```

| Line | What it does | Why needed |
|------|--------------|------------|
| `eclipse-temurin:17-jre-alpine` | Lightweight Java 17 runtime | Matches `sourceCompatibility = 17`; smaller image than full JDK |
| `COPY build/libs/*.jar` | Copies the boot JAR built by Gradle | Container needs the compiled application |
| `EXPOSE 8090` | Documents the port | Matches `server.port` and K8s `containerPort` |
| `ENTRYPOINT java -jar` | Starts the Spring Boot app | Standard way to run fat JAR in containers |

**Build order:** Run `.\gradlew :auth-service:bootJar` **before** `docker build`.

---

### 6.4 `k8s/auth-service-deployment.yaml`

**What it does:** Tells Kubernetes how to run Auth Service — pods, env vars, probes, and networking.

#### Deployment Highlights

| Section | Configuration | Purpose |
|---------|---------------|---------|
| **Namespace** | `e-commerce` | Isolates all platform pods |
| **Replicas** | `1` | Single instance (dev/local); scale later for HA |
| **Strategy** | `Recreate` | Stops old pod before starting new (safe for single replica + DB) |
| **initContainer** | `wait-for-mysql` | Blocks startup until MySQL port 3306 is reachable |
| **image** | `auth-service:1.0.0` | Local/kind image tag (must be built and loaded first) |
| **imagePullPolicy** | `IfNotPresent` | Uses local image without pulling from registry |

#### Environment Variables

| Env Var | Source | What it affects |
|---------|--------|-----------------|
| `SPRING_DATASOURCE_URL` | Hardcoded in YAML | JDBC URL pointing to `mysql:3306/auth_service` |
| `SPRING_DATASOURCE_USERNAME` | `db-secret` | MySQL username |
| `SPRING_DATASOURCE_PASSWORD` | `db-secret` | MySQL password |
| `AUTH_SERVICE_ISSUER_URI` | `app-config` ConfigMap | JWT `iss` claim → must match Gateway config |
| `AUTH_ADMIN_USERNAME` | Hardcoded `admin` | Bootstrap admin username |
| `AUTH_ADMIN_PASSWORD` | `auth-secret` | Bootstrap admin password (not hardcoded in image) |

#### Health Probes

| Probe | Path | initialDelaySeconds | Why |
|-------|------|---------------------|-----|
| **Liveness** | `/actuator/health` | 60s | RSA key generation + DB init need time on first start |
| **Readiness** | `/actuator/health` | 60s | Pod receives traffic only when fully ready |

#### Service (ClusterIP)

```yaml
name: auth-service
port: 8090
type: ClusterIP
```

| Aspect | Detail |
|--------|--------|
| **What** | Internal DNS name `auth-service` inside the cluster |
| **Why ClusterIP** | Not exposed to the internet — only other pods can reach it |
| **Effect** | user-service calls `http://auth-service:8090/internal/users`; Gateway proxies to `http://auth-service:8090/oauth2/token` |

---

### 6.5 Related Platform Config (outside auth-service/)

These files are **not inside** `auth-service/` but directly affect how it runs:

| File | What it configures for Auth Service |
|------|-----------------------------------|
| `k8s/configmap.yaml` | `AUTH_SERVICE_ISSUER_URI`, `AUTH_SERVICE_URL` |
| `k8s/secret.yaml` | `auth-secret` (admin password, oauth client secret) |
| `k8s/mysql-init-configmap.yaml` | `CREATE DATABASE auth_service` |
| `api-gateway/application.yml` | Route to auth-service + `issuer-uri` |
| `user-service/application.yml` | `auth.service.url` for Feign client |

---

## 7. Java Components Explained

### 7.1 `AuthorizationServerConfig.java`

| Bean | Responsibility |
|------|----------------|
| `registeredClientRepository()` | Registers OAuth2 client `ecommerce-client` with grants: PASSWORD, CLIENT_CREDENTIALS, REFRESH_TOKEN |
| `jwkSource()` | Generates RSA-2048 key pair at startup; publishes public key via JWKS endpoint |
| `authorizationServerSettings()` | Sets issuer URI (`auth.issuer-uri`) embedded in every JWT |

**Registered client defaults:**

| Setting | Value |
|---------|-------|
| Client ID | `ecommerce-client` |
| Client Secret | `{noop}secret` (plain text — dev only) |
| Access token TTL | 1 hour |
| Refresh token TTL | 7 days |
| Scopes | `openid`, `read`, `write` |

---

### 7.2 `SecurityConfig.java`

| Bean | Responsibility |
|------|----------------|
| `authorizationServerSecurityFilterChain` | Secures OAuth2 endpoints; wires custom password grant |
| `defaultSecurityFilterChain` | Permits `/actuator/health` and `/internal/**`; form login for everything else |
| `authenticationManager` | Validates username/password via `UserDetailsServiceImpl` + BCrypt |
| `passwordEncoder` | BCrypt strength 12 |
| `tokenCustomizer` | Adds `roles`, `username`, and `jti` claims to every access token JWT |

---

### 7.3 Custom Password Grant (`oauth2/` package)

Spring Authorization Server **does not include** the password grant by default (deprecated in OAuth 2.1). These three classes add it back:

| Class | Role |
|-------|------|
| `ResourceOwnerPasswordAuthenticationConverter` | Reads `grant_type=password`, `username`, `password` from the HTTP request |
| `ResourceOwnerPasswordAuthenticationToken` | Holds parsed credentials during authentication |
| `ResourceOwnerPasswordAuthenticationProvider` | Validates user, generates access + refresh tokens, saves authorization |

---

### 7.4 Data Layer

**`AuthUser` entity → `auth_users` table:**

| Column | Type | Description |
|--------|------|-------------|
| `id` | BIGINT (PK) | Auto-generated |
| `username` | VARCHAR (unique) | Login name — must match user-service |
| `password` | VARCHAR | BCrypt hash — never plain text |
| `roles` | VARCHAR | Comma-separated, e.g. `ROLE_CUSTOMER` or `ROLE_ADMIN,ROLE_SUPPORT` |
| `enabled` | BOOLEAN | Account active flag |

**`InternalUserController`** — `POST /internal/users`:

| Request field | Description |
|---------------|-------------|
| `username` | Login name |
| `rawPassword` | Plain password (Auth Service BCrypt-encodes it) |
| `roles` | Defaults to `ROLE_CUSTOMER` if omitted |

| Response | Meaning |
|----------|---------|
| `201 Created` | User credentials saved |
| `409 Conflict` | Username already exists |

---

## 8. JWT Token Anatomy

After a successful login, the access token is a signed JWT. Example decoded payload:

```json
{
  "sub": "admin",
  "iss": "http://auth-service:8090",
  "iat": 1710000000,
  "exp": 1710003600,
  "roles": ["ROLE_ADMIN"],
  "username": "admin",
  "jti": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
  "scope": ["openid", "read", "write"]
}
```

| Claim | Source | Used by |
|-------|--------|---------|
| `sub` | Authenticated username | Identity in downstream services |
| `iss` | `auth.issuer-uri` | Gateway/services verify token issuer |
| `roles` | `tokenCustomizer` | `@PreAuthorize("hasRole('ADMIN')")` in business services |
| `username` | `tokenCustomizer` | Convenience claim for logging / headers |
| `jti` | `tokenCustomizer` (UUID) | Future JWT blacklist / logout (Redis plan) |
| `exp` | Token settings (1 hour) | Automatic expiry — expired tokens → 401 |

---

## 9. Public & Internal Endpoints

| Method | Path | Auth required? | Called by | Purpose |
|--------|------|----------------|-----------|---------|
| `GET` | `/actuator/health` | No | Kubernetes probes | Health check |
| `GET` | `/.well-known/jwks.json` | No* | Gateway, all services | Fetch RSA public key |
| `POST` | `/oauth2/token` | Client credentials (Basic) | Postman, clients | Issue JWT |
| `POST` | `/internal/users` | No (cluster-internal) | user-service Feign | Create login credentials |
| `GET` | `/login` | No | Browser (OAuth code flow) | Login form (future UI) |

\* JWKS is public by design — only the **public** key is exposed, never the private signing key.

---

## 10. Deployment Configuration

### Build & Deploy (Kubernetes / kind)

```powershell
# 1. Build JAR
.\gradlew :auth-service:bootJar

# 2. Build Docker image
docker build -t auth-service:1.0.0 auth-service

# 3. Load into kind (if using kind)
kind load docker-image auth-service:1.0.0 --name e-commerce

# 4. Deploy (with other services)
cd k8s
kubectl apply -f secret.yaml
kubectl apply -f mysql-init-configmap.yaml
kubectl apply -f configmap.yaml
kubectl apply -f auth-service-deployment.yaml
```

### Verify Deployment

```powershell
kubectl get pods -n e-commerce -l app=auth-service
kubectl logs -l app=auth-service -n e-commerce --tail=50

# Port-forward for local testing
kubectl port-forward svc/auth-service 8090:8090 -n e-commerce
curl http://localhost:8090/actuator/health
```

### Get a Token (Postman / curl)

```bash
curl -X POST http://localhost:8090/oauth2/token \
  -u ecommerce-client:secret \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password&username=admin&password=admin123&scope=openid"
```

---

## 11. Local Development Quick Start

**Prerequisites:** MySQL running on `localhost:3306`, Java 17, Gradle.

```powershell
# Start MySQL (Docker Compose infra)
docker compose up -d mysql

# Run auth-service
.\gradlew :auth-service:bootRun

# For local Postman testing, set issuer to localhost:
$env:AUTH_SERVICE_ISSUER_URI = "http://localhost:8090"
.\gradlew :auth-service:bootRun
```

| Check | URL |
|-------|-----|
| Health | http://localhost:8090/actuator/health |
| JWKS | http://localhost:8090/.well-known/jwks.json |
| Token | POST http://localhost:8090/oauth2/token |

---

## 12. Security Notes & Known Limits

> **Development vs Production** — the current setup is optimized for local development and learning. Several items below should be hardened before production.

| Topic | Current (Dev) | Production Recommendation |
|-------|---------------|--------------------------|
| Client secret | `{noop}secret` hardcoded | Load from K8s Secret; use BCrypt-encoded secret |
| RSA signing key | Generated on every restart | Persist in K8s Secret / Vault — otherwise all tokens invalidate on restart |
| OAuth2 clients | In-memory (`InMemoryRegisteredClientRepository`) | `JdbcRegisteredClientRepository` — survives restarts |
| `/internal/users` | `permitAll()` | NetworkPolicy, mTLS, or service-account token |
| Password grant | Enabled (Postman/dev) | Replace with Authorization Code + PKCE for browser UI |
| `ddl-auto` | `update` | `validate` + proper DB migrations (Flyway/Liquibase) |
| Admin password | Default `admin123` | Strong password via Secret; force change on first login |
| JWT logout | ✅ Implemented | Redis blacklist via `jti` + `/api/auth/logout` |

---

## Quick Reference Card

```
┌─────────────────────────────────────────────────────────────────┐
│  AUTH SERVICE QUICK REFERENCE                                   │
├─────────────────────────────────────────────────────────────────┤
│  Port          │ 8090                                           │
│  Database      │ auth_service.auth_users                        │
│  Client ID     │ ecommerce-client                               │
│  Client Secret │ secret                                         │
│  Default Admin │ admin / admin123                               │
│  Issuer (K8s)  │ http://auth-service:8090                       │
│  Issuer (local)│ http://localhost:8090                          │
│  Token TTL     │ 1 hour access / 7 days refresh                 │
│  Get Token     │ POST /oauth2/token (grant_type=password)       │
│  Public Key    │ GET /.well-known/jwks.json                     │
│  Register User │ POST /internal/users (from user-service only)  │
└─────────────────────────────────────────────────────────────────┘
```

---

*Document generated for the e-commorace-app Auth Service module. For the full platform security plan, see `SECURITY_IMPLEMENTATION_PLAN.md` in the repository root.*
