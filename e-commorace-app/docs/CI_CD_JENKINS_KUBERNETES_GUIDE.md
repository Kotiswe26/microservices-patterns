# CI/CD with Jenkins & Kubernetes/OpenShift — Enterprise Deployment Guide

> **Audience:** Senior DevOps Engineer · Senior Java Microservices Architect · Production Support  
> **Stack context:** Spring Boot 3 · **JDK 17** · Docker · Jenkins · Kubernetes / OpenShift · Kafka · Oracle (enterprise scenario) / MySQL (this repo)  
> **Related in this repo:** [`k8s/`](../k8s/), [`KUBERNETES_DEPLOYMENT_GUIDE.md`](../KUBERNETES_DEPLOYMENT_GUIDE.md), [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](../OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md)

---

## Table of Contents

1. [Executive Summary — Three Perspectives](#1-executive-summary--three-perspectives)
2. [End-to-End Lifecycle Overview](#2-end-to-end-lifecycle-overview)
3. [Jenkins Pipeline Architecture](#3-jenkins-pipeline-architecture)
4. [Security Controls in the Pipeline](#4-security-controls-in-the-pipeline)
5. [Containerization — Spring Boot to Docker](#5-containerization--spring-boot-to-docker)
6. [Kubernetes / OpenShift Deployment Flow](#6-kubernetes--openshift-deployment-flow)
7. [Production Deployment Strategies](#7-production-deployment-strategies)
8. [Observability & Monitoring After Deploy](#8-observability--monitoring-after-deploy)
9. [Real-World Enterprise Scenario Walkthrough](#9-real-world-enterprise-scenario-walkthrough)
10. [Production Troubleshooting Playbook](#10-production-troubleshooting-playbook)
11. [Quick Reference Cards](#11-quick-reference-cards)

---

## 1. Executive Summary — Three Perspectives

| Role | Focus | One-line responsibility |
|------|-------|-------------------------|
| **Senior DevOps Engineer** | Pipeline, clusters, security gates, deploy mechanics | Automate **safe, repeatable** path from commit to running pods |
| **Senior Java Architect** | Service boundaries, config, health, backward compatibility | Ensure **deployable artifacts** and **runtime contracts** (APIs, Kafka schemas, DB migrations) |
| **Production Support** | Health, alerts, rollback, incident response | **Detect failure fast**, rollback or mitigate, restore SLA |

```mermaid
flowchart LR
    DEV["Developer\ncommit"] --> JENKINS["Jenkins\nPipeline"]
    JENKINS --> REG["Container\nRegistry"]
    JENKINS --> K8S["Kubernetes /\nOpenShift"]
    K8S --> OBS["Prometheus\nGrafana ELK\nOpenTelemetry"]
    OBS --> SUP["Production\nSupport"]
    SUP -->|"incident"| K8S
```

> **Golden rule:** Nothing reaches production without passing **build + test + security scan + deploy to staging + approval + smoke test**.

---

## 2. End-to-End Lifecycle Overview

### 2.1 From commit to production (high level)

```mermaid
sequenceDiagram
    autonumber
    participant Dev as Developer
    participant Git as Git Repository
    participant Jen as Jenkins
    participant Scan as Security Scanners
    participant Reg as Harbor/ECR Registry
    participant Stage as Staging Cluster
    participant Appr as Release Manager
    participant Prod as Production Cluster
    participant Mon as Observability

    Dev->>Git: git push (feature branch)
    Git->>Jen: Webhook trigger
    Jen->>Jen: Checkout, build, unit test
    Jen->>Scan: SAST, SCA, secret scan
    Jen->>Jen: Package JAR, build Docker image
    Jen->>Scan: Container image scan (Trivy)
    Jen->>Reg: Push image (digest pinned)
    Jen->>Stage: kubectl/oc apply (Helm)
    Jen->>Jen: Smoke + integration tests
    Appr->>Jen: Manual approval gate
    Jen->>Prod: Promote same image digest
    Jen->>Mon: Verify metrics & alerts
    Mon-->>Prod: Health dashboards green
```

### 2.2 Environment promotion model

| Environment | Purpose | Deploy trigger | Data |
|-------------|---------|----------------|------|
| **DEV** | Developer integration | Every commit to `develop` | Synthetic / shared dev DB |
| **QA / TEST** | Regression, integration | Nightly or merge to `release/*` | Masked copy |
| **STAGING** | Prod-like validation | Release candidate tag | Prod-like subset |
| **PROD** | Customer traffic | Manual approval + change window | Live Oracle / Kafka |

---

## 3. Jenkins Pipeline Architecture

> **Implemented in this repo:** root [`Jenkinsfile`](../Jenkinsfile), scripts under [`scripts/`](../scripts/), setup guide [`jenkins/README.md`](../jenkins/README.md).  
> Run locally: `.\scripts\jenkins-start.ps1` → create Pipeline job from SCM → **Build with Parameters** (`DEPLOY_TARGET=kind`).

### 3.1 Typical production-grade stages

| # | Stage | What happens internally | Owner |
|---|-------|-------------------------|-------|
| 1 | **Source checkout** | Clone repo at exact commit SHA; load `Jenkinsfile`; record build metadata | DevOps |
| 2 | **Build** | `./gradlew clean bootJar` (JDK 17); resolve dependencies from approved repo | Dev |
| 3 | **Unit tests** | JUnit 5; fail pipeline on coverage drop below threshold | Dev |
| 4 | **Static code analysis** | SonarQube — bugs, code smells, coverage, duplications | DevOps + Dev |
| 5 | **Security scanning** | SAST, SCA, secret scan (parallel) | DevOps / Security |
| 6 | **Artifact packaging** | Versioned JAR: `order-service-2.4.1.jar` | DevOps |
| 7 | **Docker image build** | `docker build` with immutable tags | DevOps |
| 8 | **Container scan** | Trivy/Grype — CVEs in OS + JAR layers | Security |
| 9 | **Sign & publish** | Push to Harbor/ECR/ACR; sign with Cosign; store SBOM | DevOps |
| 10 | **Deploy to K8s/OpenShift** | Helm/kustomize apply to target namespace | DevOps |
| 11 | **Smoke tests** | HTTP health + critical path (1–3 APIs) | QA / DevOps |
| 12 | **Integration tests** | Postman/k6 against staging; Kafka contract tests | QA |
| 13 | **Approval gate** | Manual input from Release Manager / CAB | Support / PM |
| 14 | **Production deploy** | Same **image digest** promoted — never rebuild | DevOps |
| 15 | **Post-deploy verification** | Synthetic checks, metric baselines, alert silence window | Support |

### 3.2 Declarative Jenkinsfile skeleton (multi-service monorepo)

```groovy
pipeline {
    agent any

    environment {
        REGISTRY     = 'harbor.enterprise.com/ecommerce'
        SERVICE      = 'order-service'
        JAVA_HOME    = '/usr/lib/jvm/java-17-openjdk'
        KUBE_CONTEXT = "${env.BRANCH_NAME == 'main' ? 'prod-cluster' : 'staging-cluster'}"
    }

    options {
        buildDiscarder(logRotator(numToKeepStr: '30'))
        timeout(time: 45, unit: 'MINUTES')
        disableConcurrentBuilds()
    }

    stages {
        stage('Checkout') {
            steps { checkout scm }
        }
        stage('Build & Unit Test') {
            steps {
                sh './gradlew :order-service:clean :order-service:bootJar :order-service:test'
            }
        }
        stage('SonarQube Analysis') {
            steps { withSonarQubeEnv('SonarEnterprise') { sh './gradlew sonar' } }
        }
        stage('Security Scans') {
            parallel {
                stage('Secret Scan')     { steps { sh 'gitleaks detect --source .' } }
                stage('Dependency Scan') { steps { sh 'dependency-check --scan order-service' } }
                stage('SAST')            { steps { sh 'semgrep --config p/java' } }
            }
        }
        stage('Docker Build & Scan') {
            steps {
                script {
                    def tag = "${env.GIT_COMMIT.take(7)}"
                    sh "docker build -t ${REGISTRY}/${SERVICE}:${tag} order-service/"
                    sh "trivy image --severity HIGH,CRITICAL --exit-code 1 ${REGISTRY}/${SERVICE}:${tag}"
                }
            }
        }
        stage('Push to Registry') {
            steps {
                sh 'cosign sign --key kms://... ${REGISTRY}/${SERVICE}:${tag}'
                sh 'docker push ${REGISTRY}/${SERVICE}:${tag}'
            }
        }
        stage('Deploy Staging') {
            when { branch 'release/*' }
            steps {
                sh """
                  helm upgrade --install ${SERVICE} ./helm/${SERVICE} \
                    --namespace staging \
                    --set image.tag=${tag} \
                    --kube-context staging-cluster
                """
            }
        }
        stage('Integration Tests') {
            steps { sh 'k6 run tests/order-smoke.js' }
        }
        stage('Production Approval') {
            when { branch 'main' }
            steps { timeout(time: 24, unit: 'HOURS') { input message: 'Deploy to PROD?' } }
        }
        stage('Deploy Production') {
            when { branch 'main' }
            steps {
                sh """
                  helm upgrade --install ${SERVICE} ./helm/${SERVICE} \
                    --namespace production \
                    --set image.tag=${tag} \
                    --atomic --timeout 10m
                """
            }
        }
    }

    post {
        failure { slackSend channel: '#releases', message: "FAILED: ${env.JOB_NAME} #${env.BUILD_NUMBER}" }
        success { slackSend channel: '#releases', message: "SUCCESS: ${SERVICE} → ${env.KUBE_CONTEXT}" }
    }
}
```

### 3.3 How code moves: developer commit → production

```mermaid
flowchart TD
    A["Developer pushes\nto feature branch"] --> B["PR → develop\nPR checks run"]
    B --> C["Merge to release/2.4\nRC pipeline"]
    C --> D["Image in registry\nSHA tagged"]
    D --> E["Deploy STAGING\nHelm upgrade"]
    E --> F{"Smoke + integration\npass?"}
    F -- No --> G["Fix → new RC"]
    G --> C
    F -- Yes --> H["CAB approval"]
    H --> I["Merge to main\nPROD pipeline"]
    I --> J["Promote SAME digest\nto production"]
    J --> K["Post-deploy monitors\n15–30 min watch"]
```

> **Architect note:** Production must deploy the **exact image digest** validated in staging — not a rebuild from source. Rebuilds introduce non-determinism.

### 3.4 Jenkins agents & credentials

| Component | Purpose |
|-----------|---------|
| **Jenkins controller** | Orchestrates pipeline; stores credentials in Vault/KMS-backed store |
| **Build agents** | Ephemeral K8s pods or VM agents with Docker, JDK 17, kubectl, oc |
| **Shared libraries** | Reusable `deployToK8s()`, `scanImage()`, `notifySlack()` Groovy |
| **Credential bindings** | `kubeconfig`, registry pull secret, Sonar token — never in Git |

---

## 4. Security Controls in the Pipeline

### 4.1 Security toolchain map

```mermaid
flowchart TB
    subgraph shift_left ["Shift-Left — Jenkins Pipeline"]
        GS["Gitleaks / TruffleHog\nSecret scanning"]
        DC["OWASP Dependency-Check\nSCA"]
        SQ["SonarQube SAST"]
        SG["Semgrep / CodeQL"]
        TRI["Trivy / Grype\nContainer scan"]
        COS["Cosign / Notary\nImage signing"]
        CHK["Checkov / kube-score\nIaC scan"]
    end

    subgraph runtime ["Runtime / Post-Deploy"]
        DAST["OWASP ZAP / Burp CI\nDAST on staging"]
        POL["OPA / Kyverno\nAdmission policies"]
        FAL["Falco\nRuntime threats"]
    end

    GS --> DC --> SQ --> TRI --> COS
    CHK --> POL
    DAST --> POL
```

### 4.2 Tooling by control type

| Control | Tools (examples) | Jenkins integration | Blocks deploy on failure? |
|---------|------------------|---------------------|---------------------------|
| **Secret scanning** | Gitleaks, TruffleHog, GitGuardian | Stage in PR + main pipeline | **Yes** — hard fail |
| **Dependency vulnerabilities (SCA)** | OWASP Dependency-Check, Snyk, Mend | Gradle plugin + report gate | **Yes** for Critical/High |
| **Container image scan** | Trivy, Grype, Clair, Harbor built-in | Post `docker build` | **Yes** for Critical |
| **SAST** | SonarQube, Semgrep, Checkmarx | Sonar gate on quality profile | **Yes** on new blocker issues |
| **DAST** | OWASP ZAP, Burp Suite CI | Against staging URL post-deploy | **Yes** for Critical findings |
| **IaC security** | Checkov, tfsec, kube-score, Kubesec | Scan `k8s/` Helm before apply | **Yes** on HIGH |
| **Supply chain** | SBOM (Syft), Sigstore Cosign, SLSA provenance | Attach SBOM to registry; verify signature before deploy | **Yes** in prod |
| **Code signing** | Cosign, Notary v2 | Sign image digest; K8s verifies admission | **Yes** in prod |

### 4.3 Common attack vectors & pipeline defenses

| Attack vector | How it enters | Pipeline / platform defense |
|---------------|---------------|----------------------------|
| **SQL Injection** | Unsanitized input in JDBC/JPA queries | SAST (Sonar rules); code review; parameterized queries; WAF at ingress |
| **Cross-Site Scripting (XSS)** | Unescaped output in UI/API | SAST; Content-Security-Policy headers; DAST on staging |
| **Command Injection** | User input passed to `Runtime.exec` / shell | Semgrep rules; ban `ProcessBuilder` in security profile |
| **Dependency vulnerabilities** | Transitive JAR CVEs | OWASP Dependency-Check; renovate bot; pin versions in Gradle lockfile |
| **Exposed secrets** | `.env`, keys in Git history | Gitleaks on every commit; secret manager (Vault) at runtime |
| **Malicious Docker images** | Compromised base image / supply chain | Pin base image digest; Trivy scan; Cosign verify before pull |
| **Insecure K8s configs** | `privileged: true`, hostPath, wide RBAC | Checkov/kube-score in pipeline; OPA/Kyverno admission; Pod Security Standards |
| **JWT / auth bypass** | Missing `@PreAuthorize`, open endpoints | SAST + security integration tests; penetration test gate |
| **Kafka injection** | Untrusted message deserialization | Schema Registry + Avro/JSON schema validation; consumer allowlists |

### 4.4 Secret handling in Jenkins + K8s

```
┌─────────────────────────────────────────────────────────────────┐
│  NEVER: credentials in Jenkinsfile, Dockerfile, or Git          │
│  DO:    Jenkins Credential Binding → inject at runtime          │
│  DO:    K8s Secrets / External Secrets Operator → Vault sync    │
│  DO:    Sealed Secrets / SOPS for encrypted manifests in Git    │
└─────────────────────────────────────────────────────────────────┘
```

| Secret type | Jenkins | Kubernetes |
|-------------|---------|------------|
| DB password | Vault credential | `Secret` + `envFrom` |
| Registry pull | `docker-credentials` | `imagePullSecrets` |
| kubeconfig | File credential (scoped) | RBAC ServiceAccount per pipeline |
| API keys | Masked env vars | External Secrets Operator |

---

## 5. Containerization — Spring Boot to Docker

### 5.1 Build flow (JDK 17 microservice)

```mermaid
flowchart LR
    SRC["Java source\nSpring Boot 3"] --> GRADLE["./gradlew bootJar\nJDK 17"]
    GRADLE --> JAR["order-service-2.4.1.jar\n~80 MB fat JAR"]
    JAR --> DOCKER["docker build"]
    DOCKER --> IMG["Image layers:\n1. JRE base\n2. JAR\n3. non-root user"]
    IMG --> REG["Harbor / ECR"]
```

### 5.2 Multi-stage Dockerfile (enterprise best practice)

```dockerfile
# ── Stage 1: Build ─────────────────────────────────────────────
FROM eclipse-temurin:17-jdk-alpine AS builder
WORKDIR /build
COPY gradlew settings.gradle build.gradle ./
COPY order-service/build.gradle order-service/
RUN ./gradlew :order-service:dependencies --no-daemon
COPY order-service/src order-service/src
RUN ./gradlew :order-service:bootJar --no-daemon -x test

# ── Stage 2: Runtime ─────────────────────────────────────────────
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app

# OCI labels for traceability
LABEL org.opencontainers.image.source="https://git.enterprise.com/ecommerce/order-service"
LABEL org.opencontainers.image.version="2.4.1"

COPY --from=builder /build/order-service/build/libs/*.jar app.jar
RUN chown -R app:app /app
USER app

EXPOSE 8083

# JVM flags for containers (respect cgroup memory)
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:8083/actuator/health/liveness || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```

### 5.3 Dockerfile best practices checklist

| Practice | Why |
|----------|-----|
| **Multi-stage build** | Final image has no JDK/compiler — smaller attack surface |
| **Pin base image digest** | `eclipse-temurin:17-jre-alpine@sha256:...` — reproducible builds |
| **Non-root USER** | Limits container breakout impact |
| **Minimal base (Alpine/distroless)** | Fewer CVEs to patch |
| **No secrets in image** | Use K8s Secrets at runtime |
| **`.dockerignore`** | Exclude `.git`, `build/`, tests — faster builds |
| **HEALTHCHECK / probes** | K8s liveness/readiness align with Actuator |
| **JAVA_OPTS for containers** | `-XX:MaxRAMPercentage` — avoid OOMKilled |
| **Single process** | One JAR per container — microservice rule |

### 5.4 Image registry & tagging strategy

| Tag type | Example | Use |
|----------|---------|-----|
| **Git SHA** | `order-service:abc1234` | Immutable — **deploy this** |
| **Semver** | `order-service:2.4.1` | Human-readable release pointer |
| **Environment** | `order-service:staging-latest` | Convenience — overwrite only in non-prod |
| **Digest** | `@sha256:9f86d08...` | **Production deploy reference** — strongest immutability |

**Enterprise rule:**

```
PROD deploys:  harbor.enterprise.com/ecommerce/order-service@sha256:9f86d08...
NOT:           order-service:latest
```

| Registry | Typical enterprise choice |
|----------|---------------------------|
| Harbor | On-prem, vulnerability scanning built-in |
| AWS ECR | Cloud-native AWS shops |
| Red Hat Quay | OpenShift default |
| Azure ACR | Azure shops |
| Google Artifact Registry | GCP shops |

---

## 6. Kubernetes / OpenShift Deployment Flow

### 6.1 How Jenkins connects to the cluster

```mermaid
flowchart LR
    JEN["Jenkins Agent"] -->|"kubectl / oc CLI\nor Kubernetes Plugin"| API["K8s API Server"]
    API --> NS["Namespace:\nproduction"]
    API --> DEP["Deployments\nServices\nConfigMaps"]
```

| Method | Detail |
|--------|--------|
| **kubeconfig credential** | Scoped RBAC ServiceAccount — `deploy` role in target namespace only |
| **OpenShift `oc`** | Same pattern; Jenkins uses OAuth token or ServiceAccount |
| **Kubernetes Jenkins plugin** | Declarative deploy steps from pipeline |
| **Helm 3** | `helm upgrade --install --atomic` — preferred for multi-resource deploy |
| **GitOps (Argo CD / Flux)** | Jenkins builds image; GitOps syncs manifest — growing enterprise pattern |

**RBAC principle:** Pipeline SA can `patch deployments` in `production` — not `cluster-admin`.

### 6.2 Manifest generation

| Approach | When to use |
|----------|-------------|
| **Helm charts** | Parameterize image tag, replicas, env per environment |
| **Kustomize** | Overlay `staging/` vs `production/` on base manifests |
| **Plain YAML + envsubst** | Simple services; Jenkins replaces `$IMAGE_TAG` |
| **Operator (OLM on OpenShift)** | Complex stateful apps |

**Example Helm values injection from Jenkins:**

```yaml
# helm/order-service/values-prod.yaml
replicaCount: 3
image:
  repository: harbor.enterprise.com/ecommerce/order-service
  tag: "abc1234"          # set by Jenkins from GIT_COMMIT
  pullPolicy: IfNotPresent
resources:
  requests: { cpu: "500m", memory: "512Mi" }
  limits:   { cpu: "1", memory: "768Mi" }
envFrom:
  - configMapRef: { name: order-service-config }
  - secretRef:    { name: order-service-secrets }
```

### 6.3 ConfigMaps & Secrets injection

```mermaid
flowchart TD
    CM["ConfigMap\nnon-secret config"] --> POD["Pod env vars\n/ mounted files"]
    SEC["Secret\nDB password\nKafka creds"] --> POD
    ESO["External Secrets\nOperator"] --> SEC
    VAULT["HashiCorp Vault"] --> ESO
```

| Data | K8s object | Example keys |
|------|------------|--------------|
| Kafka bootstrap URL | ConfigMap | `SPRING_KAFKA_BOOTSTRAP_SERVERS` |
| Oracle JDBC URL (no password) | ConfigMap | `SPRING_DATASOURCE_URL` |
| DB username/password | Secret | `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` |
| JWT signing key | Secret | mounted file or env |
| Feature flags | ConfigMap | `FEATURE_NEW_CHECKOUT=true` |

> **WARNING:** Never commit Secret YAML with plain-text passwords to Git. Use Sealed Secrets, SOPS, or External Secrets Operator.

### 6.4 Rolling deployment (default)

```mermaid
sequenceDiagram
    participant Jen as Jenkins
    participant K8s as K8s Deployment Controller
    participant Old as Pod v1
    participant New as Pod v2

    Jen->>K8s: Update Deployment image → v2
    K8s->>New: Create new ReplicaSet, scale up
    New->>New: Readiness probe /actuator/health/readiness
    New-->>K8s: Ready
    K8s->>Old: Terminate old pods (graceful)
    Old->>Old: SIGTERM → drain connections
```

| Setting | Recommended |
|---------|-------------|
| `strategy.type` | `RollingUpdate` (not `Recreate` for prod) |
| `maxSurge` | `25%` or `1` |
| `maxUnavailable` | `0` for zero-downtime |
| `terminationGracePeriodSeconds` | `30–60` |
| Readiness probe | `/actuator/health/readiness` |
| Liveness probe | `/actuator/health/liveness` |

### 6.5 Blue-green deployment

```
                    ┌─────────────┐
  Traffic ─────────►│  Service    │
                    │  selector   │
                    └──────┬──────┘
                           │
              ┌────────────┴────────────┐
              ▼                         ▼
        ┌───────────┐             ┌───────────┐
        │ BLUE v1   │             │ GREEN v2  │
        │ (live)    │             │ (standby) │
        └───────────┘             └───────────┘

Switch: patch Service selector app=v2  OR  Ingress weight 100% → green
Rollback: patch selector back to blue — instant
```

| Step | Action |
|------|--------|
| 1 | Deploy GREEN alongside BLUE (no traffic) |
| 2 | Run smoke tests against GREEN internal URL |
| 3 | Switch Service selector / Ingress to GREEN |
| 4 | Monitor 15–30 min |
| 5 | Decommission BLUE or keep for instant rollback |

### 6.6 Canary deployment

```mermaid
flowchart LR
    ING["Ingress / Service Mesh\nIstio / OpenShift Route"]
    ING -->|"90% traffic"| V1["order-service v1"]
    ING -->|"10% traffic"| V2["order-service v2"]
```

| Tool | Canary mechanism |
|------|------------------|
| **Istio / Linkerd** | Weighted virtual service |
| **OpenShift Route** | `alternateBackends` with weight |
| **Argo Rollouts** | Automated canary analysis with Prometheus |
| **Flagger** | Progressive traffic shift + metric gates |

**Canary gate example:** Promote 10% → 50% → 100% only if error rate < 0.1% and p95 latency within baseline.

### 6.7 Rollback

| Method | Speed | When |
|--------|-------|------|
| `kubectl rollout undo deployment/order-service` | Fast | Bad image/config in RollingUpdate |
| `helm rollback order-service 47` | Fast | Helm-managed release |
| Switch blue-green selector back | Instant | Blue-green strategy |
| Revert Git + GitOps sync | Minutes | GitOps model |
| **Never rebuild old version ad hoc** | — | Use **same digest** from registry history |

```bash
# Check rollout history
kubectl rollout history deployment/order-service -n production

# Rollback one revision
kubectl rollout undo deployment/order-service -n production

# Rollback to specific revision
kubectl rollout undo deployment/order-service --to-revision=3 -n production
```

---

## 7. Production Deployment Strategies

| Strategy | Downtime | Risk | Complexity | Best for |
|----------|----------|------|------------|----------|
| **Rolling update** | Zero (if probes correct) | Medium — old/new coexist | Low | Default K8s microservices |
| **Blue-green** | Zero | Low — instant switchback | Medium | Major releases, schema changes |
| **Canary** | Zero | Lowest — limited blast radius | High | High-traffic payment/order paths |
| **Feature flags** | Zero | Decouples deploy from release | Medium | UI/API behavior toggles |
| **Recreate** | **Yes** | High | Low | Dev only — **avoid prod** |

### 7.1 Feature flags

```
Deploy v2 code with flag OFF  →  no user impact
Enable flag for 5% users      →  validate
Enable 100%                     →  full release
Disable flag (not rollback deploy) if bug — instant mitigation
```

Tools: LaunchDarkly, Unleash, OpenFeature, ConfigMap toggles (simple cases).

### 7.2 Zero-downtime checklist

- [ ] `maxUnavailable: 0` on Deployment
- [ ] Readiness probe gates traffic until app + DB pool warm
- [ ] PreStop hook: `sleep 5` or graceful shutdown hook
- [ ] PDB (`PodDisruptionBudget`) — min available during node drain
- [ ] Database migrations backward-compatible (expand-contract pattern)
- [ ] Kafka consumers use compatible schema evolution

---

## 8. Observability & Monitoring After Deploy

### 8.1 Verification stack

```mermaid
flowchart TB
    APP["Spring Boot\nActuator /metrics"] --> PROM["Prometheus\nscrape"]
    PROM --> GRAF["Grafana\ndashboards"]
    APP --> OTEL["OpenTelemetry\nCollector"]
    OTEL --> TRACE["Jaeger / Tempo\ntraces"]
    APP --> LOG["JSON logs\nstdout"]
    LOG --> FLU["Fluent Bit / Filebeat"]
    FLU --> ELK["Elasticsearch\nLogstash Kibana"]
    K8S["K8s Events"] --> GRAF
    PROM --> AM["Alertmanager\nPagerDuty / Slack"]
```

### 8.2 Post-deploy health verification

| Check | Tool | Pass criteria |
|-------|------|---------------|
| Pod ready | `kubectl get pods` | `READY 1/1`, no CrashLoopBackOff |
| Readiness | Actuator `/actuator/health/readiness` | `{"status":"UP"}` |
| Liveness | `/actuator/health/liveness` | UP — not flapping |
| Smoke test | Jenkins / Postman | Critical APIs return 2xx |
| Golden signals | Grafana | Latency, traffic, errors, saturation normal |
| Kafka lag | Burrow / Kafka exporter | Consumer lag < threshold |
| DB connections | Prometheus `hikaricp.connections.active` | Below pool max; no pending |

### 8.3 Prometheus metrics (Spring Boot)

```yaml
# application.yml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  metrics:
    export:
      prometheus:
        enabled: true
```

| Metric | Alert if |
|--------|----------|
| `http_server_requests_seconds` p95 | > 2× baseline 5 min |
| `jvm_memory_used_bytes` | > 85% heap |
| `hikaricp_connections_pending` | > 0 for 2 min |
| `resilience4j_circuitbreaker_state` | OPEN |
| `kafka_consumer_lag` | > 1000 messages |

### 8.4 Grafana dashboards (minimum panels)

1. Request rate + error rate (RED method)
2. JVM heap + GC pause
3. HikariCP active / pending / acquire time
4. Pod CPU / memory vs limits
5. Kafka consumer lag by group
6. Deployment annotation overlay (mark deploy time)

### 8.5 ELK Stack — log monitoring

| Component | Role |
|-----------|------|
| **Elasticsearch** | Store and index logs |
| **Logstash / Fluent Bit** | Collect pod stdout from nodes |
| **Kibana** | Search, dashboards, alert rules |

**Structured logging (JSON):**

```json
{"timestamp":"2026-06-07T10:00:00Z","level":"ERROR","service":"order-service","traceId":"abc123","message":"Payment failed","orderId":1001}
```

**Support query in Kibana:** `service:order-service AND level:ERROR AND @timestamp:[now-15m TO now]`

### 8.6 OpenTelemetry

| Signal | Use |
|--------|-----|
| **Traces** | Follow request: API Gateway → order-service → Kafka → payment-service |
| **Metrics** | Export to Prometheus or OTLP backend |
| **Logs** | Correlate with traceId/spanId |

Spring Boot 3: `micrometer-tracing-bridge-otel` + OTel Java agent or SDK.

### 8.7 Kubernetes Events

```bash
kubectl get events -n production --sort-by='.lastTimestamp'
kubectl describe pod order-service-xxx -n production
```

| Event | Meaning |
|-------|---------|
| `FailedScheduling` | Insufficient CPU/memory on nodes |
| `BackOff` | Container crash — check logs |
| `Unhealthy` | Probe failing — app not ready |
| `PullImageBackOff` | Wrong tag or registry auth |

### 8.8 Alert routing

```
Prometheus alert → Alertmanager → route by severity
  CRITICAL → PagerDuty (wake on-call)
  WARNING  → Slack #production-alerts
  INFO     → ticket system
```

**Post-deploy watch window:** 15–30 minutes elevated monitoring after prod deploy.

---

## 9. Real-World Enterprise Scenario Walkthrough

### 9.1 System landscape

| Component | Technology | Namespace |
|-----------|------------|-----------|
| Order Service | Spring Boot 3, JDK 17, Oracle JDBC | `production` |
| Payment Service | Spring Boot 3, PCI-sensitive | `production` |
| Inventory Service | Spring Boot 3, Oracle | `production` |
| Invoice Service | Spring Boot 3, Oracle | `production` |
| Messaging | Apache Kafka (3 brokers) | `kafka` |
| Database | Oracle RAC | External managed |
| Orchestration | OpenShift 4.x | 3 worker nodes |
| CI/CD | Jenkins + Harbor registry | `jenkins` namespace |

**Release:** `order-service` v2.4.1 — new order validation + Kafka schema v2.

### 9.2 Timeline: commit → production (Tuesday 10:00 AM release window)

```mermaid
gantt
    title Release RC-2.4.1 Timeline
    dateFormat HH:mm
    axisFormat %H:%M

    section Pipeline
    Checkout Build Test     :a1, 08:00, 12m
    Security scans          :a2, after a1, 8m
    Docker build scan push  :a3, after a2, 10m
    Deploy staging          :a4, after a3, 5m
    Integration tests       :a5, after a4, 15m

    section Gates
    QA sign-off             :b1, after a5, 20m
    CAB approval            :b2, after b1, 30m

    section Production
    Deploy canary 10%       :c1, 10:00, 10m
    Monitor promote 100%    :c2, after c1, 20m
    Post-deploy watch       :c3, after c2, 30m
```

### 9.3 Step-by-step narrative

#### Phase 1 — Developer commit (Monday 14:00)

1. Developer merges `feature/order-validation` → `release/2.4.1`
2. Bitbucket/GitLab webhook triggers Jenkins job `ecommerce/order-service/rc`

#### Phase 2 — Build & test (14:01–14:12)

| Step | Internal action | Result |
|------|-----------------|--------|
| Checkout | Clone `release/2.4.1` @ commit `f8a2c1d` | Clean workspace |
| Gradle build | `./gradlew bootJar` JDK 17 | JAR `order-service-2.4.1.jar` |
| Unit tests | 847 tests, JaCoCo 82% coverage | PASS |
| SonarQube | 0 new blockers, 0 new vulnerabilities | PASS |

#### Phase 3 — Security scanning (14:12–14:20)

| Scan | Finding | Action |
|------|---------|--------|
| Gitleaks | None | PASS |
| OWASP Dependency-Check | 1 Medium in transitive lib | Accepted — not exploitable; ticket SEC-441 |
| Semgrep SAST | None | PASS |
| Checkov on Helm chart | Warning: missing CPU limit | Fixed in chart before prod |

#### Phase 4 — Container build & publish (14:20–14:30)

```
docker build → harbor.enterprise.com/ecommerce/order-service:f8a2c1d
trivy scan   → 0 Critical, 0 High
cosign sign  → signature stored
docker push  → digest sha256:9f86d08...
sbom attach  → Syft CycloneDX JSON
```

#### Phase 5 — Deploy staging (14:30–14:35)

```bash
helm upgrade --install order-service ./helm/order-service \
  --namespace staging \
  --set image.digest=sha256:9f86d08... \
  --atomic --timeout 10m
```

- ConfigMap: Kafka brokers, Oracle TNS staging URL
- Secret: Oracle credentials from Vault via External Secrets
- Rolling update: 2 replicas, `maxUnavailable: 0`

#### Phase 6 — Integration & contract tests (14:35–14:50)

| Test | Validates |
|------|-----------|
| Postman smoke | `POST /api/orders` → 201 |
| k6 load | 100 RPS, p95 < 500 ms |
| Kafka schema | Avro compatibility BACKWARD with payment consumer |
| Payment stub | Payment service mock accepts new order event |

**Architect gate:** Kafka schema registered in Schema Registry before prod deploy.

#### Phase 7 — Approvals (14:50–15:30)

| Gate | Approver | Checklist |
|------|----------|-----------|
| QA sign-off | QA Lead | All test cases pass; no Sev-1/2 open |
| Security | AppSec | Scans reviewed; SBOM archived |
| CAB | Change board | Rollback plan documented; on-call confirmed |

Jenkins `input` step unblocks production stage.

#### Phase 8 — Production canary (Tuesday 10:00)

OpenShift Route + Istio: **10% traffic** to v2.4.1, 90% to v2.4.0.

| Metric (10 min) | Baseline | Canary | Decision |
|-----------------|----------|--------|----------|
| Error rate | 0.05% | 0.04% | OK |
| p95 latency | 210 ms | 225 ms | OK |
| Kafka lag | 12 | 15 | OK |
| Oracle conn pool pending | 0 | 0 | OK |

**Promote:** 50% → 100% over 20 minutes (Flagger automated).

#### Phase 9 — Production support watch (10:30–11:00)

| Activity | Tool |
|----------|------|
| Dashboard review | Grafana — order-service row |
| Log scan | Kibana — ERROR count vs baseline |
| Trace sampling | Jaeger — slow traces on `POST /api/orders` |
| On-call standby | PagerDuty — no pages |

### 9.4 Rollback scenario (if canary fails)

**Symptom at 10:12:** Error rate on canary jumps to 2.5% — Kafka deserialization failure.

| Role | Action |
|------|--------|
| **Support** | Page DevOps; declare SEV-2 incident |
| **DevOps** | `kubectl argo rollouts abort` OR route weight 100% → v2.4.0 |
| **Architect** | Root cause: schema v2 not compatible — consumer not deployed |
| **DevOps** | Rollback complete in **< 2 minutes** (traffic shift) |
| **Post-incident** | Fix forward: deploy payment consumer first, then retry order-service |

### 9.5 Multi-service deploy order (same release train)

When Order, Payment, Inventory, Invoice release together:

```
1. Inventory Service   (no downstream dependency)
2. Payment Service     (Kafka consumer update)
3. Order Service       (publishes new event shape)
4. Invoice Service     (reads payment events)
5. Smoke E2E: register → order → pay → invoice
```

> **Architect rule:** Deploy **consumers before producers** when schema changes, or use backward-compatible schemas.

---

## 10. Production Troubleshooting Playbook

### 10.1 Deploy failed — decision tree

```mermaid
flowchart TD
    D["Deploy failed"] --> Q1{"Image pull\nerror?"}
    Q1 -- Yes --> A1["Check tag/digest\nimagePullSecrets\nHarbor auth"]
    Q1 -- No --> Q2{"CrashLoopBackOff?"}
    Q2 -- Yes --> A2["kubectl logs --previous\nCheck Oracle URL\nKafka connect\nOOMKilled"]
    Q2 -- No --> Q3{"Readiness probe\nfailing?"}
    Q3 -- Yes --> A3["Check /actuator/health\nDB pool pending\ninit container"]
    Q3 -- No --> Q4{"Helm atomic\nrollback?"}
    Q4 -- Yes --> A4["helm rollback\nInvestigate values diff"]
```

### 10.2 Common post-deploy incidents

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| `ImagePullBackOff` | Wrong digest; registry ACL | Fix tag; refresh pull secret |
| `OOMKilled` | JVM heap > container limit | Raise memory limit or `-XX:MaxRAMPercentage` |
| Readiness never UP | Oracle down; pool timeout | Check DB; Hikari pending metric |
| 503 from Ingress | No ready endpoints | Readiness probe path wrong |
| Kafka `SerializationException` | Schema mismatch | Rollback; fix Schema Registry |
| Spike in 401 after deploy | Auth config drift | Compare ConfigMap/Secret versions |
| High latency post-deploy | Cold JVM + empty cache | Warmup job; expect temporary spike |

### 10.3 Support runbook commands

```bash
# Pod status
kubectl get pods -n production -l app=order-service
kubectl describe pod -n production -l app=order-service
kubectl logs -n production -l app=order-service --tail=200

# Rollout status
kubectl rollout status deployment/order-service -n production

# Events
kubectl get events -n production --field-selector involvedObject.name=order-service

# Rollback
kubectl rollout undo deployment/order-service -n production
```

---

## 11. Quick Reference Cards

### 11.1 Pipeline stage checklist

```
┌──────────────────────────────────────────────────────────────────┐
│  BUILD     checkout → gradle bootJar → unit test                 │
│  QUALITY   SonarQube → coverage gate                             │
│  SECURITY  secrets → SCA → SAST → docker scan → sign → SBOM      │
│  PUBLISH   push digest-tagged image to Harbor                    │
│  DEPLOY    helm upgrade --atomic → smoke → integration           │
│  APPROVE   QA + Security + CAB manual gate                       │
│  PROD      same digest → canary → promote → 30 min watch         │
│  ROLLBACK  traffic shift OR kubectl rollout undo                 │
└──────────────────────────────────────────────────────────────────┘
```

### 11.2 Security scan summary

| Layer | Tool | Fail build on |
|-------|------|---------------|
| Secrets | Gitleaks | Any leak |
| Dependencies | OWASP DC | Critical/High CVE |
| Code | SonarQube + Semgrep | Blocker issues |
| Container | Trivy | Critical CVE |
| Manifests | Checkov | High misconfig |
| Runtime | Kyverno/OPA | Privileged pods, `:latest` tag |

### 11.3 Deployment strategy picker

| Situation | Strategy |
|-----------|----------|
| Routine bugfix | Rolling update |
| Major DB migration | Blue-green |
| Payment / order path | Canary + metric gates |
| Toggle UI behavior | Feature flag |
| Dev / test cluster | Rolling (Recreate OK) |

### 11.4 Observability after deploy

| Signal | Tool | First check |
|--------|------|-------------|
| Health | Actuator + K8s probes | Pods 1/1 Ready |
| Metrics | Prometheus + Grafana | Error rate, p95 |
| Logs | ELK / Kibana | ERROR spike |
| Traces | OpenTelemetry + Jaeger | Slow spans |
| Events | kubectl get events | BackOff, Unhealthy |
| Alerts | Alertmanager | Page on CRITICAL only |

---

## Related documents in this repository

| Document | Relationship |
|----------|--------------|
| [`KUBERNETES_DEPLOYMENT_GUIDE.md`](../KUBERNETES_DEPLOYMENT_GUIDE.md) | Manual K8s deploy today (no Jenkins yet) |
| [`k8s/`](../k8s/) | Deployment manifests — target for Helm/Checkov |
| [`OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md`](../OBSERVABILITY_HELM_IMPLEMENTATION_PLAN.md) | Prometheus/Grafana setup |
| [`RoadMap.md`](../RoadMap.md) | CI/CD listed as planned — Week 3 pipeline |
| [`SECURITY_IMPLEMENTATION_PLAN.md`](../SECURITY_IMPLEMENTATION_PLAN.md) | Runtime security complements pipeline SAST/DAST |
| [`DATABASE_CONNECTION_POOL_GUIDE.md`](DATABASE_CONNECTION_POOL_GUIDE.md) | Post-deploy HikariCP metrics |

---

*Document version: 1.0 — June 2026. Enterprise reference guide; adapt tool names and URLs to your organization.*
