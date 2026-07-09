# SecurityConfig

> **Package:** `com.key.authservice.config`  
> **Source:** [`SecurityConfig.java`](../src/main/java/com/key/authservice/config/SecurityConfig.java)  
> **Framework:** [Spring Security](https://docs.spring.io/spring-security/reference/) + [Spring Authorization Server](https://docs.spring.io/spring-authorization-server/reference/)

---

## Overview

`SecurityConfig` is the **HTTP security layer** for auth-service. It defines **two ordered filter chains**, wires the **custom password grant** (not included in SAS by default), configures **BCrypt password hashing**, and **enriches JWT access tokens** with application-specific claims.

| Building block | Bean | Purpose |
|:---:|---|---|
| 🛡️ | `authorizationServerSecurityFilterChain` | Secures OAuth2 / OIDC endpoints (`/oauth2/token`, JWKS, etc.) |
| 🌐 | `defaultSecurityFilterChain` | Secures everything else (health, internal API, login form) |
| 🔓 | `authenticationManager` | Validates username + password during password grant |
| 🔒 | `passwordEncoder` | BCrypt hashing for login & user registration |
| 🏷️ | `tokenCustomizer` | Adds `roles`, `username`, `userId`, `jti` to access token JWTs |

---

## Two Filter Chains — Why?

Spring Security evaluates filter chains by **`@Order`** — lower number = higher priority. Auth-service splits traffic into two chains because OAuth2 endpoints and regular web endpoints need **different security rules**.

```mermaid
flowchart LR
    REQ["Incoming HTTP request"]

    REQ --> MATCH{"Which chain<br/>matches?"}

    MATCH -->|"OAuth2 paths<br/>@Order(1)"| CHAIN1["🛡️ authorizationServerSecurityFilterChain"]
    MATCH -->|"Everything else<br/>@Order(2)"| CHAIN2["🌐 defaultSecurityFilterChain"]

    CHAIN1 --> OAUTH["/oauth2/token<br/>/.well-known/jwks.json<br/>OIDC endpoints"]
    CHAIN2 --> REST["/actuator/health<br/>/internal/**<br/>/api/auth/logout<br/>/login"]

    style CHAIN1 fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style CHAIN2 fill:#e8f5e9,stroke:#4CAF50,stroke-width:2px
```

---

## Architecture

```mermaid
flowchart TB
    subgraph CONFIG["SecurityConfig"]
        direction TB
        ASF["🛡️ authorizationServerSecurityFilterChain"]
        DSF["🌐 defaultSecurityFilterChain"]
        AM["🔓 authenticationManager"]
        PE["🔒 passwordEncoder"]
        TC["🏷️ tokenCustomizer"]
    end

    subgraph DEPS["Depends on (from AuthorizationServerConfig)"]
        OAS["authorizationService"]
        TG["tokenGenerator"]
    end

    subgraph OAUTH2["Custom password grant"]
        CONV["ResourceOwnerPasswordAuthenticationConverter"]
        PROV["ResourceOwnerPasswordAuthenticationProvider"]
    end

    subgraph CONSUMERS["Consumed by"]
        TOKEN["POST /oauth2/token"]
        INT["InternalUserController"]
        ADMIN["AdminUserInitializer"]
        REG["AuthorizationServerConfig<br/><i>client secret encoding</i>"]
    end

    ASF --> CONV
    ASF --> PROV
    ASF --> AM
    ASF --> OAS
    ASF --> TG
    PROV --> AM
    PROV --> OAS
    PROV --> TG
    AM --> PE
    TC --> TG
    PE --> INT
    PE --> ADMIN
    PE --> REG

    style CONFIG fill:#fff3e0,stroke:#FF9800,stroke-width:2px
    style DEPS fill:#e8f4fd,stroke:#2196F3,stroke-width:2px
    style OAUTH2 fill:#f3e5f5,stroke:#9C27B0,stroke-width:2px
```

---

## Bean Reference

---

### 1. `authorizationServerSecurityFilterChain`

```java
@Bean
@Order(1)
public SecurityFilterChain authorizationServerSecurityFilterChain(...)
```

#### What it does

Secures **OAuth2 Authorization Server endpoints** with the highest priority (`@Order(1)`). Applies SAS default security, enables OIDC, registers the **custom password grant**, and redirects unauthenticated browser users to `/login`.

#### Injected dependencies

| Dependency | Source | Role in this chain |
|------------|--------|-------------------|
| `AuthenticationManager` | `SecurityConfig` | Validates user credentials during password grant |
| `OAuth2AuthorizationService` | `AuthorizationServerConfig` | Persists issued authorizations |
| `OAuth2TokenGenerator` | `AuthorizationServerConfig` | Mints access + refresh tokens |

#### Configuration steps (in code)

| Step | What it configures |
|------|-------------------|
| `OAuth2AuthorizationServerConfiguration.applyDefaultSecurity(http)` | SAS defaults for token, JWKS, OIDC endpoints |
| `.oidc(oidc -> {})` | Enables OpenID Connect 1.0 support |
| `.tokenEndpoint(...)` | Registers custom password grant converter + provider |
| `.exceptionHandling(...)` | Redirects unauthenticated browser requests to `/login` |

#### Custom password grant wiring

SAS does **not** ship the password grant (deprecated in OAuth 2.1). This chain adds it back:

| Component | Class | Role |
|-----------|-------|------|
| Converter | `ResourceOwnerPasswordAuthenticationConverter` | Parses `grant_type=password`, `username`, `password` from request |
| Provider | `ResourceOwnerPasswordAuthenticationProvider` | Authenticates user, generates tokens, saves authorization |

#### Protected endpoints (Chain 1)

| Path | Method | Client auth | User auth |
|------|--------|-------------|-----------|
| `/oauth2/token` | `POST` | ✅ Required (`client_id` + `client_secret`) | ✅ For `grant_type=password` |
| `/.well-known/jwks.json` | `GET` | ❌ Public | ❌ |
| `/.well-known/openid-configuration` | `GET` | ❌ Public | ❌ |
| `/oauth2/authorize` | `GET` | Varies | Browser redirect to `/login` if unauthenticated |

#### Scenarios

| Scenario | Behavior |
|----------|----------|
| Postman sends `grant_type=password` + valid client + credentials | ✅ Converter → Provider → tokens returned |
| Postman sends `grant_type=client_credentials` | ✅ Handled by built-in SAS (converter returns `null`) |
| Postman sends `grant_type=refresh_token` | ✅ Handled by built-in SAS |
| Missing `username` or `password` | ❌ `invalid_request` |
| Wrong user password | ❌ `invalid_grant` (authentication failure) |
| Browser hits OIDC authorize without session | 🔄 Redirected to `/login` |

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Add new grant type** | Register another converter + provider on `.tokenEndpoint()` |
| **Remove password grant** | Remove converter/provider registration (OAuth 2.1 direction) |
| **Custom token endpoint path** | Configure via `AuthorizationServerSettings` |
| **API-only (no browser)** | Replace `LoginUrlAuthenticationEntryPoint` with `BearerTokenAuthenticationEntryPoint` |

#### Where it's used

First matching filter chain for all SAS-managed OAuth2/OIDC URL patterns.

---

### 2. `defaultSecurityFilterChain`

```java
@Bean
@Order(2)
public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http)
```

#### What it does

Secures **all non-OAuth2 endpoints** with lower priority (`@Order(2)`). Handles health probes, internal service-to-service APIs, logout, and the browser login form.

#### Authorization rules

| Path | Access | Reason |
|------|--------|--------|
| `/actuator/health` | 🟢 `permitAll` | Kubernetes liveness/readiness probes |
| `/internal/**` | 🟢 `permitAll` | user-service Feign calls — **also** gated by [`InternalApiKeyFilter`](./InternalApiKeyFilter.md) |
| `/api/auth/logout` | 🟢 `permitAll` | Logout endpoint (future token blacklist) |
| All other paths | 🔴 `authenticated` | Requires login session |

#### CSRF configuration

| Path | CSRF |
|------|------|
| `/internal/**` | Disabled — machine-to-machine JSON API |
| `/api/auth/logout` | Disabled — stateless logout call |
| Everything else | Enabled (default) |

#### Form login

`.formLogin(form -> {})` enables the default Spring Security login page at `/login` — used for browser-based OIDC flows and admin access.

#### Scenarios

| Scenario | Outcome |
|----------|---------|
| K8s probe hits `GET /actuator/health` | ✅ `200 OK` — no auth required |
| user-service calls `POST /internal/users` with valid `X-Internal-Api-Key` | ✅ Allowed — key validated by `InternalApiKeyFilter` |
| Call to `/internal/**` without or with wrong API key | ❌ `403 Forbidden` from `InternalApiKeyFilter` |
| External client calls `POST /internal/users` | ❌ Blocked at API key layer (if reachable at all) |
| Unauthenticated browser visits protected page | 🔄 Redirect to `/login` |
| Authenticated admin visits any protected path | ✅ Allowed via session |

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Harden internal API further** | Rotate `INTERNAL_API_KEY`, add audit logging, or add mTLS on top of existing API key |
| **New public endpoint** | Add `.requestMatchers("/your/path").permitAll()` |
| **Disable form login** | Remove `.formLogin()` if auth-service is API-only |
| **Add CORS** | Configure `http.cors()` for browser clients |

#### Where it's used

Catches all requests **not** handled by Chain 1 (OAuth2 paths).

---

### 3. `authenticationManager`

```java
@Bean
public AuthenticationManager authenticationManager(
        UserDetailsServiceImpl userDetailsService,
        PasswordEncoder passwordEncoder)
```

#### What it does

Central **username/password authentication** engine. Wraps a `DaoAuthenticationProvider` that loads users from the database and verifies passwords with BCrypt.

#### Authentication flow

```mermaid
sequenceDiagram
    participant P as ResourceOwnerPasswordAuthenticationProvider
    participant AM as authenticationManager
    participant DAO as DaoAuthenticationProvider
    participant UDS as UserDetailsServiceImpl
    participant DB as auth_users table

    P->>AM: authenticate(username, password)
    AM->>DAO: delegate
    DAO->>UDS: loadUserByUsername(username)
    UDS->>DB: SELECT * FROM auth_users
    DB-->>UDS: AuthUser (BCrypt hash + roles)
    UDS-->>DAO: UserDetails
    DAO->>DAO: passwordEncoder.matches(raw, hash)
    DAO-->>AM: ✅ Authenticated principal
    AM-->>P: Authentication with authorities
```

#### Scenarios

| Scenario | Outcome |
|----------|---------|
| Valid username + correct password | ✅ Returns `Authentication` with `ROLE_*` authorities |
| Valid username + wrong password | ❌ `BadCredentialsException` → `invalid_grant` |
| Unknown username | ❌ `UsernameNotFoundException` → `invalid_grant` |
| Disabled account (`enabled=false`) | ❌ `DisabledException` |
| `grant_type=client_credentials` | ⏭️ Not used — no user authentication |

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Add LDAP / social login** | Register additional `AuthenticationProvider`s in `ProviderManager` |
| **Multi-factor auth** | Wrap or replace `DaoAuthenticationProvider` |
| **Stricter lockout** | Add custom provider with failed-attempt tracking |

#### Where it's used

- `ResourceOwnerPasswordAuthenticationProvider` — password grant login
- Spring Security form login at `/login` (Chain 2)

---

### 4. `passwordEncoder`

```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12);
}
```

#### What it does

Provides **BCrypt password hashing** with strength **12** (2^12 iterations). Used everywhere passwords are stored or compared.

#### BCrypt strength 12

| Aspect | Detail |
|--------|--------|
| **Strength** | 12 → ~250ms per hash on modern hardware |
| **Salt** | Embedded in hash — no separate salt column needed |
| **Format** | `$2a$12$...` stored in `auth_users.password` |

#### Scenarios

| Scenario | How `passwordEncoder` is used |
|----------|------------------------------|
| User logs in via password grant | `matches(rawPassword, storedHash)` in `DaoAuthenticationProvider` |
| user-service creates credentials | `encode(rawPassword)` in `InternalUserController` |
| OAuth client secret registration | `encode(clientSecret)` in `AuthorizationServerConfig` |
| Bootstrap admin user | `encode(adminPassword)` in `AdminUserInitializer` |

> 🚨 **Critical:** BCrypt strength and algorithm must stay **consistent with user-service**. A mismatch means passwords saved by user-service won't verify at login.

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Inject anywhere passwords are handled** | Autowire `PasswordEncoder` — never hash manually |
| **Increase security** | Raise strength (e.g. 14) — coordinate with user-service & re-hash strategy |
| **Never** | Store plain-text passwords or use a different algorithm in one service only |

#### Where it's used

| Consumer | Operation |
|----------|-----------|
| `authenticationManager` | `matches()` at login |
| `InternalUserController` | `encode()` on `POST /internal/users` |
| `AdminUserInitializer` | `encode()` for bootstrap admin |
| `AuthorizationServerConfig` | `encode()` for OAuth client secret |

---

### 5. `tokenCustomizer`

```java
@Bean
public OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(AuthUserRepository authUserRepository)
```

#### What it does

Enriches **JWT access tokens** with custom claims **before signing**. Only runs for `access_token` type — refresh tokens are opaque and not customized.

#### Claims added

| Claim | Value | Used by |
|-------|-------|---------|
| `sub` | `externalUserId` (UUID) if present, else `username` | Identity across microservices |
| `roles` | `["ROLE_CUSTOMER", ...]` | `@PreAuthorize("hasRole('ADMIN')")` in business services |
| `username` | Login name (e.g. `admin`) | Logging, headers, display |
| `userId` | `AuthUser.externalUserId` | Cross-service user reference |
| `jti` | Random UUID | Future Redis blacklist / logout |

#### Example JWT payload (after customization)

```json
{
  "sub": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "iss": "http://auth-service:8090",
  "iat": 1710000000,
  "exp": 1710003600,
  "roles": ["ROLE_ADMIN"],
  "username": "admin",
  "userId": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "jti": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
  "scope": ["openid", "read", "write"]
}
```

#### Scenarios

| Scenario | Customizer behavior |
|----------|---------------------|
| Password grant — user found in DB | `sub` = `externalUserId`, `userId` set, `roles` from authorities |
| Password grant — user not in DB (edge case) | `sub` = `username`, `userId` = `null` |
| `client_credentials` grant | Runs with service principal — no user `roles`/`userId` unless principal has them |
| Refresh token issued | ⏭️ Skipped — only `access_token` type is customized |

#### When to use / change

| Situation | Action |
|-----------|--------|
| **Add new claim** (e.g. `tenantId`) | Add `.claim("tenantId", value)` inside the lambda |
| **Change `sub` format** | Modify the `subject` logic — **coordinate with all resource servers** |
| **Remove claim** | Delete the `.claim(...)` line — check downstream services first |
| **Conditional claims** | Branch on `context.getAuthorizationGrantType()` |

#### Where it's used

Injected into `AuthorizationServerConfig.tokenGenerator()` → `JwtGenerator.setJwtCustomizer(tokenCustomizer)`.

---

## End-to-End Flows

### Password grant — full request path

```mermaid
sequenceDiagram
    participant C as Client
    participant CH1 as Chain 1 (OAuth2)
    participant CONV as Converter
    participant PROV as Provider
    participant AM as authenticationManager
    participant TG as tokenGenerator
    participant TC as tokenCustomizer
    participant AS as authorizationService

    C->>CH1: POST /oauth2/token<br/>grant_type=password
    CH1->>CONV: Parse request body
    CONV-->>CH1: ResourceOwnerPasswordAuthenticationToken
    CH1->>PROV: authenticate(token)
    PROV->>AM: Validate username + password
    AM-->>PROV: ✅ Principal + roles
    PROV->>TG: Generate tokens
    TG->>TC: Customize access token claims
    TC-->>TG: Enriched JWT payload
    TG-->>PROV: access_token + refresh_token
    PROV->>AS: Save authorization
    PROV-->>C: 200 OK + tokens
```

### Internal user registration

```mermaid
sequenceDiagram
    participant US as user-service
    participant CH2 as Chain 2 (default)
    participant IC as InternalUserController
    participant PE as passwordEncoder
    participant DB as auth_users

    US->>CH2: POST /internal/users
    Note over CH2: permitAll — no auth
    CH2->>IC: Create credentials
    IC->>PE: encode(rawPassword)
    PE-->>IC: BCrypt hash
    IC->>DB: INSERT auth_user
    IC-->>US: 201 Created
```

---

## Filter Chain Decision Matrix

| Request | Chain | Auth required | Result |
|---------|:-----:|:-------------:|--------|
| `POST /oauth2/token` (password) | 1 | Client + User | JWT tokens |
| `POST /oauth2/token` (client_credentials) | 1 | Client only | JWT token |
| `POST /oauth2/token` (refresh_token) | 1 | Client + refresh token | New tokens |
| `GET /.well-known/jwks.json` | 1 | None | Public key set |
| `GET /actuator/health` | 2 | None | Health status |
| `POST /internal/users` | 2 | API key* | Create auth user |
| `POST /api/auth/logout` | 2 | None | Logout (future blacklist) |
| `GET /login` | 2 | None | Login form |
| Any other path | 2 | Session login | Protected resource |

> \* `/internal/**` requires `X-Internal-Api-Key` (see [`InternalApiKeyFilter.md`](./InternalApiKeyFilter.md)) **and** should remain off the public gateway. Network isolation is an additional layer.

---

## Security Considerations

| Topic | Current state | Production recommendation |
|-------|---------------|---------------------------|
| `/internal/**` protection | 🟢 API key filter + `permitAll` | 🟢 Rotate secret, network policies, optional mTLS |
| Password grant | 🟡 Enabled (OAuth 2.1 deprecated) | 🟢 Migrate to auth-code + PKCE for browsers |
| Form login | 🟢 Enabled | Keep for admin; disable if API-only |
| BCrypt strength 12 | 🟢 Good default | Keep; align with user-service |
| Custom JWT claims | 🟢 `roles`, `userId`, `jti` | Document contract for all consumers |

---

## Related configuration

| Class | Relationship |
|-------|--------------|
| [`AuthorizationServerConfig.java`](../src/main/java/com/key/authservice/config/AuthorizationServerConfig.java) | Provides `authorizationService`, `tokenGenerator`; uses `passwordEncoder`, `tokenCustomizer` |
| [`JwtDecoderConfig.java`](../src/main/java/com/key/authservice/config/JwtDecoderConfig.java) | Local JWT validation (separate from filter chains) |
| [`ResourceOwnerPasswordAuthenticationConverter`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationConverter.java) | Wired in Chain 1 token endpoint — see [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md) |
| [`ResourceOwnerPasswordAuthenticationProvider`](../src/main/java/com/key/authservice/oauth2/ResourceOwnerPasswordAuthenticationProvider.java) | Wired in Chain 1 token endpoint — see [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) |
| [`UserDetailsServiceImpl`](../src/main/java/com/key/authservice/service/UserDetailsServiceImpl.java) | Loads users for `authenticationManager` |
| [`InternalUserController`](../src/main/java/com/key/authservice/controller/InternalUserController.java) | Uses `passwordEncoder` for new users |

---

## See also

- [`ResourceOwnerPasswordAuthenticationToken.md`](./ResourceOwnerPasswordAuthenticationToken.md) — in-flight credential carrier
- [`ResourceOwnerPasswordAuthenticationProvider.md`](./ResourceOwnerPasswordAuthenticationProvider.md) — authenticate user and issue tokens
- [`ResourceOwnerPasswordAuthenticationConverter.md`](./ResourceOwnerPasswordAuthenticationConverter.md) — password grant request parsing
- [`InternalApiKeyFilter.md`](./InternalApiKeyFilter.md) — shared-secret gate for `/internal/**` paths
- [`AuthorizationServerConfig.md`](./AuthorizationServerConfig.md) — OAuth2 beans (clients, keys, tokens)
- [`AUTH_SERVICE_GUIDE.md`](../AUTH_SERVICE_GUIDE.md) — full auth-service documentation
- [`AUTH_SERVICE_FLOW_DIAGRAMS.md`](../AUTH_SERVICE_FLOW_DIAGRAMS.md) — visual flow diagrams

---

*Last updated: July 2026*
