# Remote Debugging — Kubernetes + IntelliJ / VS Code

Debug Spring Boot microservices **running inside Minikube/Kubernetes** from your IDE. This guide covers setup, IntelliJ, then VS Code, in order.

---

## What you are doing

```text
[IntelliJ / VS Code]  --attach-->  localhost:5005
                                      ^
                          kubectl port-forward
                                      ^
                          [Pod: user-service :5005 JDWP]
                                      ^
                          breakpoints hit in YOUR source code
```

The app runs in the cluster with the **Java Debug Wire Protocol (JDWP)** enabled. Your IDE attaches to a forwarded debug port on `localhost`.

---

## Prerequisites

| Requirement | Check |
|-------------|--------|
| Cluster running, pods `Running` | `kubectl get pods -n e-commerce` |
| Service source code on your machine | Same branch as deployed image (or close) |
| JDK 17 on your PC (for IDE) | `java -version` |
| `kubectl` configured | `kubectl cluster-info` |
| One service to debug at a time | e.g. `inventory-service` |

**Important:** Remote debugging matches **source ↔ deployed JAR version**. If the image is old, rebuild and redeploy before debugging, or line numbers may not align.

---

## Debug ports (one per service)

Use a **unique JDWP port** per service inside the container:

| Service | HTTP port | JDWP debug port |
|---------|-----------|-----------------|
| api-gateway | 8080 | 5000 |
| user-service | 8081 | 5001 |
| cart-service | 8082 | 5002 |
| order-service | 8083 | 5003 |
| payment-service | 8084 | 5004 |
| invoice-service | 8085 | 5005 |
| inventory-service | 8086 | 5006 |
| delivery-service | 8087 | 5007 |

Example below uses **inventory-service** → JDWP **5006**, HTTP **8086**.

---

## Step 0 — Enable JDWP on the pod (required once per debug session)

Default images start with `java -jar app.jar` only — **no debug agent**. Enable debug with a **rolling patch** (no permanent file change required).

### 0.1 Enable JDWP on the deployment (inventory-service example)

Replace `inventory-service` and `5006` if you debug another service (see table above).

**Option A — recommended (`kubectl set env`, keeps existing env vars):**

```powershell
kubectl set env deployment/inventory-service -n e-commerce `
  JAVA_TOOL_OPTIONS="-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5006"
```

**Option B — edit in YAML (if you prefer Git-tracked manifests):**

Add under the container spec in `k8s/inventory-service-deployment.yaml`:

```yaml
env:
  - name: JAVA_TOOL_OPTIONS
    value: "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5006"
ports:
  - containerPort: 8086
  - containerPort: 5006
    name: jdwp
```

Then `kubectl apply -f k8s/inventory-service-deployment.yaml` and rebuild/redeploy only if you changed the image.

**What this does:**

| Setting | Meaning |
|---------|---------|
| `JAVA_TOOL_OPTIONS` | JVM picks up JDWP before `-jar` |
| `server=y` | Pod listens for debugger (IDE connects to it) |
| `suspend=n` | App starts without waiting (probes still work). Use `suspend=y` only if you must break on first line of `main` |
| `address=*:5006` | Listen on all interfaces inside the pod |

### 0.2 Wait for the new pod

```powershell
kubectl rollout status deployment/inventory-service -n e-commerce --timeout=300s
kubectl get pods -l app=inventory-service -n e-commerce
```

### 0.3 Port-forward the debug port

Keep this terminal **open** while debugging:

```powershell
kubectl port-forward deployment/inventory-service 5006:5006 -n e-commerce
```

### 0.4 (Optional) Port-forward HTTP to call APIs

Another terminal:

```powershell
# Direct to service
kubectl port-forward deployment/inventory-service 8086:8086 -n e-commerce

