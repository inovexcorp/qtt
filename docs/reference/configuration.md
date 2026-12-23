# Configuration Reference

QTT is configured with environment variables, read at startup; change one and restart QTT. Every variable is
optional unless marked. How to apply them depends on how you run QTT: `-e` with `docker run`, `environment:` in
Compose, `EnvironmentFile=` in a Quadlet unit, or `env:` in Kubernetes ([Installation](../admin/installation.md)).

QTT doesn't read `*_FILE` variables: pass secrets as values, from your secret store.

## Database

| Variable | Default | Description |
|---|---|---|
| `DB_URL` | `jdbc:derby:data/database;create=true` | JDBC URL of the configuration database; its prefix selects the database type |
| `DB_USER` | `user` | Database account |
| `DB_PASSWORD` | `password` | Its password |
| `QTT_DB_KIND` | (from `DB_URL`) | Override the detected type: `derby`, `postgresql` or `mssql` |
| `DB_DRIVER_NAME` | (none) | From 1.x; used only when neither `DB_URL` nor `QTT_DB_KIND` is set |

Details: [Databases](../admin/databases.md).

## Web server and TLS

| Variable | Default | Description |
|---|---|---|
| `KEYSTORE` | `etc/keystore` (`/opt/qtt/etc/keystore` in the image) | JKS keystore for HTTPS on port 8443 |
| `PASSWORD` | `p@ssword1` | The keystore's password. **Change it** with your own keystore |
| `QTT_BEHIND_PROXY` | `false` | Trust `X-Forwarded-*` headers from a reverse proxy (the standard `Forwarded` header isn't used). See [Running behind a reverse proxy](../admin/reverse-proxy.md) |
| `QTT_TRUSTED_PROXIES` | (none) | Addresses, CIDRs or host names allowed to send those headers. Empty: any sender is trusted |
| `JAVA_OPTS` | `-XX:+UseSerialGC -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | JVM options (container image). Setting it replaces the default |

Ports are fixed in the image: 8443 (HTTPS) and 8080 (HTTP). Map them to other host ports with `-p`.

## API docs

Swagger UI for the management API (`/queryrest`) at `/api-docs`, with the OpenAPI spec at `/api-docs/openapi` (JSON
with `?format=json`, YAML otherwise). Both sit behind the same sign-in as the UI
([Security](../admin/security.md#api-docs)).

| Variable | Default | Description |
|---|---|---|
| `QTT_API_DOCS_ENABLED` | `true` | Serve Swagger UI and the OpenAPI spec. `false`: both answer `404`, and the **API docs** links in the user menu and quick-actions bar are hidden |

Read at startup; restart QTT after changing it. What's in the docs and how to use them:
[API Reference](api.md#interactive-docs-swagger-ui).

## Sign-in (OIDC)

Single sign-on for the web UI and management API ([Security](../admin/security.md#single-sign-on-oidc)).

| Variable | Default | Description |
|---|---|---|
| `OIDC_ENABLED` | `false` | Require sign-in. Off: the UI and API are open to anyone who can reach them (startup warns) |
| `OIDC_AUTH_SERVER_URL` | (none) | Issuer URL of the identity provider. **Required** when sign-in is on |
| `OIDC_CLIENT_ID` | `qtt` | QTT's client ID at the identity provider |
| `OIDC_CLIENT_SECRET` | (none) | QTT's client secret |
| `OIDC_ROLES_CLAIM` | (provider defaults) | Claim holding roles or groups. Unset: `groups`, then Keycloak's `realm_access/roles` and `resource_access/<client>/roles` |
| `OIDC_ROLES_SOURCE` | `accesstoken` | Token the roles are read from: `accesstoken`, `idtoken` or `userinfo` |
| `OIDC_USERNAME_CLAIM` | `preferred_username` | Claim used as the user name |
| `OIDC_VIEWER_GROUPS` | (none) | Comma-separated role or group names that grant `qtt-viewer` |
| `OIDC_EDITOR_GROUPS` | (none) | … that grant `qtt-editor` |
| `OIDC_ADMIN_GROUPS` | (none) | … that grant `qtt-admin` |
| `OIDC_QUERY_GROUPS` | (none) | … that grant `qtt-query` (calling authenticated routes) |
| `OIDC_TOKEN_AUDIENCE` | `OIDC_CLIENT_ID` | Audience bearer tokens must carry |
| `OIDC_SESSION_SECRET` | (derived from the client secret) | Encrypts session cookies; at least 32 characters, the same on every instance |
| `OIDC_FORCE_HTTPS_REDIRECT` | `false` | Always use `https` in redirect URIs |
| `OIDC_TRUSTSTORE_FILE` | (none) | Trust store for an identity provider with a private CA |
| `OIDC_TRUSTSTORE_PASSWORD` | (none) | Its password (PKCS12 or JKS) |
| `OIDC_TRUSTSTORE_TYPE` | `PKCS12` | `PKCS12`, `JKS` or `PEM` |

Any other [Quarkus OIDC setting](https://quarkus.io/guides/security-oidc-configuration-properties-reference) can be set
the same way, for example `QUARKUS_OIDC_TOKEN_LIFESPAN_GRACE=30`.

## Query routes

| Variable | Default | Description |
|---|---|---|
| `QUERY_AUTH_DEFAULT` | `open` | Access of routes left at "default": `open` or `authenticated`. Any other value stops startup |
| `QUERY_BASE_URL` | (none) | Public URL of the query routes including `/query`, shown in the UI. Unset: `/query` on the server the UI is loaded from |
| `QUERY_API_KEY_MAX_DAYS` | `365` | Longest lifetime of a new API key, and its default. `0` allows keys without expiry |
| `QUERY_CORS_ORIGINS` | (none) | Origins allowed to call `/query` from a browser (comma-separated, or `*`) |
| `QUERY_DEBUG_HEADERS` | `false` | Return the generated SPARQL and Graph Studio timing in `anzo.query`, `anzo.query_duration` and `anzo.graphmart` response headers |

`API_BASE_URL` (1.x) is ignored, with a warning at startup.

## Datasource passwords

AES-256-GCM encryption of Graph Studio passwords at rest ([Security](../admin/security.md#graph-studio-credentials)).

| Variable | Default | Description |
|---|---|---|
| `PASSWORD_ENCRYPTION_ENABLED` | `false` | Encrypt datasource passwords in the database |
| `PASSWORD_ENCRYPTION_KEY` | (none) | Base key, 32+ characters (`openssl rand -base64 32`). **Required** when enabled |
| `PASSWORD_ENCRYPTION_SALT` | (none) | Salt, 16+ characters (`openssl rand -base64 16`). **Required** when enabled |
| `ENCRYPTION_PBKDF2_ITERATIONS` | `65536` | Key-derivation iterations |
| `ENCRYPTION_ALGORITHM` | `AES/GCM/NoPadding` | Cipher |
| `ENCRYPTION_KEY_LENGTH` | `256` | Key length in bits (128, 192 or 256) |
| `ENCRYPTION_GCM_TAG_LENGTH` | `128` | Authentication tag length in bits |
| `ENCRYPTION_GCM_IV_LENGTH` | `12` | IV length in bytes |
| `ENCRYPTION_FAIL_ON_ERROR` | `false` | Fail instead of logging when a value can't be encrypted or decrypted |

## Query result cache (Redis)

Details: [Caching](../admin/caching.md).

| Variable | Default | Description |
|---|---|---|
| `REDIS_ENABLED` | `false` | Enable the result cache |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `REDIS_PASSWORD` | (none) | Redis password |
| `REDIS_DATABASE` | `0` | Redis database number (0–15) |
| `REDIS_TIMEOUT` | `5000` | Connection timeout, milliseconds |
| `REDIS_POOL_MAX_TOTAL` | `20` | Most connections in the pool |
| `REDIS_POOL_MAX_IDLE` | `10` | Most idle connections |
| `REDIS_POOL_MIN_IDLE` | `5` | Fewest idle connections |
| `CACHE_DEFAULT_TTL` | `3600` | Default time to live, seconds, for routes without their own |
| `CACHE_KEY_PREFIX` | `qtt:cache:` | Prefix of every cache key |
| `CACHE_COMPRESSION_ENABLED` | `true` | Gzip cached results |
| `CACHE_FAIL_OPEN` | `true` | On cache errors, query Graph Studio instead of failing |
| `CACHE_STATS_ENABLED` | `true` | Track hit and miss counts |
| `CACHE_STATS_TTL` | `5` | Seconds statistics are cached |
| `CACHE_COALESCING_ENABLED` | `true` | Send one Graph Studio query for identical concurrent requests |
| `CACHE_COALESCING_TIMEOUT_MS` | `30000` | How long waiting requests wait for that query |

## Ontology cache

| Variable | Default | Description |
|---|---|---|
| `ONTO_CACHE_ENABLED` | `true` | Cache ontology lookups for editor completion and SPARQi |
| `ONTO_CACHE_TTL` | `60` | Minutes before an entry is reloaded in the background |
| `ONTO_CACHE_MAX_ENTRIES` | `20` | Ontologies (distinct sources) kept at once |
| `ONTO_CACHE_QUERY_TIMEOUT` | `30` | Seconds allowed for an ontology query |
| `ONTO_CACHE_QUERY_LIMIT` | `1000` | Most elements read per query |

## Health checks

| Variable | Default | Description |
|---|---|---|
| `HEALTH_CHECK_ENABLED` | `true` | Check datasources on a schedule |
| `HEALTH_CHECK_INTERVAL_CRON` | `0 0/2 * * * ?` | When (every two minutes) |
| `HEALTH_CHECK_FAILURE_THRESHOLD` | `-1` | Stop a datasource's routes after this many failed checks in a row; `-1` never stops them |

## Live updates

| Variable | Default | Description |
|---|---|---|
| `QTT_EVENTS_INTERVAL` | `5s` | How often the server rescans health and metrics while a stream is open |
| `QTT_EVENTS_KEEP_ALIVE` | `20s` | Keep-alive comment interval |
| `QTT_EVENTS_MAX_AGE` | `10m` | Each stream ends after this long; browsers reconnect |
| `QTT_EVENTS_MAX_SUBSCRIBERS` | `200` | Open streams allowed; beyond that the endpoint answers `503` and browsers poll |

## SPARQi

Details: [SPARQi setup](../admin/sparqi.md).

| Variable | Default | Description |
|---|---|---|
| `SPARQI_ENABLED` | `false` | Turn on the assistant |
| `SPARQI_LLM_BASE_URL` | (none) | OpenAI-compatible API URL. **Required** when enabled |
| `SPARQI_LLM_API_KEY` | (none) | API key. **Required** when enabled |
| `SPARQI_LLM_MODEL` | (none) | Model or deployment name. **Required** when enabled |
| `SPARQI_LLM_TIMEOUT` | `90` | Seconds to wait for a reply |
| `SPARQI_LLM_TEMPERATURE` | `0.7` | Sampling temperature (0.0–1.0) |
| `SPARQI_LLM_MAX_TOKENS` | `4000` | Longest reply |
| `SPARQI_SESSION_TIMEOUT` | `60` | Minutes of inactivity before a conversation ends |
| `SPARQI_MAX_CONVO_HISTORY` | `50` | Messages kept per conversation |
| `SPARQI_LOG_MESSAGES` | `false` | Log full LLM requests and responses, including any data in them |
| `SPARQI_METRICS_ENABLED` | `true` | Record usage for Settings › SPARQi |
| `SPARQI_INPUT_TOKEN_COST` | `2.50` | USD per million input tokens, for the cost estimate |
| `SPARQI_OUTPUT_TOKEN_COST` | `10.00` | USD per million output tokens |

## Logging

| Variable | Default | Description |
|---|---|---|
| `QUARKUS_LOG_LEVEL` | `INFO` | Root log level |
| `QUARKUS_LOG_CATEGORY__<CATEGORY>__LEVEL` | — | Level for one logger, with dots as underscores, for example `QUARKUS_LOG_CATEGORY__COM_INOVEXCORP__LEVEL=DEBUG` |

## Any other property

Every other setting is a property in the application's `application.properties` (packaged in the image). Override any
of them without rebuilding, either as a Java system property in `JAVA_OPTS` or as an environment variable: upper-case
the name and replace every character that isn't a letter or digit with `_`.

```bash
# -Dcom.inovexcorp.queryservice.scheduler.CleanMetrics.minutesToLive=1440
COM_INOVEXCORP_QUERYSERVICE_SCHEDULER_CLEANMETRICS_MINUTESTOLIVE=1440
```

Properties you might want to change:

| Property | Default | Description |
|---|---|---|
| `com.inovexcorp.queryservice.scheduler.CleanMetrics.minutesToLive` | `30` | Minutes of metrics history kept |
| `com.inovexcorp.queryservice.scheduler.QueryMetrics.scheduler.expression` | `0 0/1 * * * ?` | When metrics are sampled |
| `com.inovexcorp.queryservice.scheduler.CleanMetrics.scheduler.expression` | `0 0/1 * * * ?` | When old metrics are removed |
| `com.inovexcorp.queryservice.scheduler.CleanHealthRecords.daysToLive` | `7` | Days of health-check history kept |
| `com.inovexcorp.queryservice.scheduler.CleanHealthRecords.scheduler.expression` | `0 0 0 * * ?` | When old health records are removed (midnight) |
| `com.inovexcorp.queryservice.routebuilder.templateLocation` | `data/templates/` | Where template copies are written, relative to the working directory |
| `quarkus.datasource.<kind>.jdbc.max-size` | `10` | Database connection pool size (`<kind>`: `derby`, `postgresql`, `mssql`) |

Cron expressions have six fields: `second minute hour day-of-month month day-of-week`.

## Bundled drivers

| Database | Driver version |
|---|---|
| Apache Derby | 10.16.1.1 (opens databases created by Derby 10.14 in soft-upgrade mode) |
| PostgreSQL | 42.7.13 |
| SQL Server | 13.4.0.jre11 |
