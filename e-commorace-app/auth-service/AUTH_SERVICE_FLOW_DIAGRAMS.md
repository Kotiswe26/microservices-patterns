# Auth Service — Flow Diagrams

> Dotted lines (`-.->`) indicate **optional**, **internal**, **async**, or **one-time** paths.
> Solid lines (`-->`) indicate the **primary** request flow.

See also: [AUTH_SERVICE_GUIDE.md](./AUTH_SERVICE_GUIDE.md)

---

## Legend

| Line style | Meaning |
|------------|---------|
| `──>` solid | Required step in the main flow |
| `- - >` dotted | Optional, internal-only, async, or one-time operation |
| `❌` / note | Failure or rejection path |

---

## 1. Application Startup Flow

```mermaid
flowchart TB
    START([Spring Boot starts]) --> LOAD_YML[Load application.yml]
    LOAD_YML --> GEN_RSA[AuthorizationServerConfig<br/>Generate RSA-2048 key pair]
    GEN_RSA --> REG_CLIENT[Register ecommerce-client<br/>InMemoryRegisteredClientRepository]
    REG_CLIENT --> JPA_DDL[JPA ddl-auto: update<br/>Create/update auth_users table]
    JPA_DDL --> ADMIN{AdminUserInitializer<br/>admin user exists?}
    ADMIN -->|No| SEED[Seed admin / admin123<br/>ROLE_ADMIN + BCrypt password]
    ADMIN -->|Yes| SKIP[Skip seed]
    SEED --> READY
    SKIP --> READY
    READY([Service ready on :8090])

    GEN_RSA -.->|one-time at startup| JWKS[Publish public key at<br/>/.well-known/jwks.json]

    style JWKS stroke-dasharray: 5 5
```

---

## 2. Login Flow — Get JWT Token (Primary)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client / Postman
    participant GW as API Gateway
    participant AUTH as Auth Service
    participant CONV as PasswordAuthenticationConverter
    participant PROV as PasswordAuthenticationProvider
    participant AM as AuthenticationManager
    participant UDS as UserDetailsServiceImpl
    participant DB as auth_users DB
    participant TC as TokenCustomizer
    participant RSA as RSA Private Key

    C->>GW: POST /oauth2/token<br/>Basic: ecommerce-client:secret<br/>grant_type=password&username&password
    GW->>AUTH: Forward request

    Note over AUTH: Security Filter Chain 1 (OAuth2)

    AUTH->>AUTH: Validate OAuth2 client credentials
    AUTH->>CONV: convert(request)
    CONV->>PROV: ResourceOwnerPasswordAuthenticationToken

    PROV->>AM: authenticate(username, password)
    AM->>UDS: loadUserByUsername(username)
    UDS->>DB: SELECT * FROM auth_users
    DB-->>UDS: AuthUser (BCrypt hash + roles)

    alt Password valid
        UDS-->>AM: UserDetails + authorities
        AM-->>PROV: Authenticated principal
        PROV->>TC: Add claims: roles, username, jti
        TC->>RSA: Sign JWT
        RSA-->>PROV: Signed access_token
        PROV-.->|optional| PROV: Generate refresh_token
        PROV-->>AUTH: OAuth2AccessTokenAuthenticationToken
        AUTH-->>GW: 200 { access_token, refresh_token? }
        GW-->>C: JWT bearer token
    else Password invalid
        UDS-->>AM: BadCredentialsException
        AM-->>PROV: AuthenticationException
        PROV-->>AUTH: 401 invalid_grant
        AUTH-->>GW: 401 Unauthorized
        GW-->>C: Login failed
    end
```

---

## 3. Registration Flow — user-service → auth-service (Internal)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as API Gateway
    participant US as user-service
    participant USERDB as user_service DB
    participant AUTH as Auth Service
    participant IUC as InternalUserController
    participant ENC as BCrypt PasswordEncoder
    participant AUTHDB as auth_users DB

    C->>GW: POST /api/users<br/>{ username, password, email, ... }
    GW->>US: Forward (public — no JWT)

    US->>US: BCrypt encode password for user DB
    US->>USERDB: Save user profile
    USERDB-->>US: User saved

    US-.->|internal cluster call<br/>not via Gateway| AUTH: POST /internal/users<br/>{ username, rawPassword, roles }
    Note over AUTH: Security Chain 2<br/>/internal/** permitAll

    AUTH->>IUC: createAuthUser(request)

    alt Username already exists
        IUC->>AUTHDB: findByUsername
        AUTHDB-->>IUC: found
        IUC-->>US: 409 Conflict
    else New user
        IUC->>ENC: encode(rawPassword)
        ENC-->>IUC: $2a$12$... hash
        IUC->>AUTHDB: INSERT auth_users
        AUTHDB-->>IUC: saved
        IUC-->>US: 201 Created
    end

    US-->>GW: 201 UserDto
    GW-->>C: Registration success

    Note over C,AUTHDB: User can now login via Flow 2
```