# Or via gateway (business path)
kubectl port-forward svc/api-gateway 8080:8080 -n e-commerce
```

### 0.5 Verify JDWP is listening

After port-forward on 5006, the IDE attach will confirm. If attach fails, check:

```powershell
kubectl logs deployment/inventory-service -n e-commerce --tail=30
```

Look for JDWP / listening messages; no crash on startup.

### 0.6 Remove debug when finished (recommended)

```powershell
kubectl set env deployment/inventory-service JAVA_TOOL_OPTIONS- -n e-commerce
kubectl rollout restart deployment/inventory-service -n e-commerce
```

Do not leave JDWP enabled in shared or production clusters.

---

## Part 1 — IntelliJ IDEA

### 1.1 Open the project

1. **File → Open** → select repo root `e-commorace-app` (Gradle multi-module).
2. Wait for Gradle import to finish.
3. Open the module you debug, e.g. `inventory-service/src/main/java/...`.

### 1.2 Create Remote JVM Debug configuration

1. **Run → Edit Configurations…**
2. Click **+** → **Remote JVM Debug**.
3. Set:

| Field | Value (inventory example) |
|-------|---------------------------|
| Name | `K8s inventory-service` |
| Debugger mode | **Attach to remote JVM** |
| Host | `localhost` |
| Port | `5006` (JDWP port from table) |
| Use module classpath | `inventory-service` |

4. **Apply → OK**

### 1.3 Set breakpoints

1. Open e.g. `InventoryController.java` or `InventoryService.java`.
2. Click the gutter left of a line → red dot (e.g. `createProduct` method).
3. Breakpoints work only in code that **exists in the running JAR**.

### 1.4 Attach the debugger

1. Ensure **Step 0.3** port-forward is running (`5006:5006`).
2. Select **K8s inventory-service** in the run configuration dropdown.
3. Click **Debug** (bug icon) — not Run.
4. Debug tool window should show **Connected to the target VM**.

If it fails:

- Port-forward not running or wrong port
- Pod not patched with `JAVA_TOOL_OPTIONS`
- Firewall blocking `localhost:5006`

### 1.5 Trigger code under the breakpoint

**Direct service:**

```http
POST http://localhost:8086/api/inventory/products
Content-Type: application/json

