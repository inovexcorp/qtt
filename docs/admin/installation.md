# Installation

QTT ships as one container image, `docker.io/inovexis/qtt`. This guide covers running it with Docker, Podman, Compose
and systemd (Podman Quadlet), choosing a database, persistent storage, TLS, reverse proxies and sizing.

For a first look, the [Quick start](#quick-start) is enough. For anything shared, also read
[Security](security.md): sign-in is off by default.

## Quick start

```bash
docker run -d --name qtt -p 8443:8443 docker.io/inovexis/qtt:latest
```

Open <https://localhost:8443>. The image uses a bundled self-signed certificate, so your browser warns once. This
starts QTT with an embedded Derby database inside the container: fine for trying it out, but the data is lost with
the container.

| What | Where |
|---|---|
| Web UI | `https://<host>:8443/` |
| Management API | `https://<host>:8443/queryrest/api/` |
| Query routes | `https://<host>:8443/query/<route-id>` |

Plain HTTP is served on port 8080 too (publish it with `-p 8080:8080`).

**Pin a version in production** (for example `inovexis/qtt:2.0.0`) rather than `latest`, so a new release can't
arrive unannounced and you can roll back by changing the tag.

## Choosing a database

QTT keeps its configuration (datasources, routes, templates, API keys, metrics history) in a relational database:

| Database | Use for | Configure with |
|---|---|---|
| **Apache Derby** (embedded, default) | Evaluation, single-instance test systems | Nothing; mount `/opt/qtt/data` to keep it |
| **PostgreSQL 16+** | Production (recommended) | `DB_URL=jdbc:postgresql://host:5432/qtt`, `DB_USER`, `DB_PASSWORD` |
| **SQL Server 2019+** | Production where SQL Server is the standard | `DB_URL=jdbc:sqlserver://host:1433;databaseName=qtt;encrypt=true`, `DB_USER`, `DB_PASSWORD` |

The database type is detected from `DB_URL`, and QTT creates and upgrades its tables itself at startup. Details,
backups and moving between databases: [Databases](databases.md).

## Docker Compose

A production-like stack with PostgreSQL and Redis (for [result caching](caching.md)). Keep the secrets in a `.env`
file next to `compose.yml`, not in the file itself:

```yaml
# compose.yml
services:
  postgres:
    image: docker.io/library/postgres:18-alpine
    environment:
      POSTGRES_DB: qtt
      POSTGRES_USER: qtt
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    volumes:
      - qtt-postgres:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U qtt -d qtt"]
      interval: 10s
      retries: 5

  redis:
    image: docker.io/library/redis:7-alpine
    command: redis-server --requirepass ${REDIS_PASSWORD} --maxmemory 256mb --maxmemory-policy allkeys-lru
    healthcheck:
      test: ["CMD", "redis-cli", "-a", "${REDIS_PASSWORD}", "ping"]
      interval: 10s
      retries: 5

  qtt:
    image: docker.io/inovexis/qtt:2.0.0
    depends_on:
      postgres: { condition: service_healthy }
      redis: { condition: service_healthy }
    ports:
      - "8443:8443"
    environment:
      DB_URL: jdbc:postgresql://postgres:5432/qtt
      DB_USER: qtt
      DB_PASSWORD: ${DB_PASSWORD}
      REDIS_ENABLED: "true"
      REDIS_HOST: redis
      REDIS_PASSWORD: ${REDIS_PASSWORD}
      PASSWORD_ENCRYPTION_ENABLED: "true"
      PASSWORD_ENCRYPTION_KEY: ${PASSWORD_ENCRYPTION_KEY}
      PASSWORD_ENCRYPTION_SALT: ${PASSWORD_ENCRYPTION_SALT}
    volumes:
      - qtt-data:/opt/qtt/data

volumes:
  qtt-postgres:
  qtt-data:
```

```bash
# .env (keep out of version control)
DB_PASSWORD=change-me
REDIS_PASSWORD=change-me-too
PASSWORD_ENCRYPTION_KEY=...   # openssl rand -base64 32
PASSWORD_ENCRYPTION_SALT=...  # openssl rand -base64 16
```

```bash
docker compose up -d
docker compose logs -f qtt
```

For SQL Server, swap the `postgres` service for `mcr.microsoft.com/mssql/server:2022-latest` (with `ACCEPT_EULA=Y`
and `MSSQL_SA_PASSWORD`) and set `DB_URL` as in the table above. The `podman compose` command runs the same file.

## Podman

```bash
podman run -d --name qtt -p 8443:8443 -v qtt-data:/opt/qtt/data:Z docker.io/inovexis/qtt:2.0.0
```

- On SELinux hosts (RHEL, Fedora), add `:Z` to volume mounts (`:z` for volumes shared between containers).
- Rootless Podman can publish ports 1024 and above; for 443, map it at a reverse proxy or adjust
  `net.ipv4.ip_unprivileged_port_start`.
- From inside a container, the host is `host.containers.internal` (Docker: `host.docker.internal`).

### Running under systemd (Quadlet)

```ini
# /etc/containers/systemd/qtt.container
[Unit]
Description=Query Templating Tool
After=network-online.target

[Container]
Image=docker.io/inovexis/qtt:2.0.0
ContainerName=qtt
PublishPort=8443:8443
EnvironmentFile=/etc/containers/environments.d/qtt.env
Volume=qtt-data:/opt/qtt/data:Z

[Service]
Restart=always

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl start qtt
journalctl -u qtt -f
```

Keep the environment file readable by root only (`chmod 600`); it holds the database password and other secrets.

## Kubernetes

QTT runs as an ordinary Deployment: one container listening on 8443 (or 8080 behind a TLS-terminating ingress),
configured entirely through environment variables. Put secrets in a Secret:

```yaml
env:
  - name: DB_URL
    value: jdbc:postgresql://postgres:5432/qtt
  - name: DB_PASSWORD
    valueFrom: { secretKeyRef: { name: qtt, key: db-password } }
  - name: OIDC_CLIENT_SECRET
    valueFrom: { secretKeyRef: { name: qtt, key: oidc-client-secret } }
```

With PostgreSQL or SQL Server you can run several replicas: browser sessions live in encrypted cookies, so any
replica can serve any user (give every replica the same `OIDC_CLIENT_SECRET` and `OIDC_SESSION_SECRET`). Don't run
more than one replica on embedded Derby.

## Storage

| Path in the container | Holds | Keep it? |
|---|---|---|
| `/opt/qtt/data/database` | The embedded Derby database | Yes, when using Derby |
| `/opt/qtt/data/templates` | Copies of route templates, rewritten from the database whenever a route is built | No |
| `/opt/qtt/etc/keystore` | The bundled self-signed keystore | No |

With Derby, mount one volume at `/opt/qtt/data`; with PostgreSQL or SQL Server a volume is optional. The container runs as the non-root user `qtt` (uid 1001), so mounted
directories must be writable by that user:

```bash
docker run --rm -u 0 -v qtt-data:/opt/qtt/data --entrypoint chown docker.io/inovexis/qtt:2.0.0 -R 1001:1001 /opt/qtt/data
```

QTT writes no log files: logs go to the console, collected by your container engine.

## Ports

| Port | Protocol | Serves |
|---|---|---|
| 8443 | HTTPS | Web UI, management API (`/queryrest/api`), query routes (`/query`) |
| 8080 | HTTP | The same, over plain HTTP |

Change the host side of the mapping to publish elsewhere (`-p 443:8443`). Port 8888, used for query routes before
2.0, is gone.

## TLS

QTT serves HTTPS on 8443 with a bundled self-signed certificate. For production, either terminate TLS at a reverse
proxy (below) or give QTT your own certificate as a JKS keystore:

```bash
keytool -genkeypair -alias qtt -keyalg RSA -keysize 2048 -validity 365 \
  -keystore keystore.jks -storepass "$KEYSTORE_PASSWORD" -dname "CN=qtt.example.com"
```

```bash
docker run -d --name qtt -p 8443:8443 \
  -v "$PWD/keystore.jks:/opt/qtt/etc/custom-keystore:ro" \
  -e KEYSTORE=/opt/qtt/etc/custom-keystore \
  -e PASSWORD="$KEYSTORE_PASSWORD" \
  docker.io/inovexis/qtt:2.0.0
```

The keystore must be readable by uid 1001. Replace the self-signed example with a certificate from your CA
(`keytool -importcert`, or convert a PKCS#12 bundle with `keytool -importkeystore`).

## Behind a reverse proxy

Most deployments put QTT behind nginx, HAProxy, a cloud load balancer or an ingress that terminates TLS.

**Tell QTT it is behind a proxy**, so it builds `https://` redirect URLs for sign-in:

| Variable | Value |
|---|---|
| `QTT_BEHIND_PROXY` | `true`: trust `X-Forwarded-*` / `Forwarded` headers |
| `QTT_TRUSTED_PROXIES` | the proxy's address(es), so other clients can't forge those headers |
| `OIDC_FORCE_HTTPS_REDIRECT` | `true` if the proxy doesn't send `X-Forwarded-Proto` |

**Allow large request headers** (at least 8 KB): sign-in sessions are kept in encrypted cookies.

**Don't buffer the live-updates stream.** The UI's live pages use a long-lived server-sent events stream at
`/queryrest/api/events`. QTT sends a keep-alive every 20 seconds and ends each stream after 10 minutes. If the proxy
buffers or cuts it, the UI falls back to polling, which works but updates more slowly.

**Publish the right URL.** Set `QUERY_BASE_URL` to the public URL of the query routes (for example
`https://data.example.com/query`) so the UI shows endpoint URLs callers can use.

A complete nginx example that exposes the query routes to applications and keeps the UI on an internal network:

```nginx
server {
    listen 443 ssl;
    server_name qtt.example.com;
    large_client_header_buffers 4 16k;

    # Query routes: reachable by applications
    location /query/ {
        proxy_pass https://qtt:8443;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }

    # Live updates: unbuffered
    location /queryrest/api/events {
        allow 10.0.0.0/8;   # staff network
        deny all;
        proxy_pass https://qtt:8443;
        proxy_http_version 1.1;
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 60s;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
    }

    # UI, management API and API docs (/api-docs): staff only
    location / {
        allow 10.0.0.0/8;
        deny all;
        proxy_pass https://qtt:8443;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}
```

Don't compress `text/event-stream` responses at the proxy (compression buffers them).

## Sizing

| Setting | Default | Notes |
|---|---|---|
| Container memory | — | 2 GB minimum, 4 GB recommended. The JVM sizes its heap to 75% of the container limit |
| CPUs | — | 2 is plenty for most deployments; throughput is usually bound by Graph Studio |
| `JAVA_OPTS` | `-XX:+UseSerialGC -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | Setting it replaces the whole default, so repeat what you want to keep |
| Database pool | 10 connections | `QUARKUS_DATASOURCE_POSTGRESQL_JDBC_MAX_SIZE=20` (or `_MSSQL_`, `_DERBY_`) |

SerialGC gave the same throughput and latency as G1 for QTT's workload with about a third less memory. To try
compact object headers (Java 25), add `-XX:+UseCompactObjectHeaders` to `JAVA_OPTS`.

## Checking it is running

```bash
docker logs qtt | grep -E 'started in|Sign-in|WARN'
```

Startup logs `started in …s. Listening on: http://0.0.0.0:8080 and https://0.0.0.0:8443`, followed by any warnings,
such as sign-in being off or routes being open to anyone. With sign-in off you can also check the API:

```bash
curl -k https://localhost:8443/queryrest/api/settings/sysinfo
```

QTT has no unauthenticated health endpoint; with sign-in on, probe an open route or the TCP port.

## Next steps

- Turn on sign-in and decide who may call routes: [Security](security.md)
- Every setting: [Configuration Reference](../reference/configuration.md)
- Watching it in production: [Monitoring](monitoring.md)
- Coming from 1.x: [Upgrading to 2.0](upgrading-to-2.0.md)
