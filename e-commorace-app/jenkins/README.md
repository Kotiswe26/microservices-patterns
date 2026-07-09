# Jenkins CI/CD — Quick Start

Pipeline builds **all 11 backend services + Angular UI**, then deploys to Kubernetes.

## Prerequisites

| Tool | Purpose |
|------|---------|
| Docker Desktop | Build images; Jenkins uses `/var/run/docker.sock` |
| kind cluster `e-commerce` | Local K8s target — run `.\scripts\kind-setup.ps1` |
| kubectl | Deploy manifests |
| Jenkins (optional local) | `.\scripts\jenkins-start.ps1` → http://localhost:8088 |

After kind is running, wire Jenkins to the cluster:

```powershell
.\scripts\jenkins-fix-kubeconfig.ps1
docker compose -f docker-compose.jenkins.yml restart jenkins
```

## Start Jenkins

```powershell
.\scripts\jenkins-start.ps1
```

Initial admin password:

```powershell
docker exec jenkins cat /var/jenkins_home/secrets/initialAdminPassword
```

## Create the pipeline job

1. Open http://localhost:8088
2. **New Item** → name: `e-commerce-deploy` → **Pipeline** → OK
3. **Pipeline** section:
   - Definition: **Pipeline script from SCM**
   - SCM: **Git**
   - Repository URL: your repo URL (or use **Pipeline script** and paste `Jenkinsfile` for local testing)
   - Script Path: `Jenkinsfile`
4. Save → **Build with Parameters**

## Pipeline parameters

| Parameter | Default | Description |
|-----------|---------|-------------|
| `DEPLOY_TARGET` | `kind` | `kind` \| `registry` \| `build-only` |
| `IMAGE_TAG` | (auto) | `{BUILD_NUMBER}-{git-sha}` when empty |
| `DOCKER_REGISTRY` | `localhost:5000/ecommerce` | Used in `registry` mode |
| `REGISTRY_REQUIRES_LOGIN` | false | Enable + add credential `docker-registry-credentials` |
| `KIND_CLUSTER` | `e-commerce` | kind cluster name |
| `KUBE_NAMESPACE` | `e-commerce` | K8s namespace |
| `RUN_TESTS` | true | `./gradlew test` |
| `RUN_SMOKE_TESTS` | true | Post-deploy health checks |

## Pipeline stages

```
Checkout → Prepare → Unit Tests → Build Images
  → [Push Registry | Load kind] → Deploy K8s → Smoke Tests
```

### Scripts (callable standalone)

| Script | Purpose |
|--------|---------|
| `scripts/jenkins-build-images.sh` | Gradle bootJar + docker build all services |
| `scripts/jenkins-load-kind-images.sh` | `kind load docker-image` for all tags |
| `scripts/jenkins-push-registry.sh` | Tag + push to registry |
| `scripts/jenkins-k8s-deploy.sh` | Full ordered K8s deploy with image tag |
| `scripts/jenkins-smoke-test.sh` | Verify deployments + gateway health |
| `scripts/jenkins-run-tests.sh` | Gradle test all modules |

## Manual deploy (without Jenkins)

```powershell
.\scripts\kind-setup.ps1
.\scripts\kind-load-images.ps1 1.0.0
cd k8s
.\deploy.ps1
```

## Registry mode (staging/prod)

1. Set `DEPLOY_TARGET=registry`
2. Set `DOCKER_REGISTRY=harbor.example.com/ecommerce`
3. Add Jenkins credential **ID** `docker-registry-credentials` (username/password)
4. Set `REGISTRY_REQUIRES_LOGIN=true`
5. Ensure K8s has `imagePullSecrets` for your registry

## Troubleshooting

| Issue | Fix |
|-------|-----|
| Jenkins cannot reach cluster | Re-run `jenkins-fix-kubeconfig.ps1`; restart Jenkins |
| `kind load` fails | Confirm kind cluster exists; Docker socket mounted in Jenkins container |
| Pods `ImagePullBackOff` | Run `kind load` or push to registry; tag must match deploy script |
| Gradle OOM in Jenkins | Increase Jenkins container memory in Docker Desktop |

See also: [`docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md`](../docs/CI_CD_JENKINS_KUBERNETES_GUIDE.md)