{
  "sku": "DEBUG-001",
  "name": "Debug Test",
  "price": 99.99,
  "quantity": 10,
  "reorderThreshold": 2
}
```

**Via gateway:**

```http
POST http://localhost:8080/api/inventory/products
```
(same body; gateway port-forward on 8080)

Postman: import `api-collection.json`, use folder **03 - Inventory Service**.

### 1.6 When execution stops at a breakpoint

| Action | Shortcut (Windows) |
|--------|---------------------|
| Step over | F8 |
| Step into | F7 |
| Resume | F9 |
| Evaluate expression | Alt+F8 |
| View variables | Variables pane |

### 1.7 Disconnect

1. Click **Stop** on the debug session (red square).
2. Close port-forward terminals or Ctrl+C.
3. Remove JDWP from deployment (Step 0.6) when done.

### IntelliJ tips

- Debug **one service** per configuration; use a separate Remote config per JDWP port.
- If breakpoints stay gray: **Run → View Breakpoints** → disable "Suspend: All" issues; check source matches deployed build.
- For gateway flow, breakpoints in **gateway** need a separate attach on port **5000** and patch on `api-gateway`.

---

## Part 2 — Visual Studio Code

Complete IntelliJ flow first; VS Code uses the same port-forward and JDWP patch.

### 2.1 Extensions

Install:

- **Extension Pack for Java** (Microsoft), or at minimum **Language Support for Java**
- Optional: **Spring Boot Extension Pack**

Reload VS Code after install.

### 2.2 Open the workspace

1. **File → Open Folder** → `e-commorace-app`.
2. Trust the workspace if prompted.
3. Wait for Java project import (status bar: "Loading..." then ready).

### 2.3 Create launch configuration

1. **Run and Debug** sidebar (Ctrl+Shift+D).
2. **create a launch.json file** → **Java**.
3. Or edit `.vscode/launch.json` manually.

Add a configuration (inventory example):

```json
{
  "version": "0.2.0",
  "configurations": [
    {
      "type": "java",
      "name": "Attach K8s inventory-service",
      "request": "attach",
      "hostName": "localhost",
      "port": 5006,
      "projectName": "inventory-service"
    }
  ]
}
```

| Field | Meaning |
|-------|---------|
| `request` | `attach` — connect to already running JVM in pod |
| `port` | Same as JDWP port-forward local side (`5006`) |
| `projectName` | Gradle module name for source lookup |

For other services, duplicate the block and change `name`, `port`, and `projectName` (see debug port table).

### 2.4 Set breakpoints

1. Open `inventory-service/src/main/java/.../InventoryController.java`.
2. Click left of line number → red dot.
3. **Breakpoints** view lists active breakpoints.

### 2.5 Start port-forward (if not already)

Terminal in VS Code or PowerShell:

```powershell
kubectl port-forward deployment/inventory-service 5006:5006 -n e-commerce
```

### 2.6 Attach debugger

1. **Run and Debug** → select **Attach K8s inventory-service**.
2. Press **F5** or green **Start Debugging**.
3. Status bar turns orange; **Debug Console** shows attach success.

### 2.7 Trigger the breakpoint

Same as IntelliJ Step 1.5 — Postman or curl to `8086` or `8080` (gateway).

### 2.8 While paused

| Action | Shortcut |
|--------|----------|
| Continue | F5 |
| Step over | F10 |
| Step into | F11 |
| Step out | Shift+F11 |
| Debug Console | Evaluate expressions |

### 2.9 Stop debugging

1. **Shift+F5** (Stop) or red square in debug toolbar.
2. End port-forward (Ctrl+C).
3. Remove `JAVA_TOOL_OPTIONS` from deployment (Step 0.6).

### VS Code tips

- If `projectName` is wrong, Java may not resolve sources — check **Java Projects** explorer for module name.
- Use **Java: Clean Java Language Server Workspace** if breakpoints do not bind.
- `launch.json` can live in `.vscode/` — add `.vscode/launch.json` to git only if the team agrees (often gitignored).

---

## End-to-end checklist (either IDE)

| Step | Done |
|------|------|
| Pod `Running` | ☐ |
| `JAVA_TOOL_OPTIONS` JDWP patch applied | ☐ |
| `kubectl port-forward ... JDWP port` | ☐ |
| HTTP port-forward (8080 or 808X) | ☐ |
| IDE attach **Connected** | ☐ |
| Breakpoint set in correct module | ☐ |
| API request sent | ☐ |
| Execution paused at breakpoint | ☐ |
| JDWP removed after session | ☐ |

---

## Troubleshooting

| Problem | Likely cause | Fix |
|---------|--------------|-----|
| `Connection refused` on attach | Port-forward not running or wrong port | Re-run forward; match IDE port to table |
| Attach OK, never hits breakpoint | Wrong module / old image / wrong path | Rebuild image; break on controller method first |
| Pod `CrashLoopBackOff` after patch | Typo in JSON patch; `suspend=y` + slow startup | Fix patch; use `suspend=n`; widen startupProbe |
| Breakpoints grey in IDE | Source ≠ deployed JAR | `gradle :service:bootJar`, rebuild image, redeploy |
| Timeout on API during debug | Paused on breakpoint | Press Resume (F9 / F5) in IDE |
| Debug gateway + service | Need **two** attaches | Patch + forward 5000 and 5006; two IDE configs |
| Only JRE in Docker image | JDWP still works for attach | Breakpoints OK; no hot-swap without JDWP extensions |

---

## Alternative: debug locally (no JDWP in cluster)

Often faster for everyday development:

1. Port-forward **MySQL, Redis, Kafka** only.
2. Run `InventoryServiceApplication` from IDE with **Debug** (normal local run).
3. Point env at `localhost:3306`, `localhost:6379`, `localhost:9092`.

See conversation in project docs; no cluster patch needed.

---

## Security note

- JDWP allows **full code execution** in the JVM — never expose debug ports on public networks.
- Use only on **local Minikube** or isolated dev clusters.
- Remove `JAVA_TOOL_OPTIONS` after debugging (Step 0.6).

---

## Related documentation

| File | Purpose |
|------|---------|
| [API_COLLECTION.md](API_COLLECTION.md) | API paths and sample bodies |
| [KUBERNETES_DEPLOYMENT_STEPS.md](KUBERNETES_DEPLOYMENT_STEPS.md) | Deploy and port-forward |
| [Debug_patterns.md](Debug_patterns.md) | Pattern testing with logs + Postman |
| [KUBERNETES_FIXES_APPLIED.md](KUBERNETES_FIXES_APPLIED.md) | Cluster fixes |

---

*Recommended order: complete **Part 1 (IntelliJ)** once, then **Part 2 (VS Code)** using the same port-forward and JDWP patch.*
