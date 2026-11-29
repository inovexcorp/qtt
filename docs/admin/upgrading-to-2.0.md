# Upgrading from QTT 1.x to 2.0

QTT 2.0 changes the runtime from Apache Karaf to Camel Quarkus. It also adds sign-in, access control for query routes, a redesigned web UI, and a set of security and correctness fixes. This guide covers:

1. [What's new in 2.0](#whats-new-in-20): features, improvements and bug fixes
2. [Breaking changes](#breaking-changes): what can stop working when you switch images
3. [Upgrade procedure](#upgrade-procedure): the steps to upgrade a running 1.x deployment
4. [Verifying the upgrade](#verifying-the-upgrade) and [rolling back](#rolling-back)

Short version: **your data, environment variables and management API carry over. The query endpoint URL changes**
from `http://<host>:8888/<route-id>` to `https://<host>:8443/query/<route-id>`, so every application and proxy that
calls routes must be updated. Plan the upgrade around that.

---

## What's new in 2.0

### Platform and performance

QTT now runs on Camel Quarkus 3.40 (Camel 4.22, Hibernate ORM 7, Java 25, JVM mode) instead of Karaf with OSGi.
Measured against the 1.0.52 Karaf image under the same conditions (`docs/perf/measurements.md` in the repository):

| Metric                         | 1.x (Karaf)  | 2.0 (Quarkus) | Change            |
|--------------------------------|--------------|---------------|-------------------|
| Image size (compressed)        | 684 MB (400) | 387 MB (185)  | 43% smaller (54%) |
| Cold start to API ready        | 12.2 s       | 2.2 s         | 5.5x faster       |
| Idle memory (RSS)              | 893 MB       | 317 MB        | 65% lower         |
| Cached query throughput        | 6,312 rps    | 8,654 rps     | +37%              |
| Uncached query throughput      | 1,022 rps    | 1,215 rps     | +19%              |

A dry run of a Java 17 build against a copy of a production 1.0.50 database showed the same pattern: started in
2.6 s, 249 MB RSS against 603 MB for 1.x.

Image changes:

- A trimmed Java 25 runtime (`jlink`) on Debian slim replaces the full `openjdk:17` JDK image.
- An AppCDS archive is built into the image for faster startup.
- SerialGC by default (`-XX:+UseSerialGC -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError`). It matched G1's
  throughput for QTT's workload with about a third less memory. The heap now scales with the container's memory
  limit, so the 1.x image's OOM kill in a 1 GB container no longer happens.
- The container runs as the non-root user `qtt` (uid 1001).
- Logs go to the console (`docker logs` / `podman logs`) instead of `data/log/karaf.log`.

### Query routes on the main HTTP listener

Query routes are now served at `/query/<route-id>` on ports 8443 (HTTPS) and 8080 (HTTP), the same listener as the UI.
Port 8888 is gone. This gives the query routes TLS, sign-in and access control, and makes uncached queries faster
(about 1,280 rps and p95 8.3 ms, against 1,060 rps and 11.6 ms on the separate Netty listener).

- `QUERY_BASE_URL` sets the public query URL shown in the UI. It replaces `API_BASE_URL`.
- Saving a route while it is under load briefly returns `503` with `Retry-After: 1` to callers instead of failing
  their requests. The route serves again within about a second.
- A method a route doesn't accept returns `405` with an `Allow` header.

### Access control for query routes

- Each route has an **access** setting: `default`, `open` or `authenticated`. `QUERY_AUTH_DEFAULT` (default `open`)
  applies to routes left at `default`, so existing routes stay open until you change them.
- Authenticated routes accept an OIDC bearer token carrying the new `qtt-query` role, or a QTT **API key**.
- **Required roles** per route: callers also need every role in the route's list.
- **API keys**: admins create them under **Settings › Query Access**. Each key is scoped to named routes or `*`,
  hashed at rest, shown once, expires (`QUERY_API_KEY_MAX_DAYS`, default 365), and stops working within 30 s of being
  revoked.
- `403` responses name the missing roles (`missingRoles`) or the key's scope.
- **CORS** for browser callers through `QUERY_CORS_ORIGINS`. CORS never applies to the management API.
- At startup QTT logs a warning with the number of open routes. The routes list marks each route open (globe) or
  authenticated (lock).

Details: [Securing the Query Endpoints](security.md#securing-the-query-endpoints).

### Single sign-on (OIDC) for the UI and management API

- Optional OpenID Connect sign-in (`OIDC_ENABLED=true`). Browsers use the authorization code flow and scripts use
  bearer tokens. Keycloak has been tested. Microsoft Entra ID and Okta are documented.
- Three roles: `qtt-viewer` (read), `qtt-editor` (routes, templates, tests, SPARQi) and `qtt-admin` (datasources,
  cache clearing, API keys). Existing IdP groups map onto them through `OIDC_VIEWER_GROUPS`, `OIDC_EDITOR_GROUPS` and
  `OIDC_ADMIN_GROUPS`.
- Routes and datasources record who created and last changed them (`audit`: `createdBy`, `createdAt`, `modifiedBy`,
  `modifiedAt`).
- SPARQi sessions belong to the signed-in user.
- Works behind a TLS-terminating proxy (`QTT_BEHIND_PROXY`, `QTT_TRUSTED_PROXIES`, `OIDC_FORCE_HTTPS_REDIRECT`) and
  with an IdP on a private CA (`OIDC_TRUSTSTORE_*`).
- Sign-in is **off by default**, and startup logs a warning while it is off.

Details: [Single Sign-On](security.md#single-sign-on-oidc).

### Web UI

The UI was upgraded (Angular 18 → 22, esbuild, initial bundle 5.5 MB → 1.6 MB) and most pages were redesigned:

- **Live updates**: the datasource, route and metrics pages get health and metrics pushed from the server
  (server-sent events on `/queryrest/api/events`) and fall back to polling if the stream is blocked.
- **Metrics**: a single live dashboard (Chart.js) with per-minute trends, and proper loading, empty and error
  states (no more `NaN`).
- **Datasources**: a fleet overview with health-first cards, status filters and the last ten health checks per
  datasource, plus a single datasource page (health, connection, usage and the routes using it). A new-datasource
  page replaces the dialog and checks whether the ID is taken.
- **Routes**: a live list with sparklines and stop reasons, a new-route page, and a route page with Overview,
  Template and Test tabs. A SPARQi side panel, unsaved-changes protection, and a clickable endpoint URL.
- **Quick actions bar** (Cmd/Ctrl+K): search and jump to routes, datasources and pages, and run role-gated actions.
  Destructive actions ask for confirmation.
- **Template editor**: checks template syntax while you type and marks errors in the editor. A template that doesn't
  parse can no longer be saved.
- **Settings**: reorganized into sections with an overview, SSO status, Query Access (API keys), and the database
  actually in use.
- Breadcrumbs show datasource and route names, with section icons and a back arrow.

### API improvements

- **Swagger UI at `/api-docs`** and the OpenAPI spec at `/api-docs/openapi`, linked from the user menu and the
  quick-actions bar (`QTT_API_DOCS_ENABLED=false` turns them off).
- `GET /queryrest/api/me`: the current user and their roles.
- `POST /queryrest/api/routes/template/validate`: checks template syntax without saving.
- `GET /queryrest/api/events`: server-sent events (`datasources` and `metrics` topics).
- `GET/POST/DELETE /queryrest/api/apikeys`: API key management (admin).
- Routes report **why** they are stopped: `stopReason` (`MANUAL`, `HEALTH_CHECK`, `NO_TEMPLATE`) and `stoppedAt`.
- Cloning returns the new `routeId`, and cloning twice no longer overwrites the first copy (`<id>Clone`,
  `<id>Clone2`, …).

See [API changes](#api-behaviour-changes) below for changes that can affect API clients.

### Security fixes

- **Datasource passwords are no longer exposed.** In 1.x the unauthenticated API returned Anzo passwords in plain text
  from datasource, route and health-summary responses, and wrote them to the log. Passwords are now write-only.
- **Encryption at rest works.** With `PASSWORD_ENCRYPTION_ENABLED=true`, 1.x rewrote encrypted passwords in plain
  text on the first health check. 2.0 encrypts on every write. At startup it encrypts any plain-text passwords it
  finds and leaves values that won't decrypt with the configured key alone, so a start with the wrong key does no
  damage.
- **Stored credentials can't be redirected.** An update can omit the password only while the URL and username stay
  the same.
- **FreeMarker templates are treated as untrusted.** In 1.x, a template could run operating-system commands
  (`?new`), read files on the server (`<#include>`), and call Java methods on request objects. All three are now
  blocked. Test routes use the same locked-down renderer.
- **Caller credentials are kept away from templates and Anzo.** `Authorization`, `Cookie`, `Proxy-Authorization`,
  `Forwarded` and `X-Forwarded-*` are stripped before a template runs.
- **Request headers are no longer echoed in query responses.** The `anzo.query*` headers, which expose the generated
  SPARQL, are now opt-in (`QUERY_DEBUG_HEADERS=true`).

### Bug fixes

- Disabling a datasource now makes its routes refuse calls at once (`503`, status `DISABLED`). In 1.x routes checked
  the status from when they were built, so they kept answering.
- Posting an existing datasource ID used to delete its routes' database rows while the routes kept running, which
  left them undeletable and lost on restart. It now updates the datasource in place.
- `GET /routes/{id}` returned `200` with an empty body for such orphaned routes. It now returns `404`.
- Template errors were reported as `503` "Backend datasource unavailable" (status `DOWN`). They now return
  `TEMPLATE_ERROR`: `500` for a syntax error, or `400` naming the missing value for a render error.
- Saving a stopped route no longer starts it again.
- A health check that finishes after a datasource was disabled no longer overwrites `DISABLED`.
- Empty layer lists were stored as one blank layer, which showed as "one empty item selected". Blank layers are now
  filtered when written and when read, so existing rows are handled too.
- `GET /datasources/{id}/health` returned truncated JSON (dates without a serializer).
- `GET /metrics/routes/{datasourceId}` returned `500` when Camel held a route without a database row.
- Metrics collection no longer stops for every route when one route fails.
- The management API returned `500` for `Accept: */*`.
- SQL Server lost non-Latin template text (`varchar(max)`). The column is converted to `nvarchar(max)`.
- Template text depended on the JVM default charset. The image now runs with UTF-8.
- The container start script ignored custom keystores.
- UI: Monaco's icon font pointed at the build machine's file path.
- UI: the route editor sent layer titles instead of IRIs to test runs and to SPARQi.
- UI: datasource dialogs crashed on the `camelRouteTemplateNames` field.

---

## Breaking changes

Check each item against your deployment before upgrading.

| Area | 1.x | 2.0 | Action |
|---|---|---|---|
| Query URL | `http://<host>:8888/<route-id>` | `https://<host>:8443/query/<route-id>` (or `http://<host>:8080/query/<route-id>`) | Update every caller and proxy rule |
| Port 8888 | Published | Not used | Remove `-p 8888:8888` / `PublishPort=8888` and firewall rules |
| `API_BASE_URL` | Base URL of the query endpoints, shown in the UI | Ignored, with a startup warning | Replace with `QUERY_BASE_URL=https://<public-host>/query`, or leave it unset |
| Java (release tar.gz / zip, run without a container) | Java 17 | Java 25 | Install a Java 25 runtime before starting `quarkus-run.jar`. The container image bundles its own runtime |
| Container user | root | uid 1001 (`qtt`) | Derby users: `chown` the data volume (step 4). Mounted keystores must be readable by uid 1001 |
| Configuration files | `etc/*.cfg` inside the container | Packaged into the application | Move any edits to environment variables (see [below](#configuration-file-edits)) |
| Logs | `data/log/karaf.log` | Console only | Collect logs through the container engine's log driver |
| Response headers | Request headers echoed back, `anzo.query*` always sent | Not echoed; `anzo.query*` only with `QUERY_DEBUG_HEADERS=true` | Set `QUERY_DEBUG_HEADERS=true` if a client reads them |
| Route IDs | Any string | Letters, digits, `.`, `_`, `-`, up to 128 characters | Routes with other IDs are skipped at startup (logged by name); recreate them under a valid ID |
| `routeParams` | Any Netty option | Only `httpMethodRestrict` | Other options are ignored with a warning |
| Templates | Full FreeMarker | No `?new`, `?api`, `<#include>`, `<#import>`, or Java methods on request objects | Search your templates for these (step 1) |
| Live config reload | Editing a `.cfg` reloaded it | Changes need a restart | — |

### API behaviour changes

These affect scripts that call the management API (`/queryrest/api`):

- Datasource responses never include `password`. A new datasource without a password is rejected with `400`. An
  update that changes `url` or `username` must include the password.
- `POST /routes/{routeId}` on an ID that already exists returns `409`. Use `PUT` to change a route.
- `PUT /routes/{routeId}` with a template that doesn't parse returns `400` and keeps the previous template.
- Starting a route (`PATCH /routes/{routeId}` with `Started`) returns `409` while its datasource is `DOWN` or
  `DISABLED`.
- Clones are named `<id>Clone`, `<id>Clone2`, … and the response includes `routeId`.
- Dates in JSON are still epoch milliseconds, as in 1.x.

With sign-in on, every management call also needs a bearer token or a browser session. Query API keys don't work on
the management API.

### Configuration file edits

All 1.x environment variable names still work, except `API_BASE_URL` (replaced by `QUERY_BASE_URL`) and
`DB_DRIVER_NAME`, which is now only a fallback: the database type is detected from `DB_URL`. If you edited a `.cfg`
file in 1.x instead of setting an environment variable, set the same property as an environment variable. Quarkus
maps a property name to an environment variable by upper-casing it and replacing every character that isn't a letter
or digit with `_`:

```bash
# 1.x: etc/com.inovexcorp.queryservice.scheduler.CleanMetrics.cfg  ->  minutesToLive=60
COM_INOVEXCORP_QUERYSERVICE_SCHEDULER_CLEANMETRICS_MINUTESTOLIVE=60
```

The full list of property names is in the [Configuration Reference](../reference/configuration.md#any-other-property).

---

## Upgrade procedure

The upgrade replaces the container image. The database is reused and upgraded in place at first start. There is no
separate migration step. Expect a few minutes of downtime, plus the time it takes your callers to switch URLs.

### What happens to your data at first start

The schema is updated automatically for Derby, PostgreSQL and SQL Server. The upgrade was tested on all three with
data written by the 1.x image (`scripts/upgrade_check.sh`).

- Routes gain `accessPolicy` and `requiredRoles`. Existing routes get `default` access, which is open unless
  `QUERY_AUTH_DEFAULT` says otherwise.
- Routes and datasources gain audit columns. Existing rows leave them empty.
- Routes gain `stopReason` and `stoppedAt`.
- A new `api_keys` table is created.
- SQL Server: the template column is converted from `varchar(max)` to `nvarchar(max)`. Text already stored as `?`
  can't be recovered.
- Derby: the embedded engine is now 10.16, which opens 1.x (10.14) databases in soft-upgrade mode.
- With `PASSWORD_ENCRYPTION_ENABLED=true`, datasource passwords stored in plain text (by 1.x's health-check bug, for
  example) are encrypted.

No data is removed.

### Step 1: Prepare

1. **Inventory callers of port 8888.** Check applications, scripts, proxy rules, firewall rules, monitoring probes
   and documentation. Proxy access logs for `:8888` are a good source.
2. **Check route IDs.** List them (`GET /queryrest/api/routes`) and find any containing characters other than
   letters, digits, `.`, `_` and `-`:

   ```bash
   curl -sk https://<host>:8443/queryrest/api/routes | jq -r '.[].routeId' | grep -vE '^[A-Za-z0-9._-]{1,128}$'
   ```

   No output means every ID is valid. Otherwise, clone those routes to valid IDs on 1.x before upgrading, or recreate
   them afterwards.
3. **Check templates for blocked FreeMarker features:**

   ```bash
   curl -sk https://<host>:8443/queryrest/api/routes \
     | jq -r '.[] | select(.templateContent // "" | test("\\?new|\\?api|<#include|<#import")) | .routeId'
   ```

   Any route listed needs its template rewritten to use only request values (`headers.*`, `body?eval_json`) and
   FreeMarker built-ins. Also look for Java method calls inside `${...}` on request objects (for example
   `${headers.someObject.getValue()}`): those fail in 2.0, while plain `${headers.name}` keeps working.
4. **Check clients of the `anzo.query*` response headers.** If a client reads them, plan to set
   `QUERY_DEBUG_HEADERS=true`.
5. **Collect custom `.cfg` edits** from the 1.x container (`/opt/qtt/etc`) and convert them to environment variables
   ([Configuration file edits](#configuration-file-edits)).

### Step 2: Back up

**PostgreSQL**

```bash
pg_dump -h <db-host> -U <user> -Fc qtt > qtt-1.x-$(date +%F).dump
```

**SQL Server**

```sql
BACKUP DATABASE qtt TO DISK = N'/var/opt/mssql/backup/qtt-1.x.bak' WITH INIT;
```

**Derby**: stop QTT first so the database files are consistent, then copy the volume:

```bash
docker stop qtt
docker run --rm -v qtt-data:/data -v "$PWD":/backup docker.io/library/busybox:1.36 \
  tar czf /backup/qtt-data-1.x-$(date +%F).tgz -C /data .
```

Also save the container definition (`docker inspect qtt`, your compose file or quadlet unit) and its environment
file.

### Step 3: Update the configuration

Edit your environment file or compose/quadlet definition:

```diff
- API_BASE_URL=https://qtt.example.com:8888
+ QUERY_BASE_URL=https://qtt.example.com/query      # or leave unset to use /query on the UI's host
```

Remove the port 8888 mapping:

```diff
  ports:
    - "8443:8443"
-   - "8888:8888"
```

Optional new settings (all off or open by default, so you can turn them on later):

| Variable | Purpose |
|---|---|
| `QUERY_AUTH_DEFAULT=authenticated` | Close every route left at `default` |
| `QUERY_DEBUG_HEADERS=true` | Keep sending `anzo.query*` headers |
| `QUERY_CORS_ORIGINS` | Allow browser apps on other origins |
| `OIDC_ENABLED=true` + `OIDC_*` | Require sign-in for the UI and management API |
| `PASSWORD_ENCRYPTION_ENABLED=true` + key and salt | Encrypt datasource passwords at rest |

We recommend upgrading with the defaults first and enabling sign-in and route access control as a second change,
once the upgrade is confirmed.

### Step 4: Switch the image

Stop 1.x, then start 2.0 against the same database or volume.

**Docker / Podman (`run`)**

```bash
docker stop qtt && docker rm qtt

# Derby only: hand the data volume to uid 1001 (1.x ran as root)
docker run --rm -u 0 -v qtt-data:/opt/qtt/data --entrypoint chown \
  docker.io/inovexis/qtt:2.0.0 -R 1001:1001 /opt/qtt/data

docker run -d --name qtt \
  -p 8443:8443 \
  --env-file qtt.env \
  -v qtt-data:/opt/qtt/data \
  docker.io/inovexis/qtt:2.0.0
```

With Podman on SELinux hosts, keep the `:Z` suffix on volume mounts.

**Docker Compose**

```yaml
services:
  qtt:
    image: docker.io/inovexis/qtt:2.0.0
    ports:
      - "8443:8443"      # 8888 removed
    env_file: qtt.env
    volumes:
      - qtt-data:/opt/qtt/data   # Derby only
```

```bash
docker compose up -d qtt
```

**Podman Quadlet** (`/etc/containers/systemd/qtt.container`)

```diff
  [Container]
- Image=docker.io/inovexis/qtt:latest
+ Image=docker.io/inovexis/qtt:2.0.0
  PublishPort=8443:8443
- PublishPort=8888:8888
  EnvironmentFile=/etc/containers/environments.d/qtt.env
```

```bash
sudo systemctl daemon-reload
sudo systemctl restart qtt
```

Pin the image to a version tag rather than `latest`. Then a later `latest` can't move you to a new release without
warning, and you can roll back by changing the tag.

### Step 5: Update callers and proxies

Point callers at the new URL:

```diff
- curl http://qtt.example.com:8888/people-search?name=Smith
+ curl https://qtt.example.com:8443/query/people-search?name=Smith
```

If clients can't all be changed at once, have your reverse proxy forward the old URLs to the new ones in the
meantime. nginx:

```nginx
# Temporary: keep serving the 1.x query URLs during the switch-over
server {
    listen 8888;
    location / {
        proxy_pass https://qtt:8443/query/;
    }
}
```

To keep the UI internal and expose only the query routes, route by path. See
[Exposing only the query routes](security.md#exposing-only-the-query-routes).

If you use the live pages through a proxy, make sure it doesn't buffer `/queryrest/api/events`. See
[Behind a reverse proxy](installation.md#behind-a-reverse-proxy). If it does, the UI
falls back to polling, which still works.

---

## Verifying the upgrade

1. **Startup log** (`docker logs qtt`): look for `started in`, the number of routes loaded, and the warnings you
   expect, such as "sign-in disabled", the open-routes count, and `API_BASE_URL` being ignored if you left it set.
   Any route skipped for an invalid ID is named here.
2. **UI**: open `https://<host>:8443/`. Datasources should show their last status, and **Settings** should show the
   database you expect.
3. **Routes**: `GET /queryrest/api/routes` returns every route, with `status` as before the upgrade.
4. **Query**: call one route on the new URL and compare the result with 1.x:

   ```bash
   curl -sk "https://<host>:8443/query/<route-id>?<params>" -o /dev/null -w '%{http_code}\n'
   ```

5. **Datasource connection**: use **Test connection** on each datasource page. The stored password is used
   without re-entering it.
6. **Port 8888**: confirm nothing listens there anymore, and that the proxy (if you added one) forwards correctly.

---

## Rolling back

Rolling back means restoring the backup from step 2 and starting the 1.x image again:

1. Stop 2.0.
2. Restore the database (`pg_restore --clean -d qtt …`, `RESTORE DATABASE … WITH REPLACE`, or untar the Derby
   volume backup).
3. Start the previous 1.x image with its old configuration (port 8888 and `API_BASE_URL` restored).

Running 1.x directly against a database that 2.0 has already opened isn't tested and isn't supported. Changes made
under 2.0 (new routes, API keys, edits) are lost by the restore, so roll back soon after the upgrade if you need to.

---

## Known limitations in 2.0

- **No native image.** 2.0 ships as a JVM image only. Embedded Derby and the Redis client block a native build
  (`docs/perf/phase8-native.md` in the repository).
- **Uncached tail latency** on the internal benchmark is about 2 ms higher at p95 than 1.x. Throughput is unchanged.
- **Health-check auto-stop doesn't auto-restart.** Routes stopped by `HEALTH_CHECK_FAILURE_THRESHOLD` stay stopped
  when the datasource recovers. Their `stopReason` is `HEALTH_CHECK`, and they can be restarted from the routes list
  or the quick actions bar.
- **Sign-in has been tested with Keycloak only.** There is no break-glass local login when sign-in is on.
- **Metrics don't count Graph Studio errors as failures.** A request that Graph Studio answers with an error, and that
  QTT returns to the caller as `502`/`503`, is counted as a successful exchange. Watch for these in the logs.
- **Editing a datasource starts its stopped routes.** Saving a datasource rebuilds its routes, and routes that were
  stopped (by hand, by the health check, or for lack of a template) start serving again: the Routes page
  shows them running while the API still reports them as stopped. Stop them again after changing a datasource.
- **No unauthenticated health endpoint.** With sign-in on, probe an open route or the TCP port.

## See also

- [Installation](installation.md) and [Security](security.md): deployment, TLS, volumes, sign-in, query security
- [Configuration Reference](../reference/configuration.md): every environment variable and property
- [API Reference](../reference/api.md): the management API as of 2.0
- [Troubleshooting](troubleshooting.md): 401/403 on routes, sign-in problems, logging
