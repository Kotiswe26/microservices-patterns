# OAuth2 + JWT + Role-Based Security — Full Implementation Plan

> **Status:** **Mostly implemented** (June 2026). Phases 1–4 and JWT blacklist are in code; PKCE, production secrets, and automated tests remain open.  
> ~~Strikethrough~~ below = original gap text, now resolved.  
> **Goal:** Spring Authorization Server as token issuer, OAuth2 Resource Server on gateway and business services, RBAC via `@PreAuthorize`.
>
> **Diagrams:** All Mermaid charts use **+50% font size** (24px labels, 22px sequence messages). Use VS Code/Cursor Markdown Preview or GitHub to render. If a diagram still looks small, zoom the preview (`Ctrl` + `+`) or open the block in [Mermaid Live Editor](https://mermaid.live).

---

## Table of Contents

1. [Architecture Overview](#1-architecture-overview)
2. [Roles and Access Matrix](#2-roles-and-access-matrix)
3. [Token Flow Explained](#3-token-flow-explained)
4. [What is Missing Today (Current Gaps)](#4-what-is-missing-today-current-gaps)
5. [Implementation Phases](#5-implementation-phases)
6. [Phase 1 — New `auth-service` Module](#6-phase-1--new-auth-service-module)
7. [Phase 2 — User-Service: Passwords + Roles](#7-phase-2--user-service-passwords--roles)
8. [Phase 3 — API Gateway: Resource Server + Route Rules](#8-phase-3--api-gateway-resource-server--route-rules)
9. [Phase 4 — Business Services: Resource Server + `@PreAuthorize`](#9-phase-4--business-services-resource-server--preauthorize)
10. [Phase 5 — Kubernetes: New Deployment, Secrets, ConfigMap, DB Init](#10-phase-5--kubernetes-new-deployment-secrets-configmap-db-init)
11. [Phase 6 — Postman / E2E Collection Updates](#11-phase-6--postman--e2e-collection-updates)
12. [Phase 7 — Documentation Updates](#12-phase-7--documentation-updates)
13. [File Change Summary (All Files)](#13-file-change-summary-all-files)
14. [Common Mistakes to Avoid](#14-common-mistakes-to-avoid)
15. [Testing Checklist](#15-testing-checklist)

---

## 1. Architecture Overview

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TB
    subgraph Client["Client (Postman / Browser)"]
        P[Postman / UI]
    end

    subgraph K8S["Kubernetes — namespace: e-commerce"]
        subgraph AuthSvc["auth-service :8090"]
            SAS["Spring Authorization Server\nIssues JWT tokens\nHosts JWKS endpoint"]
            AuthDB[("auth_service DB\nauth_users + roles")]
            SAS --- AuthDB
        end

        subgraph GW["api-gateway :8080"]
            RS0["Resource Server\nValidate JWT via JWKS\nPermit public paths\nForward X-User-Id, X-User-Roles"]
        end

        subgraph Services["Business Services (Resource Servers)"]
            US["user-service :8081\n@PreAuthorize"]
            CS["cart-service :8082\n@PreAuthorize"]
            OS["order-service :8083\n@PreAuthorize"]
            PS["payment-service :8084\n@PreAuthorize"]
            IS["invoice-service :8085\n@PreAuthorize"]
            INV["inventory-service :8086\n@PreAuthorize"]
            DS["delivery-service :8087\n@PreAuthorize"]
        end
    end

    P -- "Step 0b: POST /oauth2/token\n(form: grant_type=password, username, password)" --> SAS
    SAS -- "200 OK: {access_token: eyJ...}" --> P
    P -- "Step 1-8: Bearer JWT\nAuthorization header" --> GW
    GW -- "JWKS fetch at startup\n(/.well-known/jwks.json)" --> SAS
    GW -- "Bearer JWT forwarded\n+ X-User-Id, X-User-Roles" --> US
    GW --> CS
    GW --> OS
    GW --> PS
    GW --> IS
    GW --> INV
    GW --> DS
```

### Key concepts

| Term | Meaning in this project |
|------|------------------------|
| **Authorization Server** | `auth-service` — issues JWT access tokens after login |
| **Resource Server** | Every service that **validates** the JWT on incoming requests |
| **JWT** | JSON Web Token — stateless, signed with RSA private key; contains `sub` (userId), `roles`, `exp`, `iss` |
| **JWKS** | JSON Web Key Set — public key(s) published by `auth-service` at `/.well-known/jwks.json`; used by services to verify signatures **without calling auth-service** |
| **`issuer-uri`** | `http://auth-service:8090` — every resource server must configure this to fetch JWKS |

---

## 2. Roles and Access Matrix

Three roles are defined. Roles are stored in the `user_roles` table (part of `auth_service` DB) and embedded in the JWT under the claim key `"roles"`.

| Role | Who | Description |
|------|-----|-------------|
| `ROLE_CUSTOMER` | Registered shoppers | Can manage their own cart, place orders, pay, view own invoices and deliveries |
| `ROLE_ADMIN` | Back-office staff | Full access to all resources including inventory management, all orders, all users, refunds |
| `ROLE_SUPPORT` | Customer support | Read-only access to any order, payment, invoice, delivery |

### Per-endpoint access rules

The `ADMIN` role can access everything. Rules below are minimum requirements.

| # | Method | Path | CUSTOMER | ADMIN | SUPPORT | PUBLIC |
|---|--------|------|----------|-------|---------|--------|
| — | POST | `/api/users` (register) | — | — | — | ✅ |
| — | POST | `/oauth2/token` (login) | — | — | — | ✅ |
| — | GET | `/actuator/health` | — | — | — | ✅ |
| 1 | GET | `/api/users/{id}` | own id only | ✅ | ✅ | ❌ |
| 2 | GET | `/api/users` | ❌ | ✅ | ✅ | ❌ |
| 3 | PUT | `/api/users/{id}` | own id only | ✅ | ❌ | ❌ |
| 4 | DELETE | `/api/users/{id}` | ❌ | ✅ | ❌ | ❌ |
| 5 | GET | `/api/carts/user/{userId}` | own userId | ✅ | ✅ | ❌ |
| 6 | POST | `/api/carts/user/{userId}/items` | own userId | ✅ | ❌ | ❌ |
| 7 | PUT/DELETE | `/api/carts/user/{userId}/**` | own userId | ✅ | ❌ | ❌ |
| 8 | POST | `/api/orders` | ✅ | ✅ | ❌ | ❌ |
| 9 | GET | `/api/orders/{id}` | own orderId | ✅ | ✅ | ❌ |
| 10 | GET | `/api/orders/user/{userId}` | own userId | ✅ | ✅ | ❌ |
| 11 | PUT | `/api/orders/{id}/status` | ❌ | ✅ | ❌ | ❌ |
| 12 | POST | `/api/orders/{id}/cancel` | own orderId | ✅ | ❌ | ❌ |
| 13 | POST | `/api/payments` | ✅ | ✅ | ❌ | ❌ |
| 14 | GET | `/api/payments/{id}` | own paymentId | ✅ | ✅ | ❌ |
| 15 | GET | `/api/payments/user/{userId}` | own userId | ✅ | ✅ | ❌ |
| 16 | POST | `/api/payments/{id}/refund` | ❌ | ✅ | ❌ | ❌ |
| 17 | POST | `/api/invoices` | ✅ | ✅ | ❌ | ❌ |
| 18 | GET | `/api/invoices/{id}` | own invoiceId | ✅ | ✅ | ❌ |
| 19 | POST | `/api/invoices/{id}/issue` | ❌ | ✅ | ❌ | ❌ |
| 20 | POST | `/api/invoices/{id}/pay` | ❌ | ✅ | ❌ | ❌ |
| 21 | POST | `/api/inventory/products` | ❌ | ✅ | ❌ | ❌ |
| 22 | GET | `/api/inventory/products/**` | ✅ | ✅ | ✅ | ✅ (catalog browse) |
| 23 | POST | `/api/inventory/stock/**` | ❌ | ✅ | ❌ | ❌ |
| 24 | POST | `/api/delivery` | ❌ | ✅ | ❌ | ❌ |
| 25 | GET | `/api/delivery/**` | own deliveryId/userId | ✅ | ✅ | ❌ |
| 26 | PUT | `/api/delivery/{id}/status` | ❌ | ✅ | ❌ | ❌ |

---

## 3. Token Flow Explained

### Step-by-step (Postman E2E with security)

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'sequence': {'diagramMarginX': 40, 'diagramMarginY': 24, 'actorMargin': 90, 'width': 220, 'height': 72, 'messageMargin': 45}}}%%
sequenceDiagram
    autonumber
    participant C as Postman / Client
    participant GW as API Gateway :8080
    participant Auth as auth-service :8090
    participant US as user-service :8081
    participant OS as order-service :8083

    Note over C,Auth: Step 0a — Registration (public, no token)
    C->>GW: POST /api/users (username, email, password, ...)
    GW->>US: forward to user-service
    US->>US: BCrypt encode password, save to user_service DB
    US->>Auth: POST /internal/users (username, rawPassword, roles)
    Auth->>Auth: BCrypt encode, save to auth_service DB
    US-->>C: 201 Created {id: 5, username: "e2euser"}

    Note over C,Auth: Step 0b — Get access token (public, no token)
    C->>GW: POST /oauth2/token (form: grant_type=password,\nusername, password, client_id, client_secret)
    GW->>Auth: forward to auth-service
    Auth->>Auth: load AuthUser, verify BCrypt password,\nbuild JWT with sub=5, roles=[ROLE_CUSTOMER]
    Auth-->>C: 200 OK {access_token: "eyJ...", expires_in: 3600}

    Note over C,OS: Steps 2–8 — Protected API calls
    C->>GW: POST /api/orders\nAuthorization: Bearer eyJ...
    GW->>GW: Validate JWT signature (JWKS cache)\nCheck expiry, issuer\nExtract sub=5, roles=[ROLE_CUSTOMER]
    GW-->>C: 401 Unauthorized (if token invalid/expired)
    GW->>OS: Forward request\n+ Authorization: Bearer eyJ...\n+ X-User-Id: 5\n+ X-User-Roles: ROLE_CUSTOMER
    OS->>OS: Validate JWT (Resource Server)\n@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
    OS-->>C: 403 Forbidden (if role insufficient)
    OS-->>C: 201 Created {orderId: 10} (if authorized)
```

### What is inside the JWT

```json
{
  "sub": "5",
  "jti": "a3f8c1d2-9b4e-4f3a-8c2d-1e5f7a9b0c3d",
  "iss": "http://auth-service:8090",
  "iat": 1716000000,
  "exp": 1716003600,
  "roles": ["ROLE_CUSTOMER"],
  "username": "e2euser",
  "email": "e2e@example.com"
}
```

| Claim | Meaning | Used by |
|-------|---------|---------|
| `sub` | User ID (from `users.id`) | Ownership checks in `@PreAuthorize` |
| `jti` | Unique token ID (UUID) | Redis JWT blacklist — required for logout/revocation |
| `iss` | Issuer URL of auth-service | Resource servers verify this against configured `issuer-uri` |
| `exp` | Expiry epoch timestamp | Gateway + services reject expired tokens |
| `roles` | List of roles | `@PreAuthorize` and security filter chains |
| `username` | Username string | Logging, audit |

---

## 4. What is Missing Today (Current Gaps)

### Implementation status (June 2026)

| Phase | Focus | Status |
|-------|-------|--------|
| 1 | Create `auth-service` | ✅ Done — SAS, JWKS, Docker Compose + K8s manifest |
| 2 | user-service: BCrypt + roles sync | ✅ Done — Feign to auth `/internal/users` |
| 3 | Secure API Gateway | ✅ Done — JWT validation, CORS, security headers, spoof strip |
| 4 | Secure all business services | ✅ Done — Resource server + `@PreAuthorize` on controllers |
| 5 | Kubernetes deploy + secrets | 🟡 Partial — manifests exist; prod secrets TBD |
| 6 | Postman OAuth step | ⬜ Open — `api-collection.json` needs token step |
| 7 | Documentation sync | 🟡 Partial — this doc + related plans being updated |

### ~~Historical gaps (all addressed in code)~~

~~Before security could be added, these existing gaps had to be fixed.~~ All items below are **done** unless noted.

### ~~Gap 1 — Password is not hashed~~ ✅ Fixed

~~**Required fix:** Inject `PasswordEncoder` (BCrypt)...~~ — BCrypt used in user-service registration.

### ~~Gap 2 — No `roles` field on `User` entity~~ ✅ Fixed

Roles synced to auth-service; JWT carries `roles` claim.

### ~~Gap 3 — No Spring Security dependency anywhere~~ ✅ Fixed

All business services + gateway + auth-service include Spring Security / OAuth2 resource server.

### ~~Gap 4 — All APIs are open~~ ✅ Fixed

`SecurityFilterChain` + `@PreAuthorize` on business controllers.

### ~~Gap 5 — `UserDto` does not carry roles~~ ✅ Addressed

Auth-service loads roles from `auth_users` / `user_roles` for token issuance.

### ~~Gap 6 — No `auth-service` exists~~ ✅ Fixed

`auth-service` module on port 8090 in Docker Compose.

### ~~Gap 7 — Gateway has no JWT validation~~ ✅ Fixed

Gateway OAuth2 resource server + JWKS from auth-service.

### ~~Gap 8 — No `auth_service` database~~ 🟡 Partial

auth-service uses MySQL; verify `k8s/mysql-init` includes `auth_service` for K8s.

### ~~Gap 9 — No gateway route for auth-service~~ ✅ Fixed

Gateway routes `/oauth2/**` and auth endpoints to auth-service.

### Still open (production hardening)

| Item | Notes |
|------|-------|
| Authorization Code + PKCE | UI uses password grant today |
| Block `ROLE_ADMIN` on public registration | ⬜ |
| Production OAuth client secret | Dev `{noop}secret` |
| Automated `@WithMockUser` / RBAC tests | ⬜ |
| Actuator lockdown beyond health/info | ⬜ |
| NetworkPolicy / mTLS for `/internal/**` | ⬜ |
| Feign JWT propagation (vs internal API key) | 🟡 Internal key used for compensation |

## 5. Implementation Phases

| Phase | Focus | Services Changed |
|-------|-------|-----------------|
| 1 | Create `auth-service` from scratch | New module |
| 2 | Fix user-service: BCrypt + roles | `user-service` |
| 3 | Secure API Gateway | `api-gateway` |
| 4 | Secure all business services | All 7 services |
| 5 | Kubernetes: deployment + secrets + DB | `k8s/` folder |
| 6 | Postman / E2E collection | `api-collection.json` |
| 7 | Documentation | `.md` files |

### Phase dependency order

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart LR
    P1["Phase 1\nCreate auth-service\n(SAS + DB + JWKS)"]
    P2["Phase 2\nuser-service\n(BCrypt + roles + Feign)"]
    P3["Phase 3\nAPI Gateway\n(Resource Server + routes)"]
    P4["Phase 4\nAll 7 services\n(@PreAuthorize)"]
    P5["Phase 5\nKubernetes\n(Deploy + Secrets + DB)"]
    P6["Phase 6\nPostman E2E\n(Token step + headers)"]
    P7["Phase 7\nDocs update"]

    P1 --> P2
    P1 --> P3
    P2 --> P4
    P3 --> P4
    P4 --> P5
    P5 --> P6
    P6 --> P7
```

> **Read before starting:** Phase 1 must be complete before Phase 2 or 3 can be tested. Phases 2 and 3 can be worked on in parallel. Phase 4 requires both Phase 2 and 3 to be done.

---

## 6. Phase 1 — New `auth-service` Module

### auth-service internal component diagram

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TB
    subgraph AuthService["auth-service :8090"]
        subgraph Config["config/"]
            ASC["AuthorizationServerConfig.java\n• RegisteredClient (ecommerce-client)\n• RSA KeyPair → JWKS\n• AuthorizationServerSettings\n• OAuth2TokenCustomizer (add roles claim)"]
            SC["SecurityConfig.java\n• Chain 1: SAS endpoints (/oauth2/token, JWKS)\n• Chain 2: health + login page\n• BCryptPasswordEncoder bean"]
        end

        subgraph Service["service/"]
            UDS["UserDetailsServiceImpl.java\n• loadUserByUsername()\n• Reads AuthUser from DB\n• Builds Spring UserDetails"]
        end

        subgraph Controller["controller/"]
            IUC["InternalUserController.java\n• POST /internal/users\n• Called by user-service after registration\n• BCrypt encodes password, saves AuthUser"]
        end

        subgraph Entity["entity/"]
            AU["AuthUser.java\n• id, username, password (BCrypt)\n• roles (e.g. ROLE_CUSTOMER)\n• enabled"]
        end

        subgraph Repo["repository/"]
            AUR["AuthUserRepository.java\n• findByUsername()"]
        end

        ASC -- uses --> UDS
        SC -- creates PasswordEncoder --> IUC
        UDS --> AUR
        IUC --> AUR
        AUR --> AU
    end

    ExtToken["/oauth2/token\nPostman calls to get JWT"]
    ExtJWKS["/.well-known/jwks.json\nGateway + services\nfetch RSA public key"]
    ExtInternal["/internal/users\nuser-service calls\nafter registration"]

    ExtToken --> ASC
    ExtJWKS --> ASC
    ExtInternal --> IUC
```

### What to create

Create a new Spring Boot project at the same level as `user-service/`, `cart-service/`, etc.

```
e-commorace-app/
  auth-service/              ← NEW
    build.gradle
    src/main/java/com/key/authservice/
      AuthServiceApplication.java
      config/
        AuthorizationServerConfig.java   ← SAS core config
        SecurityConfig.java              ← HTTP security
      service/
        UserDetailsServiceImpl.java      ← loads user from user-service DB
      dto/
        LoginRequest.java                ← optional helper
    src/main/resources/
      application.yml
```

---

### File: `auth-service/build.gradle`

**Why:** Declares Spring Authorization Server dependency plus JPA (to load users from DB or call user-service).

```gradle
plugins {
    id 'java'
    id 'org.springframework.boot' version '3.2.0'
}

group = 'com.key'
version = '1.0.0'

java {
    sourceCompatibility = '17'
}

repositories {
    mavenCentral()
}

dependencies {
    // Spring Authorization Server - this is the core dependency that makes
    // this service an OAuth2 token issuer
    implementation 'org.springframework.boot:spring-boot-starter-oauth2-authorization-server'

    // Spring Security (included transitively but explicit for clarity)
    implementation 'org.springframework.boot:spring-boot-starter-security'

    // Web (for actuator and JWKS endpoint)
    implementation 'org.springframework.boot:spring-boot-starter-web'

    // Actuator for health probes
    implementation 'org.springframework.boot:spring-boot-starter-actuator'

    // JPA + MySQL - auth-service reads user credentials and roles from its
    // own auth_service database (separate from user_service)
    implementation 'org.springframework.boot:spring-boot-starter-data-jpa'
    runtimeOnly 'com.mysql:mysql-connector-j'

    // Lombok
    compileOnly 'org.projectlombok:lombok'
    annotationProcessor 'org.projectlombok:lombok'

    testImplementation 'org.springframework.boot:spring-boot-starter-test'
}

tasks.named('test') {
    useJUnitPlatform()
}
```

---

### File: `auth-service/src/main/resources/application.yml`

**Why:** Configures which port the service runs on, its own database (`auth_service`), and the issuer URI that will appear in every JWT.

```yaml
spring:
  application:
    name: auth-service

  # auth-service has its own database.
  # It stores: registered OAuth2 clients, user credentials (username, password, roles).
  # It does NOT duplicate user profile data (address, phone, etc.) — that stays in user_service.
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/auth_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC}
    username: ${SPRING_DATASOURCE_USERNAME:root}
    password: ${SPRING_DATASOURCE_PASSWORD:root}
    driver-class-name: com.mysql.cj.jdbc.Driver
  jpa:
    hibernate:
      ddl-auto: update     # auto-creates tables on first start; change to 'validate' in prod
    show-sql: true
    properties:
      hibernate:
        dialect: org.hibernate.dialect.MySQLDialect

# The issuer-uri MUST match exactly what every resource server (gateway + services)
# configures as spring.security.oauth2.resourceserver.jwt.issuer-uri
# In K8s: http://auth-service:8090  (internal cluster DNS)
# In local Docker Compose: http://localhost:8090
server:
  port: 8090

management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      show-details: always

logging:
  level:
    com.key: DEBUG
    org.springframework.security: DEBUG   # verbose during development; remove in prod
```

---

### File: `auth-service/src/main/java/com/key/authservice/AuthServiceApplication.java`

**Why:** Standard Spring Boot entry point.

```java
package com.key.authservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AuthServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/config/AuthorizationServerConfig.java`

**Why:** This is the **core** Spring Authorization Server configuration. It does four things:
1. Registers an `OAuth2AuthorizationServerConfigurer` (tells Spring this is an Authorization Server)
2. Registers the OAuth2 client (`ecommerce-client`) — the identity Postman uses when requesting tokens
3. Provides the RSA key pair used to sign JWT tokens
4. Publishes the JWKS endpoint at `/.well-known/jwks.json` so resource servers can fetch the public key

```java
package com.key.authservice.config;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;

@Configuration
public class AuthorizationServerConfig {

    /**
     * Registers the OAuth2 client that Postman (or any frontend) uses.
     *
     * client_id     = ecommerce-client
     * client_secret = secret  (BCrypt-encoded in production; plain for dev only)
     * grant_types   = password (Resource Owner Password — easiest for API testing),
     *                 client_credentials (for service-to-service calls)
     *                 refresh_token (for long sessions)
     *
     * IMPORTANT: Password grant is deprecated in OAuth 2.1 and should not be used
     * in a browser-facing production UI. It is acceptable here because all callers
     * are backend services or Postman. Replace with Authorization Code + PKCE
     * when you add a React/Angular UI.
     */
    @Bean
    public RegisteredClientRepository registeredClientRepository() {
        RegisteredClient ecommerceClient = RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("ecommerce-client")
            .clientSecret("{noop}secret")  // {noop} means no encoding — CHANGE in production
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.PASSWORD)
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .scope(OidcScopes.OPENID)
            .scope("read")
            .scope("write")
            .tokenSettings(TokenSettings.builder()
                .accessTokenTimeToLive(Duration.ofHours(1))
                .refreshTokenTimeToLive(Duration.ofDays(7))
                .build())
            .build();

        return new InMemoryRegisteredClientRepository(ecommerceClient);
        // NOTE: For production, switch to JdbcRegisteredClientRepository
        // so registered clients survive restarts.
    }

    /**
     * Generates an RSA-2048 key pair for signing JWTs.
     *
     * In production: DO NOT generate a new key pair on every startup.
     * Load the private key from a Kubernetes Secret or a Vault secret.
     * If the key changes, all existing tokens become invalid.
     *
     * For now: generated at startup (fine for dev; tokens invalidated on restart).
     */
    @Bean
    public JWKSource<SecurityContext> jwkSource() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        var keyPair = gen.generateKeyPair();

        RSAKey rsaKey = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
            .privateKey((RSAPrivateKey) keyPair.getPrivate())
            .keyID(UUID.randomUUID().toString())
            .build();

        return new ImmutableJWKSet<>(new JWKSet(rsaKey));
    }

    /**
     * Tells SAS what the issuer URL is.
     * This is embedded in every JWT as the "iss" claim.
     * Every resource server must configure the same URL as issuer-uri.
     */
    @Bean
    public AuthorizationServerSettings authorizationServerSettings() {
        return AuthorizationServerSettings.builder()
            .issuer("http://auth-service:8090")  // MUST match K8s service DNS
            .build();
    }
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/config/SecurityConfig.java`

**Why:** Configures HTTP security for the `auth-service` itself. It applies the Authorization Server's default security (`OAuth2AuthorizationServerConfiguration.applyDefaultSecurity`) to the token endpoint, and adds a separate security chain for the rest (login form, health endpoint).

Also configures the **custom token claims** — this is where `roles` from the database are injected into the JWT.

```java
package com.key.authservice.config;

import com.key.authservice.service.UserDetailsServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final UserDetailsServiceImpl userDetailsService;

    public SecurityConfig(UserDetailsServiceImpl userDetailsService) {
        this.userDetailsService = userDetailsService;
    }

    /**
     * Chain 1 (Order 1): Handles OAuth2 Authorization Server endpoints.
     * Paths: /oauth2/token, /oauth2/authorize, /.well-known/jwks.json, etc.
     *
     * applyDefaultSecurity() sets up all SAS endpoint security with defaults.
     * The exceptionHandling redirect to /login only matters for Authorization Code flow
     * (which shows a browser login page). Password grant does not redirect.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        OAuth2AuthorizationServerConfiguration.applyDefaultSecurity(http);
        http.getConfigurer(OAuth2AuthorizationServerConfigurer.class)
            .oidc(oidc -> {}); // enable OIDC support (optional but good practice)
        http.exceptionHandling(ex ->
            ex.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")));
        return http.build();
    }

    /**
     * Chain 2 (Order 2): Handles all other requests including the health endpoint.
     * The /actuator/health path is public. Everything else requires login.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health").permitAll()
                .anyRequest().authenticated()
            )
            .formLogin(form -> {}); // provides /login page for Authorization Code flow
        return http.build();
    }

    /**
     * PasswordEncoder bean.
     * BCrypt is the standard for password hashing.
     * This same bean must be used in user-service when saving passwords.
     * Strength 12 is slightly stronger than default (10) — reasonable for this use case.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Custom JWT token enrichment.
     * After the user authenticates, SAS builds a JWT. This customizer adds
     * extra claims to the JWT before it is signed and returned.
     *
     * Adds:
     *   "roles"    → list of Spring Security authorities, e.g. ["ROLE_CUSTOMER"]
     *   "username" → the authenticated username
     *   "jti"      → unique token ID (UUID) — REQUIRED for Redis JWT blacklist (logout/revocation)
     *
     * These claims are what @PreAuthorize("hasRole('CUSTOMER')") reads in services.
     * Spring Security automatically strips the "ROLE_" prefix when using hasRole().
     *
     * WHY jti is important:
     * JWT tokens are stateless — once issued, they cannot be invalidated without a blacklist.
     * The "jti" (JWT ID) claim is a UUID that uniquely identifies each token.
     * On logout, the jti is stored in Redis with a TTL matching the token's remaining lifetime.
     * The API Gateway checks every request's jti against the Redis blacklist.
     * Without jti, logout is impossible — the token remains valid until it expires.
     */
    @Bean
    public OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer() {
        return context -> {
            if (context.getTokenType().getValue().equals("access_token")) {
                Authentication principal = context.getPrincipal();
                var roles = principal.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList());
                context.getClaims()
                    .claim("roles", roles)
                    .claim("username", principal.getName())
                    .id(java.util.UUID.randomUUID().toString()); // sets the "jti" claim
            }
        };
    }
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/entity/AuthUser.java` (NEW)

**Why:** `auth-service` maintains its own lightweight user table (`auth_users`) in the `auth_service` database. It only stores `username`, `password` (BCrypt), and `roles`. It does **not** store profile data (address, phone, etc.) — that stays in `user_service.users`.

When a new user registers via `POST /api/users`, the application must create a record in **both** databases: profile in `user_service`, credentials in `auth_service`. This can be done by:
- Option A (Simple): `user-service` directly writes to `auth_service` DB (not ideal for isolation)
- Option B (Recommended): `auth-service` exposes an internal `POST /internal/users` endpoint that `user-service` calls via REST/Feign after registration

This document recommends **Option B** for clean separation.

```java
package com.key.authservice.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "auth_users")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The username must match what is stored in user_service.users.username
    @Column(unique = true, nullable = false)
    private String username;

    // BCrypt-encoded password. Never store plain text.
    @Column(nullable = false)
    private String password;

    // Comma-separated roles, e.g. "ROLE_CUSTOMER" or "ROLE_ADMIN,ROLE_SUPPORT"
    // For simplicity. Alternatively, use a @ElementCollection / separate table.
    @Column(nullable = false)
    private String roles;

    // Whether the account is active. Mirrors user_service.users.active.
    @Column(nullable = false)
    private Boolean enabled = true;
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/repository/AuthUserRepository.java` (NEW)

```java
package com.key.authservice.repository;

import com.key.authservice.entity.AuthUser;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AuthUserRepository extends JpaRepository<AuthUser, Long> {
    Optional<AuthUser> findByUsername(String username);
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/service/UserDetailsServiceImpl.java` (NEW)

**Why:** Spring Authorization Server calls this when a user sends their username/password in the token request. It loads the `AuthUser` from the database, builds a `UserDetails` object (with encoded password and roles), and Spring Security validates the credentials.

```java
package com.key.authservice.service;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.repository.AuthUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final AuthUserRepository authUserRepository;

    /**
     * Called by Spring Authorization Server during password grant.
     * Loads AuthUser by username; Spring Security then compares the submitted
     * password against the stored BCrypt hash automatically.
     */
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AuthUser authUser = authUserRepository.findByUsername(username)
            .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));

        // Split comma-separated roles string into GrantedAuthority list
        List<SimpleGrantedAuthority> authorities = Arrays.stream(authUser.getRoles().split(","))
            .map(String::trim)
            .map(SimpleGrantedAuthority::new)
            .collect(Collectors.toList());

        return new User(authUser.getUsername(), authUser.getPassword(), authUser.getEnabled(),
            true, true, true, authorities);
    }
}
```

---

### File: `auth-service/src/main/java/com/key/authservice/controller/InternalUserController.java` (NEW)

**Why:** When a user registers via `POST /api/users` (user-service), user-service calls this endpoint to create the auth credentials. This keeps `auth_service` DB under auth-service's ownership.

```java
package com.key.authservice.controller;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.repository.AuthUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

// This endpoint is INTERNAL ONLY — not routed through the API gateway.
// Accessible only within the Kubernetes cluster at http://auth-service:8090/internal/users
@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final AuthUserRepository authUserRepository;
    private final PasswordEncoder passwordEncoder;

    @PostMapping
    public ResponseEntity<Void> createAuthUser(@RequestBody CreateAuthUserRequest request) {
        if (authUserRepository.findByUsername(request.username()).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        AuthUser user = AuthUser.builder()
            .username(request.username())
            .password(passwordEncoder.encode(request.rawPassword()))
            .roles(request.roles() != null ? request.roles() : "ROLE_CUSTOMER")
            .enabled(true)
            .build();
        authUserRepository.save(user);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    // Java record as a simple request DTO (Java 16+)
    public record CreateAuthUserRequest(String username, String rawPassword, String roles) {}
}
```

---

## 7. Phase 2 — User-Service: Passwords + Roles

### Registration flow after Phase 2

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'sequence': {'diagramMarginX': 40, 'diagramMarginY': 24, 'actorMargin': 90, 'width': 220, 'height': 72, 'messageMargin': 45}}}%%
sequenceDiagram
    participant C as Postman
    participant GW as API Gateway
    participant US as user-service
    participant USDB as user_service DB
    participant Auth as auth-service
    participant ADB as auth_service DB

    C->>GW: POST /api/users\n{username, email, password, firstName, ...}
    GW->>US: forward (no JWT check — public endpoint)
    US->>US: validate: username/email not duplicate
    US->>US: rawPassword = registrationDto.getPassword()
    US->>US: encodedPassword = BCrypt.encode(rawPassword)
    US->>USDB: INSERT users\n(username, email, encodedPassword, roles="ROLE_CUSTOMER", ...)
    US->>Auth: POST /internal/users\n{username, rawPassword, roles="ROLE_CUSTOMER"}
    Auth->>Auth: BCrypt.encode(rawPassword) again\n(independent hash)
    Auth->>ADB: INSERT auth_users\n(username, password=BCrypt hash, roles)
    Auth-->>US: 201 Created
    US-->>C: 201 Created {id, username, email, roles, ...}
```

### File: `user-service/build.gradle`

**Why:** Must add `spring-security-crypto` (for `PasswordEncoder`), `spring-cloud-openfeign` (already there) for calling auth-service.

Add these lines to the `dependencies` block:

```gradle
// BCrypt password encoder (part of Spring Security crypto module)
// Use this to encode passwords before saving and comparing on login
implementation 'org.springframework.security:spring-security-crypto'

// Spring Security web (needed for BCrypt encoder bean in a web context)
// If you only use crypto, spring-security-crypto is enough.
// Adding web here avoids missing class issues:
implementation 'org.springframework.boot:spring-boot-starter-security'
```

**Note:** Adding `spring-boot-starter-security` will auto-enable security on all endpoints of `user-service`. You must add a `SecurityConfig` class (see below) to disable the auto-protection or configure it as a resource server. This is handled in Phase 4.

---

### File: `user-service/src/main/java/com/key/userservice/entity/User.java`

**Why:** The `roles` field is needed so the mapper and DTO can carry roles. After `auth-service` is set up, user-service passes the role at registration time.

Add the following field to the `User` class:

```java
/**
 * Comma-separated roles for this user.
 * Example: "ROLE_CUSTOMER" or "ROLE_ADMIN"
 * Used when creating the auth-service credentials entry.
 * Default is ROLE_CUSTOMER for all new registrations.
 */
@Column(nullable = false)
@Builder.Default
private String roles = "ROLE_CUSTOMER";
```

The `@Builder.Default` annotation is required because Lombok's builder would otherwise default to `null`.

---

### File: `user-service/src/main/java/com/key/userservice/dto/UserDto.java`

**Why:** The DTO must carry the role so the REST response can show the assigned role, and so admin tools can see/update roles.

Add this field at the bottom of `UserDto`:

```java
/**
 * Roles assigned to the user. Example: "ROLE_CUSTOMER".
 * Returned in GET /api/users/{id} for admin use.
 * Not required for PUT (update) — roles are not changed via this DTO.
 */
private String roles;
```

---

### File: `user-service/src/main/java/com/key/userservice/dto/UserRegistrationDto.java`

**Why:** `roles` is an optional field on registration. If not provided, it defaults to `ROLE_CUSTOMER`. Admin-facing tooling could pass `ROLE_ADMIN` here.

Add this field:

```java
/**
 * Optional role override. Defaults to ROLE_CUSTOMER if not provided.
 * Only admin tooling should send ROLE_ADMIN.
 */
private String roles;
```

---

### File: `user-service/src/main/java/com/key/userservice/mapper/UserMapper.java`

**Why:** The mapper converts entities to DTOs and vice versa. Now that `User` has a `roles` field, the mapper must include it.

In `toDto(User user)` — add:
```java
.roles(user.getRoles())
```

In `toEntity(UserRegistrationDto registrationDto)` — add:
```java
.roles(registrationDto.getRoles() != null ? registrationDto.getRoles() : "ROLE_CUSTOMER")
```

In `toEntity(UserDto userDto)` — add:
```java
.roles(userDto.getRoles())
```

---

### File: `user-service/src/main/java/com/key/userservice/service/UserService.java`

**Why:** Two changes required:
1. BCrypt-encode the password before saving.
2. After saving the user, call `auth-service` `/internal/users` to create credentials.

**Change 1:** Add `PasswordEncoder` to the constructor dependencies:

```java
// Add to imports
import org.springframework.security.crypto.password.PasswordEncoder;

// Add field
private final PasswordEncoder passwordEncoder;
```

**Change 2:** In the `createUser` method, change the line:
```java
User user = userMapper.toEntity(registrationDto);
```
to:
```java
UserRegistrationDto encodedDto = UserRegistrationDto.builder()
    // copy all fields
    .username(registrationDto.getUsername())
    .email(registrationDto.getEmail())
    .password(passwordEncoder.encode(registrationDto.getPassword())) // ENCODE HERE
    .firstName(registrationDto.getFirstName())
    .lastName(registrationDto.getLastName())
    .phoneNumber(registrationDto.getPhoneNumber())
    .address(registrationDto.getAddress())
    .city(registrationDto.getCity())
    .state(registrationDto.getState())
    .postalCode(registrationDto.getPostalCode())
    .country(registrationDto.getCountry())
    .roles(registrationDto.getRoles())
    .build();
User user = userMapper.toEntity(encodedDto);
```

**Change 3:** After `userRepository.save(user)`, call auth-service to register credentials. Add Feign client (see next file) and call:

```java
// After: User savedUser = userRepository.save(user);
authServiceClient.createAuthUser(
    new AuthServiceClient.CreateAuthUserRequest(
        savedUser.getUsername(),
        registrationDto.getPassword(),   // raw password — auth-service will encode again
        savedUser.getRoles()
    )
);
```

Wait — the password has already been BCrypt-encoded at this point. **Do not** send the encoded password to auth-service. Auth-service will encode again and produce double-hashing. You have two clean options:
- **Option A (Simple):** Do NOT encode in user-service; let auth-service do the encoding. User-service saves the plain password to its DB (not ideal — the `user_service.users.password` column is not used for login anyway).
- **Option B (Clean):** Save encoded password in user-service. Send the **raw** password to auth-service before encoding. This requires keeping the raw password in a local variable before encoding.

**Recommendation: Option B.** Keep the raw password in a variable, encode for user-service DB, send raw to auth-service:

```java
String rawPassword = registrationDto.getPassword();
String encodedPassword = passwordEncoder.encode(rawPassword);

User user = userMapper.toEntity(registrationDto);
user.setPassword(encodedPassword);  // store encoded in user_service DB
User savedUser = userRepository.save(user);

// Create auth credentials — auth-service encodes independently
authServiceClient.createAuthUser(
    new AuthServiceClient.CreateAuthUserRequest(
        savedUser.getUsername(),
        rawPassword,         // raw — auth-service will BCrypt this
        savedUser.getRoles()
    )
);
```

---

### File: `user-service/src/main/java/com/key/userservice/client/AuthServiceClient.java` (NEW)

**Why:** `user-service` needs to call `auth-service` after registration. OpenFeign is already in `build.gradle`.

```java
package com.key.userservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

// url points to auth-service in K8s. Falls back to localhost for local dev.
@FeignClient(name = "auth-service", url = "${auth.service.url:http://auth-service:8090}")
public interface AuthServiceClient {

    @PostMapping("/internal/users")
    ResponseEntity<Void> createAuthUser(@RequestBody CreateAuthUserRequest request);

    record CreateAuthUserRequest(String username, String rawPassword, String roles) {}
}
```

**Also add to `user-service/src/main/resources/application.yml`:**

```yaml
auth:
  service:
    url: ${AUTH_SERVICE_URL:http://auth-service:8090}
```

**Also add to `user-service` main class:** `@EnableFeignClients` annotation (it may already be there — check `UserServiceApplication.java`). If not:

```java
@SpringBootApplication
@EnableFeignClients
public class UserServiceApplication { ... }
```

---

### File: `user-service/src/main/java/com/key/userservice/config/SecurityConfig.java` (NEW)

**Why:** Adding `spring-boot-starter-security` auto-enables HTTP Basic on all endpoints. This must be disabled so user-service keeps working as a Resource Server (Phase 4 adds the JWT resource server config). For now in Phase 2, a minimal config that disables the auto-protection allows the service to boot.

```java
package com.key.userservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Phase 2: Temporarily permit all requests so existing E2E tests keep passing.
     * Phase 4 will replace this with a proper JWT resource server chain.
     * Leave a clear comment so the Phase 4 developer knows what to change.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // TODO Phase 4: Replace with JWT resource server configuration
        http.csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /**
     * BCryptPasswordEncoder bean.
     * Used in UserService to hash passwords before storing.
     * Strength 12 means 2^12 iterations — stronger than default 10.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
```

---

## 8. Phase 3 — API Gateway: Resource Server + Route Rules

### Gateway JWT validation flow

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TD
    A[Request arrives at API Gateway :8080] --> B{Is path PUBLIC?\n/oauth2/**, POST /api/users,\n/actuator/health, /fallback/**}
    B -- Yes --> C[Permit — forward to service\nno token required]
    B -- No --> D{Authorization header\npresent?}
    D -- No --> E[Return 401 Unauthorized\nmissing token]
    D -- Yes --> F{JWT signature valid?\nVerify against JWKS\ncached from auth-service}
    F -- Invalid --> G[Return 401 Unauthorized\nbad signature]
    F -- Valid --> H{JWT expired?\nCheck exp claim}
    H -- Expired --> I[Return 401 Unauthorized\ntoken expired]
    H -- Not expired --> J[Extract sub = userId\nExtract roles claim]
    J --> K[Add headers to request:\nX-User-Id: sub\nX-User-Roles: roles]
    K --> L[Forward to downstream service\nwith Authorization + X-User headers]
    L --> M[Service validates JWT\nas Resource Server]
    M --> N{@PreAuthorize\nrole check passes?}
    N -- No --> O[Return 403 Forbidden]
    N -- Yes --> P[Execute business logic\nReturn response to client]
```

### File: `api-gateway/build.gradle`

**Why:** Add `spring-boot-starter-oauth2-resource-server` so the gateway can validate JWTs. The gateway uses **WebFlux** (reactive), so the resource server dependency must also work with reactive (it does — the same starter works for both MVC and WebFlux).

Add to `dependencies`:

```gradle
// OAuth2 Resource Server — validates JWT on every incoming request.
// For WebFlux (reactive) gateways this same starter is correct.
// Spring Security auto-configures the JWT decoder from issuer-uri.
implementation 'org.springframework.boot:spring-boot-starter-oauth2-resource-server'
```

---

### File: `api-gateway/src/main/resources/application.yml`

**Two changes needed:**

#### Change 1 — Add OAuth2 resource server configuration (validate JWTs)

Add under `spring:`:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          # This URL must match the "iss" claim in every JWT.
          # The gateway fetches the JWKS (public key) from {issuer-uri}/.well-known/jwks.json
          # and uses it to verify token signatures without calling auth-service per request.
          issuer-uri: http://auth-service:8090
```

#### Change 2 — Add route for auth-service token endpoint

Add a new route entry inside `spring.cloud.gateway.routes`:

```yaml
- id: auth-service
  uri: http://auth-service:8090
  predicates:
    - Path=/oauth2/**, /login
  # No CircuitBreaker on auth-service route —
  # if auth-service is down, authentication cannot work at all,
  # so a fallback would be misleading.
  filters: []
```

---

### File: `api-gateway/src/main/java/com/key/gateway/config/SecurityConfig.java` (NEW)

**Why:** The gateway must know which paths are public (no token required) and which require a valid JWT. This `SecurityFilterChain` bean does that.

The gateway is **WebFlux**, so the security config extends `ServerHttpSecurity`, not `HttpSecurity`.

```java
package com.key.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /**
     * Gateway security filter chain.
     *
     * PUBLIC paths (no token needed):
     *  - /oauth2/**           → token endpoint on auth-service (proxied through gateway)
     *  - /login               → authorization code flow login page (future)
     *  - /api/users (POST)    → user registration — must be public or new users can never register
     *  - /api/inventory/products (GET) → product catalog browsing (public per access matrix)
     *  - /actuator/health     → K8s probes
     *  - /fallback/**         → circuit breaker fallback responses
     *
     * AUTHENTICATED paths: everything else requires a valid, non-expired JWT.
     *
     * The gateway does NOT check roles — that is done inside each downstream service
     * using @PreAuthorize. The gateway's job is:
     *  1. Reject tokens that are expired or have wrong signature (401).
     *  2. Pass valid tokens to downstream via the Authorization header.
     *
     * The gateway also adds X-User-Id and X-User-Roles headers so services
     * can read them without decoding the JWT themselves (optional, documented below).
     */
    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
            .csrf(csrf -> csrf.disable())  // APIs use JWT, not cookies — CSRF not applicable
            .authorizeExchange(exchanges -> exchanges
                .pathMatchers("/oauth2/**", "/login").permitAll()
                .pathMatchers("POST", "/api/users").permitAll()   // registration
                .pathMatchers("GET", "/api/inventory/products", "/api/inventory/products/**").permitAll()
                .pathMatchers("/actuator/health").permitAll()
                .pathMatchers("/fallback/**").permitAll()
                .anyExchange().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> {})  // issuer-uri is configured in application.yml above
            )
            .build();
    }
}
```

---

### File: `api-gateway/src/main/java/com/key/gateway/filter/AuthHeaderPropagationFilter.java` (NEW)

**Why:** After the gateway validates the JWT, downstream services receive the `Authorization: Bearer <token>` header. This is sufficient for resource servers to validate. However, it can be useful to also extract `userId` and `roles` from the JWT and forward them as simple HTTP headers (`X-User-Id`, `X-User-Roles`). This is optional but helpful for services that want to do ownership checks without parsing the JWT.

```java
package com.key.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Propagates JWT claims as simple HTTP headers to downstream services.
 *
 * After the gateway validates the JWT, this filter adds:
 *   X-User-Id    → the JWT "sub" claim (user's numeric ID as string)
 *   X-User-Roles → comma-separated roles, e.g. "ROLE_CUSTOMER"
 *
 * Downstream services can read these headers instead of parsing the JWT themselves.
 * Note: downstream services MUST also validate the JWT — do not trust headers alone,
 * because a client could forge headers if they bypass the gateway.
 */
@Slf4j
@Component
public class AuthHeaderPropagationFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return ReactiveSecurityContextHolder.getContext()
            .flatMap(ctx -> {
                var auth = ctx.getAuthentication();
                if (auth instanceof JwtAuthenticationToken jwtAuth) {
                    Jwt jwt = jwtAuth.getToken();
                    String userId = jwt.getSubject();
                    List<String> roles = jwt.getClaimAsStringList("roles");
                    String rolesHeader = roles != null ? String.join(",", roles) : "";

                    ServerWebExchange mutated = exchange.mutate()
                        .request(r -> r
                            .header("X-User-Id", userId)
                            .header("X-User-Roles", rolesHeader)
                        )
                        .build();
                    return chain.filter(mutated);
                }
                return chain.filter(exchange);
            })
            .switchIfEmpty(chain.filter(exchange));  // unauthenticated requests pass through (public paths)
    }

    @Override
    public int getOrder() {
        return -90;  // Run after security filter (negative = high priority) but before routing
    }
}
```

---

## 9. Phase 4 — Business Services: Resource Server + `@PreAuthorize`

This phase must be applied to all 7 services: **user-service**, **cart-service**, **order-service**, **payment-service**, **invoice-service**, **inventory-service**, **delivery-service**.

The changes are the same pattern in every service. This section uses `user-service` and `cart-service` as detailed examples, then provides the rule for all others.

### How @PreAuthorize evaluates a request

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TD
    A[Request reaches service controller method] --> B[Spring Security: JWT present?\nResource Server validated token]
    B -- No valid JWT --> C[401 Unauthorized]
    B -- Valid JWT --> D[Spring reads roles claim\nfrom JWT e.g. ROLE_CUSTOMER]
    D --> E{Evaluate @PreAuthorize\nexpression}
    E --> F{"hasRole('ADMIN')?\nCheck if ROLE_ADMIN in token"}
    F -- Yes --> Z[Allow — execute method]
    F -- No --> G{"hasRole('CUSTOMER')?\nCheck if ROLE_CUSTOMER in token"}
    G -- No --> H[403 Forbidden]
    G -- Yes --> I{Ownership check needed?\ne.g. #userId == authentication.name}
    I -- No ownership rule --> Z
    I -- Yes --> J{Does path variable\nmatch JWT sub?}
    J -- Match --> Z
    J -- No match --> H
```

### Security config applied to every service (same pattern)

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart LR
    subgraph EachService["Each of 7 business services"]
        SC["SecurityConfig.java\n@EnableMethodSecurity\n@EnableWebSecurity"]
        SFC["SecurityFilterChain bean\n• CSRF disabled\n• Sessions: STATELESS\n• /actuator/health: permit\n• all else: authenticated\n• oauth2ResourceServer(jwt)"]
        CTRL["Controller methods\n@PreAuthorize(expression)"]
        SC --> SFC
        SFC -- validates JWT --> CTRL
    end

    AUT["auth-service :8090\n/.well-known/jwks.json\n(public key)"]
    YML["application.yml\nspring.security.oauth2\n.resourceserver.jwt\n.issuer-uri:\nhttp://auth-service:8090"]

    YML -- on startup fetches JWKS --> AUT
    YML --> SFC
```

---

### Sub-section A: Changes to ALL 7 service `build.gradle` files

**Which files:**
- `user-service/build.gradle`
- `cart-service/build.gradle`
- `order-service/build.gradle`
- `payment-service/build.gradle`
- `invoice-service/build.gradle`
- `inventory-service/build.gradle`
- `delivery-service/build.gradle`

**Add to `dependencies` in each:**

```gradle
// OAuth2 Resource Server — validates the JWT on every request.
// The JWT was issued by auth-service and signed with RSA.
// This dependency adds a JwtDecoder that fetches the JWKS from auth-service
// automatically using the issuer-uri configured in application.yml.
implementation 'org.springframework.boot:spring-boot-starter-oauth2-resource-server'

// Spring Security method security for @PreAuthorize support
// If spring-boot-starter-security is already added (from Phase 2 for user-service),
// this is NOT needed separately — it is transitively included.
// For other services: add spring-boot-starter-security as well.
implementation 'org.springframework.boot:spring-boot-starter-security'
```

---

### Sub-section B: Add `spring.security.oauth2.resourceserver.jwt.issuer-uri` to ALL 7 `application.yml` files

**Which files:**
- `user-service/src/main/resources/application.yml`
- `cart-service/src/main/resources/application.yml`
- `order-service/src/main/resources/application.yml`
- `payment-service/src/main/resources/application.yml`
- `invoice-service/src/main/resources/application.yml`
- `inventory-service/src/main/resources/application.yml`
- `delivery-service/src/main/resources/application.yml`

**Add under `spring:` in each:**

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          # Must match exactly the "iss" claim in JWTs issued by auth-service.
          # The service uses this URL to fetch the public key (JWKS) at startup
          # and validates every incoming JWT against it.
          # In K8s: http://auth-service:8090
          # For local dev: http://localhost:8090
          issuer-uri: ${AUTH_SERVICE_ISSUER_URI:http://auth-service:8090}
```

---

### Sub-section C: Add `SecurityConfig.java` to each service

Create this class in each service's `config` package. The structure is the same; only the `@PreAuthorize` rules on controllers differ.

**Generic `SecurityConfig.java` pattern (same for all services):**

```java
package com.key.<servicename>.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity  // Required for @PreAuthorize to work on controller methods
public class SecurityConfig {

    /**
     * Configures this service as an OAuth2 Resource Server.
     *
     * All requests must carry a valid JWT issued by auth-service.
     * The JWT is validated against the JWKS endpoint (auto-fetched from issuer-uri).
     *
     * Sessions are disabled — JWTs are stateless. Each request carries its own token.
     *
     * Actuator health endpoint is permitted without a token so K8s probes work.
     *
     * Fine-grained access control (which role can access which endpoint)
     * is done at the controller method level using @PreAuthorize annotations.
     * This filter chain only enforces "must have a valid JWT" as a minimum.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> {})  // issuer-uri provided in application.yml
            );
        return http.build();
    }
}
```

**Package names per service:**

| Service | Package |
|---------|---------|
| user-service | `com.key.userservice.config.SecurityConfig` |
| cart-service | `com.key.cartservice.config.SecurityConfig` |
| order-service | `com.key.orderservice.config.SecurityConfig` |
| payment-service | `com.key.paymentservice.config.SecurityConfig` |
| invoice-service | `com.key.invoiceservice.config.SecurityConfig` |
| inventory-service | `com.key.inventoryservice.config.SecurityConfig` |
| delivery-service | `com.key.deliveryservice.config.SecurityConfig` |

---

### Sub-section D: Add `@PreAuthorize` to each controller

`@PreAuthorize` is a Spring Security annotation that checks a condition against the authenticated principal **before** the method executes. Common expressions:

| Expression | Meaning |
|-----------|---------|
| `hasRole('CUSTOMER')` | Token has `ROLE_CUSTOMER` (Spring strips the `ROLE_` prefix in `hasRole`) |
| `hasAnyRole('CUSTOMER','ADMIN')` | Token has either role |
| `hasRole('ADMIN')` | Token has `ROLE_ADMIN` only |
| `#id == authentication.name` | Path variable `id` must equal the JWT `sub` (user id) |
| `#userId.toString() == authentication.name` | `userId` path var must equal JWT `sub` |

**How to read JWT `sub` as `authentication.name`:** Spring sets `Authentication.name` = JWT `sub` claim. The JWT `sub` is the user's numeric ID (string form of `users.id`). So `authentication.name` = `"5"` when `sub = "5"`.

---

#### `user-service/src/main/java/com/key/userservice/controller/UserController.java`

Add imports at the top:
```java
import org.springframework.security.access.prepost.PreAuthorize;
```

Add `@PreAuthorize` to each method:

```java
@PostMapping
// Public — no @PreAuthorize needed (registration is open)
public CompletableFuture<ResponseEntity<UserDto>> createUser(...) { ... }

@GetMapping("/{id}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #id.toString() == authentication.name")
// CUSTOMER can only fetch their own profile.
// ADMIN and SUPPORT can fetch any profile.
public CompletableFuture<ResponseEntity<UserDto>> getUserById(@PathVariable Long id) { ... }

@GetMapping("/username/{username}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #username == authentication.principal.claims['username']")
public CompletableFuture<ResponseEntity<UserDto>> getUserByUsername(@PathVariable String username) { ... }

@GetMapping
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
// Only admins and support can list all users.
public CompletableFuture<ResponseEntity<List<UserDto>>> getAllUsers() { ... }

@PutMapping("/{id}")
@PreAuthorize("hasRole('ADMIN') or #id.toString() == authentication.name")
// CUSTOMER can only update their own profile.
public CompletableFuture<ResponseEntity<UserDto>> updateUser(@PathVariable Long id, ...) { ... }

@DeleteMapping("/{id}")
@PreAuthorize("hasRole('ADMIN')")
// Only ADMIN can delete users.
public CompletableFuture<ResponseEntity<Void>> deleteUser(@PathVariable Long id) { ... }
```

---

#### `cart-service/src/main/java/com/key/cartservice/controller/CartController.java`

Add import: `import org.springframework.security.access.prepost.PreAuthorize;`

```java
@GetMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
// CUSTOMER can only see their own cart.
public CompletableFuture<ResponseEntity<CartDto>> getCartByUserId(@PathVariable Long userId) { ... }

@PostMapping("/user/{userId}/items")
@PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
// CUSTOMER can only add to their own cart.
public CompletableFuture<ResponseEntity<CartDto>> addItemToCart(@PathVariable Long userId, ...) { ... }

@PutMapping("/user/{userId}/items/{productId}")
@PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<CartDto>> updateCartItem(@PathVariable Long userId, ...) { ... }

@DeleteMapping("/user/{userId}/items/{productId}")
@PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<CartDto>> removeItemFromCart(@PathVariable Long userId, ...) { ... }

@DeleteMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<CartDto>> clearCart(@PathVariable Long userId) { ... }
```

---

#### `order-service/src/main/java/com/key/orderservice/controller/OrderController.java`

Add import: `import org.springframework.security.access.prepost.PreAuthorize;`

```java
@PostMapping
@PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
// Any authenticated customer can create an order.
// The userId in the body must be validated against authentication.name in the service layer.
public CompletableFuture<ResponseEntity<OrderDto>> createOrder(...) { ... }

@GetMapping("/{id}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT') or hasRole('CUSTOMER')")
// Customer ownership check: must also verify in service layer that order.userId == authenticated userId.
// Controllers can only use path variables for @PreAuthorize. orderId maps to a different userId,
// so ownership is checked in the service using authentication injection.
public CompletableFuture<ResponseEntity<OrderDto>> getOrderById(@PathVariable Long id) { ... }

@GetMapping("/number/{orderNumber}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<OrderDto>> getOrderByOrderNumber(...) { ... }

@GetMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<List<OrderDto>>> getOrdersByUserId(@PathVariable Long userId) { ... }

@PutMapping("/{id}/status")
@PreAuthorize("hasRole('ADMIN')")
// Only admin can change order status (CONFIRMED, SHIPPED, etc.).
public CompletableFuture<ResponseEntity<OrderDto>> updateOrderStatus(...) { ... }

@PostMapping("/{id}/cancel")
@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
// Customer ownership check in service layer.
public CompletableFuture<ResponseEntity<OrderDto>> cancelOrder(...) { ... }
```

---

#### `payment-service/src/main/java/com/key/paymentservice/controller/PaymentController.java`

```java
@PostMapping
@PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
public CompletableFuture<ResponseEntity<PaymentDto>> createPayment(...) { ... }

@GetMapping("/{id}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
// Service layer checks ownership for CUSTOMER.
public CompletableFuture<ResponseEntity<PaymentDto>> getPaymentById(...) { ... }

@GetMapping("/transaction/{transactionId}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<PaymentDto>> getPaymentByTransactionId(...) { ... }

@GetMapping("/order/{orderId}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<List<PaymentDto>>> getPaymentsByOrderId(...) { ... }

@GetMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<List<PaymentDto>>> getPaymentsByUserId(@PathVariable Long userId) { ... }

@PostMapping("/{id}/refund")
@PreAuthorize("hasRole('ADMIN')")
// Only ADMIN can issue refunds.
public CompletableFuture<ResponseEntity<PaymentDto>> refundPayment(...) { ... }
```

---

#### `invoice-service/src/main/java/com/key/invoiceservice/controller/InvoiceController.java`

```java
@PostMapping
@PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
public CompletableFuture<ResponseEntity<InvoiceDto>> createInvoice(...) { ... }

@GetMapping("/{id}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<InvoiceDto>> getInvoiceById(...) { ... }

@GetMapping("/number/{invoiceNumber}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<InvoiceDto>> getInvoiceByInvoiceNumber(...) { ... }

@GetMapping("/order/{orderId}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<List<InvoiceDto>>> getInvoicesByOrderId(...) { ... }

@GetMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<List<InvoiceDto>>> getInvoicesByUserId(@PathVariable Long userId) { ... }

@PostMapping("/{id}/issue")
@PreAuthorize("hasRole('ADMIN')")
public CompletableFuture<ResponseEntity<InvoiceDto>> issueInvoice(...) { ... }

@PostMapping("/{id}/pay")
@PreAuthorize("hasRole('ADMIN')")
public CompletableFuture<ResponseEntity<InvoiceDto>> markAsPaid(...) { ... }
```

---

#### `inventory-service/src/main/java/com/key/inventoryservice/controller/InventoryController.java`

```java
@PostMapping("/products")
@PreAuthorize("hasRole('ADMIN')")
// Only ADMIN creates products in the catalog.
public CompletableFuture<ResponseEntity<ProductDto>> createProduct(...) { ... }

@GetMapping("/products/{id}")
// Public — no @PreAuthorize needed. Product catalog is browsable without login.
// NOTE: If you decide catalog should require login, add @PreAuthorize("isAuthenticated()")
public CompletableFuture<ResponseEntity<ProductDto>> getProductById(...) { ... }

@GetMapping("/products/sku/{sku}")
// Public
public CompletableFuture<ResponseEntity<ProductDto>> getProductBySku(...) { ... }

@GetMapping("/products")
// Public
public CompletableFuture<ResponseEntity<List<ProductDto>>> getAllProducts() { ... }

@PostMapping("/stock")
@PreAuthorize("hasRole('ADMIN')")
public CompletableFuture<ResponseEntity<ProductDto>> updateStock(...) { ... }

@PostMapping("/stock/{productId}/reserve")
@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
// CUSTOMER is allowed because order-service calls this via Feign using the user's forwarded JWT.
// When a CUSTOMER places an order, order-service forwards their Bearer token to inventory-service.
// See section 9b — Service-to-Service Authentication for full explanation.
public CompletableFuture<ResponseEntity<ProductDto>> reserveStock(...) { ... }
```

---

#### `delivery-service/src/main/java/com/key/deliveryservice/controller/DeliveryController.java`

```java
@PostMapping
@PreAuthorize("hasRole('ADMIN')")
// Admin creates deliveries (this is a backend/logistics operation).
public CompletableFuture<ResponseEntity<DeliveryDto>> createDelivery(...) { ... }

@GetMapping("/{id}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<DeliveryDto>> getDeliveryById(...) { ... }

@GetMapping("/tracking/{trackingNumber}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<DeliveryDto>> getDeliveryByTrackingNumber(...) { ... }

@GetMapping("/order/{orderId}")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'CUSTOMER')")
public CompletableFuture<ResponseEntity<List<DeliveryDto>>> getDeliveriesByOrderId(...) { ... }

@GetMapping("/user/{userId}")
@PreAuthorize("hasRole('ADMIN') or hasRole('SUPPORT') or #userId.toString() == authentication.name")
public CompletableFuture<ResponseEntity<List<DeliveryDto>>> getDeliveriesByUserId(@PathVariable Long userId) { ... }

@PutMapping("/{id}/status")
@PreAuthorize("hasRole('ADMIN')")
public CompletableFuture<ResponseEntity<DeliveryDto>> updateDeliveryStatus(...) { ... }
```

---

## 9b. Service-to-Service Authentication (Feign Clients + JWT)

> **This section is required because `REAL_ECOMMERCE_ARCHITECTURE.md` adds Feign clients between services.**
> Once JWT validation is enabled on every service (Phase 4), internal Feign calls will also receive
> `401 Unauthorized` unless they carry a valid JWT token.

### Which Feign calls are affected

| Caller | Called service | Feign call purpose |
|--------|---------------|-------------------|
| `user-service` | `auth-service` | Register credentials after user creation (already documented in Phase 2) |
| `cart-service` | `inventory-service` | Check product exists + is in stock before adding to cart |
| `order-service` | `user-service` | Verify user exists and is active before creating order |
| `order-service` | `inventory-service` | Check stock availability for all items before creating order |

### Two approaches for service-to-service JWT

#### Approach A — Forward the user's JWT (simpler, recommended for this project)

When a user calls `POST /api/orders`, the gateway forwards the user's JWT to `order-service`.
`order-service` then forwards the **same JWT** when calling `user-service` and `inventory-service` via Feign.

The downstream services see a valid CUSTOMER or ADMIN token and allow the call through their
`@PreAuthorize` rules (CUSTOMER can read user info, CUSTOMER can read inventory).

**How to implement — Feign `RequestInterceptor`:**

Create this config class in `order-service` and `cart-service`:

**File:** `order-service/src/main/java/com/key/orderservice/config/FeignSecurityConfig.java`
```java
package com.key.orderservice.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration
public class FeignSecurityConfig {

    /**
     * Propagates the incoming Authorization: Bearer <JWT> header to all outgoing Feign calls.
     * When order-service receives a request with a JWT, this interceptor ensures
     * that any Feign call (e.g. to inventory-service) also carries the same JWT.
     * The downstream service validates the JWT normally — no special service account needed.
     */
    @Bean
    public RequestInterceptor bearerTokenPropagationInterceptor() {
        return requestTemplate -> {
            var attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes servletAttrs) {
                String authHeader = servletAttrs.getRequest().getHeader("Authorization");
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    requestTemplate.header("Authorization", authHeader);
                }
            }
        };
    }
}
```

**Same file must be created in `cart-service`:**
`cart-service/src/main/java/com/key/cartservice/config/FeignSecurityConfig.java`
(identical content, different package name)

#### Approach B — Service account token via `client_credentials` (more secure, optional)

The calling service obtains its own JWT using `client_credentials` grant from `auth-service`.
This represents the service itself (not the user) and can carry a `ROLE_SERVICE` role.

This is more complex (requires token caching, expiry management) and is not needed for this
project in the current phase. Approach A is sufficient and is the recommended starting point.

### `@PreAuthorize` on internal-only endpoints

Some endpoints like `POST /api/inventory/stock/{id}/reserve` are called by Feign from `order-service`.
The current plan marks them `@PreAuthorize("hasRole('ADMIN')")`.

**With Approach A (forward user JWT):** The user's CUSTOMER token does not have ADMIN role,
so this call will fail with 403. Two options:

1. Change `reserveStock` to `@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")` — allows customers
   to trigger reserve indirectly via order placement.
2. Use Approach B (service account with ADMIN role for internal calls).

**Recommended for this project:** Use option 1 — change `reserveStock` and `createDelivery`
`@PreAuthorize` to include CUSTOMER role for Feign-triggered paths:

```java
// inventory-service — reserveStock endpoint
@PostMapping("/stock/{productId}/reserve")
@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")  // CUSTOMER triggers via order-service Feign
public CompletableFuture<ResponseEntity<ProductDto>> reserveStock(...) { ... }
```

### Kafka consumer security — no JWT needed

When Kafka consumers (e.g., `payment-service` consuming `order-events`) call service methods
internally **within the same JVM process**, they bypass Spring Security's HTTP filter chain entirely.

```
Kafka event arrives → @KafkaListener method → calls paymentService.createPayment() directly
                                                ↑ This is a Java method call, NOT an HTTP call
                                                ↑ Spring Security filters do NOT apply here
```

This means:
- No JWT is needed for internal Kafka consumer → service method calls.
- `@PreAuthorize` on controller methods is NOT triggered (Kafka bypasses the controller).
- The service method itself has no security restriction — Kafka can call it freely.

**Important:** If you want to secure the service layer too (not just controllers), add
`@PreAuthorize` at the **service method** level and use Spring's method security. For most
cases, controller-level `@PreAuthorize` is sufficient since Kafka does not go through the controller.

### notification-service — no JWT required ✅ Implemented

`notification-service` is deployed (Docker Compose; K8s optional). It is a **Kafka-consumer-only** service with no business REST API exposed. It listens to user, order, payment, invoice, delivery, and inventory events and logs email/SMS side effects (Mailpit in dev).

Since no protected HTTP endpoints are exposed, JWT validation is not required on this service. Only `/actuator/health` (and metrics) are exposed for probes.

---

## 10. Phase 5 — Kubernetes: New Deployment, Secrets, ConfigMap, DB Init

### Kubernetes topology after Phase 5

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'flowchart': {'htmlLabels': true, 'nodeSpacing': 55, 'rankSpacing': 55}}}%%
flowchart TB
    subgraph NS["Kubernetes — namespace: e-commerce"]
        CM["ConfigMap: app-config\n+ AUTH_SERVICE_ISSUER_URI\n+ AUTH_SERVICE_URL\n+ ZIPKIN_ENDPOINT"]
        SEC["Secret: db-secret\n+ mysql-username\n+ mysql-password"]
        ASEC["Secret: auth-secret\n+ oauth-client-secret\n+ admin-password"]

        subgraph Infra["Infrastructure Pods"]
            MySQL[("mysql :3306\n8 databases\nincl. auth_service NEW")]
            Redis["redis :6379"]
            Kafka["kafka :9092"]
        end

        subgraph App["Application Pods"]
            AuthSvc["auth-service :8090 NEW\nimage: auth-service:1.0.0\nDB: auth_service"]
            GW["api-gateway :8080\nimage: api-gateway:1.0.4\nResource Server"]
            US["user-service :8081\nimage: user-service:1.0.0\nResource Server"]
            CS["cart-service :8082\nResource Server"]
            OS["order-service :8083\nResource Server"]
            PS["payment-service :8084\nResource Server"]
            IS["invoice-service :8085\nResource Server"]
            INV["inventory-service :8086\nResource Server"]
            DS["delivery-service :8087\nResource Server"]
        end

        CM --> AuthSvc
        CM --> GW
        CM --> US
        SEC --> AuthSvc
        ASEC --> AuthSvc
        AuthSvc --> MySQL
        GW --> AuthSvc
        US --> MySQL
        US --> AuthSvc
    end
```

### File: `k8s/mysql-init-configmap.yaml`

**Why:** `auth-service` has its own database `auth_service`. This DB must be created when MySQL starts.

**Add this line inside `01-init-databases.sql`:**

```sql
CREATE DATABASE IF NOT EXISTS auth_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

Full updated SQL section:
```sql
CREATE DATABASE IF NOT EXISTS user_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS cart_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS order_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS payment_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS invoice_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS inventory_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS delivery_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS auth_service CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;   ← ADD THIS
```

---

### File: `k8s/secret.yaml`

**Why:** The `auth-service` JWT signing key should not be hardcoded. In production it is loaded from a Secret. For the development phase (RSA key generated at startup), no key secret is needed yet. However, a client secret and admin credentials should be in Secrets.

Add a new section (or a new secret resource):

```yaml
---
apiVersion: v1
kind: Secret
metadata:
  name: auth-secret
  namespace: e-commerce
type: Opaque
data:
  # Base64 of "secret" (client_secret for ecommerce-client)
  # echo -n "secret" | base64  →  c2VjcmV0
  oauth-client-secret: c2VjcmV0

  # Base64 of initial admin password: "admin123"
  # echo -n "admin123" | base64  →  YWRtaW4xMjM=
  admin-password: YWRtaW4xMjM=
```

---

### File: `k8s/configmap.yaml`

**Why:** All 7 business services need to know the auth-service issuer URI. Add it as a shared config value.

Add to `data`:

```yaml
data:
  SPRING_KAFKA_BOOTSTRAP_SERVERS: "kafka:9092"
  SPRING_REDIS_HOST: "redis"
  SPRING_REDIS_PORT: "6379"
  SPRING_DATA_REDIS_HOST: "redis"
  SPRING_DATA_REDIS_PORT: "6379"
  AUTH_SERVICE_ISSUER_URI: "http://auth-service:8090"   ← ADD THIS
  AUTH_SERVICE_URL: "http://auth-service:8090"           ← ADD THIS (for user-service Feign client)
```

---

### File: `k8s/auth-service-deployment.yaml` (NEW)

**Why:** Creates the Kubernetes Deployment and Service for `auth-service`.

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: auth-service
  namespace: e-commerce
  labels:
    app: auth-service
spec:
  replicas: 1
  selector:
    matchLabels:
      app: auth-service
  template:
    metadata:
      labels:
        app: auth-service
    spec:
      containers:
        - name: auth-service
          image: auth-service:1.0.0   # Build this image same way as other services
          imagePullPolicy: Never       # Minikube: use locally built image
          ports:
            - containerPort: 8090
          env:
            - name: SPRING_DATASOURCE_URL
              value: "jdbc:mysql://mysql:3306/auth_service?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
            - name: SPRING_DATASOURCE_USERNAME
              valueFrom:
                secretKeyRef:
                  name: db-secret
                  key: mysql-username
            - name: SPRING_DATASOURCE_PASSWORD
              valueFrom:
                secretKeyRef:
                  name: db-secret
                  key: mysql-password
          envFrom:
            - configMapRef:
                name: app-config
          livenessProbe:
            httpGet:
              path: /actuator/health
              port: 8090
            initialDelaySeconds: 60    # SAS needs time to generate RSA key and init
            periodSeconds: 30
          readinessProbe:
            httpGet:
              path: /actuator/health
              port: 8090
            initialDelaySeconds: 60
            periodSeconds: 10
          resources:
            requests:
              memory: "384Mi"
              cpu: "200m"
            limits:
              memory: "512Mi"
              cpu: "500m"
---
apiVersion: v1
kind: Service
metadata:
  name: auth-service
  namespace: e-commerce
spec:
  selector:
    app: auth-service
  ports:
    - protocol: TCP
      port: 8090
      targetPort: 8090
  type: ClusterIP    # Internal only — not accessible outside the cluster
```

---

### Existing 7 business service deployment YAMLs

**Which files:**
- `k8s/user-service-deployment.yaml`
- `k8s/cart-service-deployment.yaml`
- `k8s/order-service-deployment.yaml`
- `k8s/payment-service-deployment.yaml`
- `k8s/invoice-service-deployment.yaml`
- `k8s/inventory-service-deployment.yaml`
- `k8s/delivery-service-deployment.yaml`

**Why:** Each service needs the `AUTH_SERVICE_ISSUER_URI` environment variable so the JWT decoder knows where to fetch the JWKS public key at startup.

**Add to the `env` section of each (or rely on `envFrom: configMapRef: app-config` which already includes it):**

Since `app-config` is already referenced via `envFrom` in all deployments, and we added `AUTH_SERVICE_ISSUER_URI` to `configmap.yaml`, no manual change per deployment is required **if** all deployments already have:

```yaml
envFrom:
  - configMapRef:
      name: app-config
```

**Check each deployment YAML** — if any service does NOT have `envFrom` pointing to `app-config`, add it explicitly.

---

### File: `k8s/api-gateway-deployment.yaml`

**Why:** The gateway also needs the auth-service issuer URI. Verify it is covered by `envFrom: app-config`. If not, add:

```yaml
env:
  - name: AUTH_SERVICE_ISSUER_URI
    value: "http://auth-service:8090"
```

**Also update the image tag** after building a new version (same procedure as before with `minikube image load`):

```yaml
image: api-gateway:1.0.4   # increment after adding SecurityConfig
```

---

## 11. Phase 6 — Postman / E2E Collection Updates

### Updated E2E call sequence with security

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '24px', 'actorFontSize': '24px', 'noteFontSize': '22px', 'messageFontSize': '22px'}, 'sequence': {'diagramMarginX': 40, 'diagramMarginY': 24, 'actorMargin': 90, 'width': 220, 'height': 72, 'messageMargin': 45}}}%%
sequenceDiagram
    participant PM as Postman\n(folder 09 E2E)
    participant GW as Gateway :8080
    participant Auth as auth-service :8090

    Note over PM: No token yet

    PM->>GW: Step 0a: POST /api/users\n{username, email, password, ...}
    GW-->>PM: 201 {id:5, username:"e2euser"}
    PM->>PM: save userId=5

    PM->>GW: Step 0b: POST /oauth2/token\nContent-Type: application/x-www-form-urlencoded\ngrant_type=password&username=e2euser&...
    GW->>Auth: forward
    Auth-->>PM: 200 {access_token:"eyJ..."}
    PM->>PM: save accessToken = "eyJ..."

    Note over PM,GW: All steps below add header:\nAuthorization: Bearer {{accessToken}}

    PM->>GW: Step 2: POST /api/inventory/products\n[Bearer token]
    GW-->>PM: 201 {id:1}  → save productId=1

    PM->>GW: Step 3 skipped (user already created in Step 0a)

    PM->>GW: Step 4: POST /api/carts/user/5/items\n[Bearer token]
    GW-->>PM: 200 {cart with items}

    PM->>GW: Step 5: POST /api/orders\n[Bearer token]
    GW-->>PM: 201 {id:10}  → save orderId=10

    PM->>GW: Step 6: POST /api/payments\n[Bearer token]
    GW-->>PM: 201 {id:3}  → save paymentId=3

    PM->>GW: Step 7: POST /api/invoices\n[Bearer token]
    GW-->>PM: 201 {id:7}  → save invoiceId=7

    PM->>GW: Step 8: POST /api/delivery\n[Bearer token]
    GW-->>PM: 201 {id:2}  → save deliveryId=2
```

### File: `api-collection.json`

**Why:** The E2E collection folder **09 - E2E Flow** must include a **Step 0** to fetch the JWT before all other calls. Every other call must include the `Authorization: Bearer {{accessToken}}` header.

#### Step 0: Add "0 - Get Token" request to folder 09

```json
{
  "name": "0 - Get Access Token",
  "request": {
    "method": "POST",
    "header": [
      { "key": "Content-Type", "value": "application/x-www-form-urlencoded" }
    ],
    "body": {
      "mode": "urlencoded",
      "urlencoded": [
        { "key": "grant_type",     "value": "password" },
        { "key": "username",       "value": "e2euser" },
        { "key": "password",       "value": "password123" },
        { "key": "client_id",      "value": "ecommerce-client" },
        { "key": "client_secret",  "value": "secret" },
        { "key": "scope",          "value": "openid read write" }
      ]
    },
    "url": "{{baseUrl}}/oauth2/token"
  },
  "event": [
    {
      "listen": "test",
      "script": {
        "exec": [
          "var json = pm.response.json();",
          "pm.collectionVariables.set('accessToken', json.access_token);",
          "console.log('Token set: ' + json.access_token.substring(0,30) + '...');"
        ]
      }
    }
  ]
}
```

#### Add `Authorization` header to every request in folder 09

For each of the 8 existing requests (steps 1–8), add this header:

```json
{ "key": "Authorization", "value": "Bearer {{accessToken}}" }
```

#### New Postman collection variable

| Variable | Value | Set from |
|----------|-------|----------|
| `accessToken` | (empty) | Step 0 test script |

---

## 12. Phase 7 — Documentation Updates

### File: `E2E_STEPS_2_8.md`

Add a new "Step 0" section at the top describing how to get the token before running steps 2–8.

```markdown
## Step 0 — Get access token (required before steps 2–8)

| | |
|--|--|
| **Method / URL** | `POST {{baseUrl}}/oauth2/token` |
| **Content-Type** | `application/x-www-form-urlencoded` (NOT JSON) |
| **Save variable** | `accessToken` ← response `access_token` |

### Request body (form-encoded)

| Key | Value |
|-----|-------|
| `grant_type` | `password` |
| `username` | `e2euser` |
| `password` | `password123` |
| `client_id` | `ecommerce-client` |
| `client_secret` | `secret` |
| `scope` | `openid read write` |

All subsequent requests must include header:
  Authorization: Bearer {{accessToken}}
```

---

### File: `API_COLLECTION.md`

Add a section on security: public endpoints, how tokens are obtained, what a token request looks like.

---

### File: `KUBERNETES_DEPLOYMENT_STEPS.md`

Add `auth-service` to:
- Step 3: Docker build + image load list
- Pre-flight checklist: auth-service image built and loaded
- Step 5: `kubectl apply -f k8s/auth-service-deployment.yaml`
- E2E checklist: verify auth-service pod Running, can issue token

---

### File: `Debug_patterns.md`

Add a new pattern section: **Pattern 20 — OAuth2/JWT Security**  
Include: token request command, JWT decode verification, test a secured endpoint with and without token.

---

## 13. File Change Summary (All Files)

The table below is the complete list. Nothing has been changed yet — this is a planning reference.

| # | File | Change Type | What Changes |
|---|------|-------------|--------------|
| 1 | `auth-service/build.gradle` | **CREATE** | New file |
| 2 | `auth-service/src/main/resources/application.yml` | **CREATE** | New file |
| 3 | `auth-service/src/main/java/.../AuthServiceApplication.java` | **CREATE** | New file |
| 4 | `auth-service/src/main/java/.../config/AuthorizationServerConfig.java` | **CREATE** | New file |
| 5 | `auth-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | New file |
| 6 | `auth-service/src/main/java/.../entity/AuthUser.java` | **CREATE** | New file |
| 7 | `auth-service/src/main/java/.../repository/AuthUserRepository.java` | **CREATE** | New file |
| 8 | `auth-service/src/main/java/.../service/UserDetailsServiceImpl.java` | **CREATE** | New file |
| 9 | `auth-service/src/main/java/.../controller/InternalUserController.java` | **CREATE** | New file |
| 10 | `user-service/build.gradle` | **MODIFY** | Add `spring-boot-starter-security`, `spring-security-crypto` |
| 11 | `user-service/src/main/resources/application.yml` | **MODIFY** | Add `spring.security.oauth2.resourceserver.jwt.issuer-uri`, `auth.service.url` |
| 12 | `user-service/src/main/java/.../entity/User.java` | **MODIFY** | Add `roles` field |
| 13 | `user-service/src/main/java/.../dto/UserDto.java` | **MODIFY** | Add `roles` field |
| 14 | `user-service/src/main/java/.../dto/UserRegistrationDto.java` | **MODIFY** | Add `roles` field |
| 15 | `user-service/src/main/java/.../mapper/UserMapper.java` | **MODIFY** | Include `roles` in all three `toDto`/`toEntity` methods |
| 16 | `user-service/src/main/java/.../service/UserService.java` | **MODIFY** | Inject `PasswordEncoder`, BCrypt encode password, call auth-service after save |
| 17 | `user-service/src/main/java/.../client/AuthServiceClient.java` | **CREATE** | New Feign client |
| 18 | `user-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config (permit all in Phase 2, secured in Phase 4) |
| 19 | `user-service/src/main/java/.../UserServiceApplication.java` | **MODIFY** | Ensure `@EnableFeignClients` present |
| 20 | `user-service/src/main/java/.../controller/UserController.java` | **MODIFY** | Add `@PreAuthorize` to 5 methods |
| 21 | `cart-service/build.gradle` | **MODIFY** | Add `spring-boot-starter-security`, `oauth2-resource-server` |
| 22 | `cart-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 23 | `cart-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 23a | `cart-service/src/main/java/.../config/FeignSecurityConfig.java` | **CREATE** | JWT propagation interceptor for Feign call to inventory-service |
| 23b | `cart-service/src/main/java/.../client/InventoryServiceClient.java` | **CREATE** | Feign client — verify product + stock before adding to cart |
| 23c | `cart-service/src/main/java/.../CartServiceApplication.java` | **MODIFY** | Add `@EnableFeignClients` |
| 24 | `cart-service/src/main/java/.../controller/CartController.java` | **MODIFY** | Add `@PreAuthorize` to 5 methods |
| 25 | `order-service/build.gradle` | **MODIFY** | Add security dependencies |
| 26 | `order-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 27 | `order-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 27a | `order-service/src/main/java/.../config/FeignSecurityConfig.java` | **CREATE** | JWT propagation interceptor for Feign calls to user-service and inventory-service |
| 27b | `order-service/src/main/java/.../client/UserServiceClient.java` | **CREATE** | Feign client — verify user exists before creating order |
| 27c | `order-service/src/main/java/.../client/InventoryServiceClient.java` | **CREATE** | Feign client — check stock before creating order |
| 27d | `order-service/src/main/java/.../OrderServiceApplication.java` | **MODIFY** | Add `@EnableFeignClients` |
| 28 | `order-service/src/main/java/.../controller/OrderController.java` | **MODIFY** | Add `@PreAuthorize` to 6 methods |
| 29 | `payment-service/build.gradle` | **MODIFY** | Add security dependencies |
| 30 | `payment-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 31 | `payment-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 32 | `payment-service/src/main/java/.../controller/PaymentController.java` | **MODIFY** | Add `@PreAuthorize` to 6 methods |
| 33 | `invoice-service/build.gradle` | **MODIFY** | Add security dependencies |
| 34 | `invoice-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 35 | `invoice-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 36 | `invoice-service/src/main/java/.../controller/InvoiceController.java` | **MODIFY** | Add `@PreAuthorize` to 7 methods |
| 37 | `inventory-service/build.gradle` | **MODIFY** | Add security dependencies |
| 38 | `inventory-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 39 | `inventory-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 40 | `inventory-service/src/main/java/.../controller/InventoryController.java` | **MODIFY** | Add `@PreAuthorize` to 6 methods |
| 41 | `delivery-service/build.gradle` | **MODIFY** | Add security dependencies |
| 42 | `delivery-service/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri` |
| 43 | `delivery-service/src/main/java/.../config/SecurityConfig.java` | **CREATE** | Resource server config |
| 44 | `delivery-service/src/main/java/.../controller/DeliveryController.java` | **MODIFY** | Add `@PreAuthorize` to 6 methods |
| 45 | `api-gateway/build.gradle` | **MODIFY** | Add `oauth2-resource-server` |
| 46 | `api-gateway/src/main/resources/application.yml` | **MODIFY** | Add `issuer-uri`, add auth-service route |
| 47 | `api-gateway/src/main/java/.../config/SecurityConfig.java` | **CREATE** | WebFlux security filter chain |
| 48 | `api-gateway/src/main/java/.../filter/AuthHeaderPropagationFilter.java` | **CREATE** | Propagates X-User-Id / X-User-Roles |
| 49 | `k8s/auth-service-deployment.yaml` | **CREATE** | Deployment + Service for auth-service |
| 50 | `k8s/mysql-init-configmap.yaml` | **MODIFY** | Add `auth_service` database creation |
| 51 | `k8s/configmap.yaml` | **MODIFY** | Add `AUTH_SERVICE_ISSUER_URI`, `AUTH_SERVICE_URL` |
| 52 | `k8s/secret.yaml` | **MODIFY** | Add `auth-secret` with client secret and admin password |
| 53 | `api-collection.json` | **MODIFY** | Add Step 0 token request; add `Authorization` header to all Step 1–8 requests; add `accessToken` variable |
| 54 | `E2E_STEPS_2_8.md` | **MODIFY** | Add Step 0 section |
| 55 | `API_COLLECTION.md` | **MODIFY** | Add authentication/token section |
| 56 | `KUBERNETES_DEPLOYMENT_STEPS.md` | **MODIFY** | Add auth-service to build and deploy steps |
| 57 | `Debug_patterns.md` | **MODIFY** | Add Pattern 20 — OAuth2/JWT |

**Count:** 14 new files, 52 modified files — 66 total changes.
*(Includes 5 new Feign client + config files for cart-service and order-service added from `REAL_ECOMMERCE_ARCHITECTURE.md` integration)*

---

## 14. Common Mistakes to Avoid

| Mistake | Why it breaks | Prevention |
|---------|--------------|------------|
| Mismatched `issuer-uri` | Resource servers reject all tokens — `iss` in JWT does not match configured URI | Use the same string `http://auth-service:8090` everywhere; check with `kubectl exec` curl |
| Double BCrypt hashing | User-service encodes password, sends to auth-service, auth-service encodes again → stored hash has nothing to do with the original password → login always fails | Keep raw password in a local variable before encoding; send raw to auth-service |
| RSA key regenerated on restart | All existing tokens become invalid immediately | In production: load key from K8s Secret or Vault. For dev: acceptable; just re-get a token |
| Missing `@EnableMethodSecurity` | `@PreAuthorize` annotations are silently ignored — security is not enforced at all | Always add `@EnableMethodSecurity` to the `SecurityConfig` in each service |
| Using `HttpSecurity` in gateway | Gateway is WebFlux (reactive); `HttpSecurity` requires Spring MVC | Use `ServerHttpSecurity` in gateway; use `HttpSecurity` in all other services |
| Blocking public inventory GET endpoints | Product catalog browse breaks without a token | Explicitly permit `GET /api/inventory/products/**` in gateway `SecurityConfig` |
| Forgetting to update `api-collection.json` | E2E tests fail with 401 | Add Authorization header to every request; add Step 0 pre-request script |
| auth-service deployed before MySQL is ready | auth-service crashes on startup because `auth_service` DB does not exist | Ensure MySQL init ConfigMap is applied before auth-service deploys; use `initialDelaySeconds: 60` |
| Direct port-forward to service bypasses gateway JWT check | Security is bypassed | Accept for dev/debugging; in production enforce JWT at service level too (Phase 4) |
| `authentication.name` versus `authentication.principal.claims['sub']` | If you use wrong expression in `@PreAuthorize`, ownership check silently passes | `authentication.name` = JWT `sub` = user's ID as string. Test with a debugger. |

---

## 15. Testing Checklist

After implementation, verify each item before calling the feature complete.

### auth-service

- [ ] `POST http://localhost:8090/actuator/health` returns `{ "status": "UP" }` — no token needed
- [ ] `GET http://localhost:8090/.well-known/jwks.json` returns JSON with RSA public key
- [ ] `POST http://localhost:8090/oauth2/token` with valid credentials returns a JWT
- [ ] JWT decoded at [jwt.io](https://jwt.io) shows correct `sub`, `iss`, `roles`, `exp`
- [ ] `POST /oauth2/token` with wrong password returns 401

### user-service

- [ ] `POST http://localhost:8080/api/users` with no token still works (public endpoint)
- [ ] `GET http://localhost:8080/api/users/1` without token returns 401
- [ ] `GET http://localhost:8080/api/users/1` with CUSTOMER token for userId=1 returns 200
- [ ] `GET http://localhost:8080/api/users/2` with CUSTOMER token for userId=1 returns 403
- [ ] `GET http://localhost:8080/api/users` with ADMIN token returns 200 (all users)
- [ ] Password in `user_service.users.password` starts with `$2a$` (BCrypt prefix)

### gateway

- [ ] Request without token to any protected route returns 401
- [ ] Request with expired token returns 401
- [ ] Request with valid CUSTOMER token is forwarded downstream
- [ ] `X-User-Id` header is present in downstream logs
- [ ] `/oauth2/token` route is accessible through gateway (port 8080)

### End-to-end

- [ ] Postman folder 09 with Step 0 completes all steps 0–8 in order
- [ ] `accessToken` variable is set from Step 0 response
- [ ] All steps 2–8 return 2xx (not 401, not 403)
- [ ] Revoking token (wait for expiry or use expired test token) causes 401 on any protected step

### Role enforcement

- [ ] CUSTOMER token: `DELETE /api/users/1` returns 403
- [ ] ADMIN token: `DELETE /api/users/1` returns 204
- [ ] CUSTOMER token: `POST /api/inventory/products` returns 403
- [ ] ADMIN token: `POST /api/inventory/products` returns 201
- [ ] CUSTOMER token for userId=3: `GET /api/carts/user/5` returns 403

---

## Related Documents

| Document | Relationship |
|----------|-------------|
| `E2E_STEPS_2_8.md` | Update Step 0 (get token); all steps require token |
| `API_COLLECTION.md` | Add authentication section and token endpoint docs |
| `KUBERNETES_DEPLOYMENT_STEPS.md` | Add auth-service to deploy runbook |
| `Debug_patterns.md` | Add Pattern 20 — OAuth2/JWT |
| `RoadMap.md` | Mark Security Track weeks 1–4 as implementation plan ready |
| `KUBERNETES_FIXES_APPLIED.md` | Document Fix #18 — Security implementation |

---

*Document version: 1.0 — May 2026. No code has been changed. Implement phase by phase.*
