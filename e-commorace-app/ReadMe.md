# E-Commerce Platform — Local run (Minikube)

## Quick start (one command)

1. Start **Docker Desktop**
2. From this folder run:

```powershell
.\start.ps1
```

Or double-click **`start.bat`**

## Stop

```powershell
.\stop.ps1
```

Or double-click **`stop.bat`**

Stop Minikube too:

```powershell
.\stop.ps1 -Minikube
```

## What `start.ps1` does

- Starts Minikube (if stopped)
- Deploys MySQL, Redis, Kafka, Zookeeper, Zipkin, all microservices, API Gateway
- Resets Kafka + Zookeeper (avoids cluster-id / session errors after reboot)
- Port-forwards all services to localhost

## Testing URLs

| Service | URL |
|---------|-----|
| API Gateway | http://localhost:8080 |
| User service | http://localhost:8081 |
| MySQL (DBeaver) | `localhost:3307` — user `root` / password `root` |
| Zipkin | http://localhost:9411 |

Postman collection: `docs\functional-flows\01-user-registration.postman_collection.json`

## Optional

```powershell
.\start.ps1 -BuildImages       # rebuild all Docker images in Minikube
.\start.ps1 -PortForwardOnly   # cluster already running; only port-forwards
.\build-images-local.ps1       # build images only
```

## Kafka still failing?

```powershell
kubectl scale deployment kafka -n e-commerce --replicas=0
kubectl delete pod -n e-commerce -l app=zookeeper
kubectl wait -n e-commerce --for=condition=ready pod -l app=zookeeper --timeout=120s
kubectl scale deployment kafka -n e-commerce --replicas=1
```

## Check pods

```powershell
kubectl get pods -n e-commerce
kubectl logs -n e-commerce -l app=kafka --tail=30
```