---

## 4. Protected API Call — JWT Validation (Auth Service Not Called)

```mermaid
flowchart LR
    subgraph Client
        C[Postman / App]
    end

    subgraph Gateway
        GW[API Gateway :8080]
        JWKS_CACHE[(JWKS public key cache)]
    end

    subgraph AuthStartup["Auth Service (startup only)"]
        AUTH_JWKS[/.well-known/jwks.json]
    end

    subgraph Business
        SVC[user-service / cart / order ...]
    end

    AUTH_JWKS -.->|one-time fetch at startup| JWKS_CACHE

    C -->|Authorization: Bearer JWT| GW
    GW -->|verify signature + iss + exp| JWKS_CACHE
    JWKS_CACHE --> GW
    GW -->|forward if valid| SVC
    SVC -->|resource server<br/>validates JWT again| SVC
    SVC --> GW
    GW --> C

    GW -.->|future: check jti blacklist| REDIS[(Redis blacklist)]
    REDIS -.->|JWT blacklist| GW

    style AUTH_JWKS stroke-dasharray: 5 5
    style REDIS stroke-dasharray: 5 5
```

---

## 5. Class Interaction — Password Grant (Inside Auth Service)

```mermaid
flowchart TB
    subgraph HTTP["HTTP Layer"]
        TOKEN_EP[POST /oauth2/token]
    end

    subgraph SecurityChain1["Security Filter Chain 1 @Order(1)"]
        SAS[SAS Default Security]
        CONV[ResourceOwnerPasswordAuthenticationConverter]
        PROV[ResourceOwnerPasswordAuthenticationProvider]
    end

    subgraph Auth["Authentication"]
        AM[AuthenticationManager]
        DAP[DaoAuthenticationProvider]
        UDS[UserDetailsServiceImpl]
    end

    subgraph Config["Configuration Beans"]
        ASC[AuthorizationServerConfig<br/>client + RSA + issuer]
        SC[SecurityConfig<br/>tokenCustomizer + BCrypt]
    end

    subgraph Data["Data Layer"]
        REPO[AuthUserRepository]
        DB[(auth_users)]
    end

    subgraph Token["Token Issuance"]
        TG[OAuth2TokenGenerator]
        TC[OAuth2TokenCustomizer<br/>roles, username, jti]
        RSA[RSA Key Pair / JWKSource]
    end

    TOKEN_EP --> SAS
    SAS --> CONV
    CONV --> PROV
    PROV --> AM
    AM --> DAP
    DAP --> UDS
    UDS --> REPO
    REPO --> DB
    DB --> REPO
    REPO --> UDS
    UDS --> DAP
    DAP --> AM
    AM --> PROV
    PROV --> TG
    TG --> TC
    TC --> RSA
    ASC -.->|provides| RSA
    SC -.->|provides| TC
    SC -.->|provides| AM

    style ASC stroke-dasharray: 5 5
    style SC stroke-dasharray: 5 5
```

---

## 6. Security Filter Chain Routing

```mermaid
flowchart TB
    REQ[Incoming HTTP Request] --> MATCH{Which path?}

    MATCH -->|/oauth2/token<br/>/.well-known/jwks.json<br/>/oauth2/authorize| CHAIN1[Chain 1 @Order 1<br/>Authorization Server Security]
    MATCH -->|/actuator/health| CHAIN2_PUBLIC[Chain 2 — permitAll]
    MATCH -->|/internal/users| CHAIN2_INTERNAL[Chain 2 — permitAll<br/>cluster-internal only]
    MATCH -->|/login| CHAIN2_LOGIN[Chain 2 — formLogin]
    MATCH -->|anything else| CHAIN2_AUTH[Chain 2 — requires authentication]

    CHAIN1 --> CLIENT_AUTH{OAuth2 client<br/>authenticated?}
    CLIENT_AUTH -->|Yes| GRANT{Grant type?}
    CLIENT_AUTH -->|No| E401A[401 Unauthorized]

    GRANT -->|password| PASSWORD[Custom Password Grant Flow]
    GRANT -->|client_credentials| CC[SAS built-in handler]
    GRANT -->|refresh_token| RT[SAS built-in handler]

    PASSWORD --> TOKEN_OUT[Return JWT tokens]
    CC --> TOKEN_OUT
    RT --> TOKEN_OUT

    CHAIN2_PUBLIC --> HEALTH[200 health JSON]
    CHAIN2_INTERNAL -.->|Feign from user-service| CREATE[InternalUserController.createAuthUser]
    CHAIN2_LOGIN -.->|future browser UI| LOGIN_PAGE[Login form HTML]

    style CHAIN2_INTERNAL stroke-dasharray: 5 5
    style CHAIN2_LOGIN stroke-dasharray: 5 5
    style CREATE stroke-dasharray: 5 5
```

