# Fix Splunk Docker Pull (EOF / CloudFront errors)

## What the error means

```
failed to copy: ... production.cloudfront.docker.com ... EOF
```

Docker Hub delivers large image layers via CloudFront. **Small images pull fine** (hello-world, alpine); **large layers fail** (Splunk ~2 GB, Fluent Bit ~50 MB). This is a **network/CDN issue**, not a bad Splunk tag.

## Fix 1 — Slow downloads (try first)

1. **Restart Docker Desktop** (required after `daemon.json` change — `max-concurrent-downloads: 1` is already set in `%USERPROFILE%\.docker\daemon.json`).
2. Turn off **VPN/proxy** temporarily.
3. Retry with resume (partial layers are cached):

```powershell
cd c:\D-drive\practice\e-commorace-app
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\splunk-start.ps1
```

Or manual retries:

```powershell
docker pull splunk/splunk:9.1.2
# If EOF, wait 30s and run again — repeat until Status: Downloaded
docker compose up -d splunk
```

## Fix 2 — Different network

- Mobile hotspot or another Wi‑Fi
- Docker Desktop → Settings → Resources → Network → disable proxy if enabled

## Fix 3 — Offline image (most reliable)

On a PC with a **stable connection**:

```bash
docker pull splunk/splunk:9.1.2
docker pull fluent/fluent-bit:3.2
docker save splunk/splunk:9.1.2 -o splunk-9.1.2.tar
docker save fluent/fluent-bit:3.2 -o fluent-bit-3.2.tar
```

Copy the `.tar` files to this machine, then:

```powershell
docker load -i splunk-9.1.2.tar
docker load -i fluent-bit-3.2.tar
cd c:\D-drive\practice\e-commorace-app
docker compose up -d splunk fluent-bit
```

## Fix 4 — Splunk on Windows (no Docker Hub)

1. Download **Splunk Enterprise** (.msi) from https://www.splunk.com/en_us/download.html
2. Install locally; enable **HTTP Event Collector** on port **8088**
3. Create index `ecommerce` and HEC token
4. Point Docker logs at the host:

In `docker-compose.yml`, add to each service (or use `x-logging` anchor):

```yaml
logging:
  driver: splunk
  options:
    splunk-url: http://host.docker.internal:8088
    splunk-token: YOUR_HEC_TOKEN
    splunk-insecure-skip-verify: "true"
    tag: "{{.Name}}"
```

Splunk UI: https://localhost:8000 (Windows install default).

## Fix 5 — Splunk Cloud

Use a Splunk Cloud trial HEC endpoint + token; set `SPLUNK_HEC_TOKEN` and update Fluent Bit `Host` in `docker/fluent-bit/fluent-bit.conf` to your cloud HEC URL. No local Splunk image required.

## Verify after success

```powershell
docker images splunk/splunk:9.1.2
docker compose ps splunk
curl http://localhost:8000
```

Splunk UI: http://localhost:8000 — `admin` / password from `.env` (`SPLUNK_PASSWORD`).