---

## 7. Data Flow — What Gets Stored Where

```mermaid
flowchart LR
    subgraph Registration
        RAW[raw password from user-service]
    end

    subgraph AuthService["Auth Service"]
        ENC[BCrypt encode strength 12]
        AUTH_USER[AuthUser entity]
    end

    subgraph Database["auth_service DB"]
        TABLE[auth_users table]
    end

    subgraph Stored["Stored values"]
        USERNAME[username — plain text]
        HASH[password — BCrypt hash $2a$12$...]
        ROLES[roles — plain text ROLE_*]
    end

    RAW --> ENC
    ENC --> AUTH_USER
    AUTH_USER --> TABLE
    TABLE --> USERNAME
    TABLE --> HASH
    TABLE --> ROLES

    subgraph Login
        SUBMIT[submitted password]
        COMPARE[BCrypt compare]
    end

    SUBMIT --> COMPARE
    HASH -.->|hash compared, never decrypted| COMPARE
    COMPARE -->|match| JWT[Issue JWT]
    COMPARE -->|no match| FAIL[401 invalid_grant]

    style HASH stroke-dasharray: 5 5
```

---

## 8. End-to-End Platform Flow (All Services)

```mermaid
flowchart TB
    subgraph External
        PM[Postman / Client]
    end

    subgraph Platform["e-commerce namespace"]
        GW[API Gateway :8080]
        AUTH[Auth Service :8090]
        US[user-service :8081]
        BS[cart / order / payment ...]
        MYSQL[(MySQL)]
    end

    PM -->|1. POST /oauth2/token| GW
    GW --> AUTH
    AUTH --> MYSQL

    PM -->|2. POST /api/users register| GW
    GW --> US
    US --> MYSQL
    US -.->|3. POST /internal/users| AUTH

    PM -->|4. GET /api/... + Bearer JWT| GW
    GW --> BS
    GW -.->|JWKS cached from startup| AUTH
    BS -.->|validates JWT locally| BS

    AUTH -.->|future: logout blacklist| REDIS[(Redis)]

    style US stroke-dasharray: 5 5
    style GW stroke-dasharray: 5 5
    style REDIS stroke-dasharray: 5 5
```

---

## 9. Failure Paths (Dotted = alternate / error branch)

```mermaid
flowchart TB
    LOGIN[POST /oauth2/token] --> C1{Valid client?}
    C1 -->|No| E1[401 invalid_client]
    C1 -->|Yes| C2{Valid username/password?}
    C2 -->|No| E2[401 invalid_grant]
    C2 -->|Yes| C3{Valid scopes?}
    C3 -->|No| E3[400 invalid_scope]
    C3 -->|Yes| OK[200 access_token + optional refresh_token]

    REGISTER[POST /internal/users] --> D1{Username exists?}
    D1 -->|Yes| E4[409 Conflict]
    D1 -->|No| E5[201 Created]

    API[Protected API + JWT] --> V1{Signature valid?}
    V1 -->|No| E6[401 Unauthorized]
    V1 -->|Yes| V2{iss matches issuer-uri?}
    V2 -->|No| E6
    V2 -->|Yes| V3{Token expired?}
    V3 -->|Yes| E6
    V3 -->|No| V4{jti blacklisted?}
    V4 -.->|future| E6
    V4 -->|No| SUCCESS[200 OK]

    style E4 stroke-dasharray: 5 5
    style V4 stroke-dasharray: 5 5
```

---

*Diagrams use [Mermaid](https://mermaid.js.org/) syntax. Render in GitHub, VS Code, or Cursor markdown preview.*
