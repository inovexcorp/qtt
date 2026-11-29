# Troubleshooting

Start with three places:

1. **The log** (`docker logs qtt`). Most problems are named there. Raise detail with
   `QUARKUS_LOG_CATEGORY__COM_INOVEXCORP__LEVEL=DEBUG` ([Logs](monitoring.md#logs)).
2. **Settings › Overview**: a warning on any subsystem that needs attention.
3. **Datasources**: whether Graph Studio is reachable.

API examples below assume sign-in is off; with sign-in on, add `-H "Authorization: Bearer $TOKEN"`
([Calling the management API from scripts](security.md#calling-the-management-api-from-scripts)).

## Calling a route

### 401 or 403

```text
curl https://qtt.example.com/query/books-search
401 Unauthorized   WWW-Authenticate: Bearer realm="qtt"
```

- **401 without a credential**: the route is authenticated (or `default` with `QUERY_AUTH_DEFAULT=authenticated`).
  Send `Authorization: Bearer <token or API key>`, or set the route to open. A route that doesn't exist also answers
  anonymous callers with 401: check the route ID.
- **401 with a credential**: the token is invalid or expired, was issued for another application (Keycloak needs the
  audience mapper on the calling client), or the API key is wrong, expired or revoked. Bad credentials are refused
  even on open routes. With sign-in off, OIDC tokens can't be checked at all; use an API key.
- **403**: the credential is valid but lacks access: a token without `qtt-query` (the admin role doesn't include it),
  a required role missing from the token, or an API key that doesn't name the route (a `*` key doesn't reach routes
  with required roles). The body says which: `missingRoles` lists the roles the token lacks. If a listed role is one
  the user has, check its spelling on the route and the group mapping (`OIDC_QUERY_GROUPS`, the token's `groups`
  claim).

### 404

- The route doesn't exist, or it is **stopped**. Check its state on the Routes page; a stopped route's row says why.
- The URL is wrong: routes are at `/query/<route-id>`. Calling `/<route-id>` (the 1.x form) returns the web UI's
  HTML instead of data.

### 400 `TEMPLATE_ERROR` or `QUERY_ERROR`

- `TEMPLATE_ERROR` with "needs a value that the request did not provide": the template uses a parameter the request
  didn't send. Send it, or make it optional in the template ([Optional values](../user-guide/templates.md#optional-values-and-defaults)).
- `TEMPLATE_ERROR` naming a sandbox rule: the template uses `?new`, `?api`, `<#include>` or a Java method
  ([What templates can't do](../user-guide/templates.md#what-templates-cant-do)).
- `QUERY_ERROR`: Graph Studio rejected the generated SPARQL. Run the same request on the route's **Test** tab and look
  at **SPARQL it built**.

### 502 or 503

| Response | Cause |
|---|---|
| `502` "Backend Server Error" | Graph Studio returned an error; the message includes it |
| `503` with `status: DISABLED` | The route's datasource is disabled |
| `503` without a status | Graph Studio couldn't be reached, timed out, or rejected the service account |
| `503` with `Retry-After: 1` | The route is being saved right now; retry after a second |

Check the datasource's page for its health and last error ([When a datasource is down](../user-guide/datasources.md#when-a-datasource-is-down)).

### Slow responses

1. On **Metrics**, switch **Exchanges per minute** to **Avg time** to see when it started and which routes.
2. Did the template change recently? Look for missing filters, unbounded `OPTIONAL`s or a missing `LIMIT`; ask SPARQi
   to review it.
3. Is Graph Studio busy? Check its own monitoring and query logs. Many routes on one datasource share it.
4. Turn on [caching](caching.md) for routes whose data doesn't change by the second.

### A browser application gets a CORS error

Add its origin to `QUERY_CORS_ORIGINS` ([Calling routes from a browser](security.md#calling-routes-from-a-browser)).

## Datasources

### A datasource is down

The card and the datasource's page show the error from the last check:

| Error | Fix |
|---|---|
| `Connection refused`, `Timeout`, unknown host | QTT can't reach the server: check the URL, DNS, firewalls and proxies between QTT and Graph Studio. Test from the container: `docker exec qtt curl -sI https://graphstudio.example.com` |
| `401` / `403` | Wrong username or password, or the account lacks access. Enter the password again on the datasource's page |
| Certificate errors | The server's certificate isn't trusted: fix the certificate, or turn off **Validate HTTPS certificates** for test servers only |

After a fix: **Test connection**, then **Check now**.

### Routes stay stopped after the datasource recovered

Routes stopped by the health check threshold are not restarted automatically. Use **Start them** in the banner on the
Routes page ([Routes stopped by the health check](../user-guide/routes.md#routes-stopped-by-the-health-check)).

## Sign-in

Sign-in problems are logged by `io.quarkus.oidc`; raise it to see the details:
`QUARKUS_LOG_CATEGORY__IO_QUARKUS_OIDC__LEVEL=DEBUG`.

| Symptom | Cause and fix |
|---|---|
| The IdP shows "Invalid parameter: redirect_uri" | The client's valid redirect URIs don't match the URL QTT sends. Behind a TLS proxy, QTT builds `http://` URLs: set `QTT_BEHIND_PROXY=true` (and `QTT_TRUSTED_PROXIES`) and have the proxy send `X-Forwarded-Proto`, or set `OIDC_FORCE_HTTPS_REDIRECT=true` |
| Scripts get `401` with a valid token | The token isn't issued for QTT; the log shows `Audience (aud) claim … doesn't contain an acceptable identifier`. Add an audience mapper for `qtt` to the calling client, or set `OIDC_TOKEN_AUDIENCE` |
| `401` with `Issuer (iss) claim value … doesn't match` | `OIDC_AUTH_SERVER_URL` differs from the issuer in the tokens (`http` vs `https`, or an internal vs public host). Use the public issuer URL; for Keycloak behind a proxy, set its `--hostname` |
| Everyone sees "No access to QTT" | QTT finds no QTT role in the token. Check `OIDC_ROLES_CLAIM` / `OIDC_ROLES_SOURCE` for your IdP, and that names in `OIDC_*_GROUPS` match the token exactly (case-sensitive) |
| A `502` from the proxy right after signing in | The sign-in response's cookies (about 5 KB) exceed the proxy's response header buffer; nginx logs *upstream sent too big header*. nginx: `proxy_buffer_size 32k; proxy_buffers 8 32k; proxy_busy_buffers_size 64k;` ([Running behind a reverse proxy](reverse-proxy.md#nginx)) |
| A `400` or blank page from the proxy after login | The session cookies exceed the proxy's request header limit. nginx: `large_client_header_buffers 4 32k;`. Grant access with a few roles rather than many groups |
| Startup fails with an SSL handshake error to the IdP | The IdP's certificate is from a private CA: set `OIDC_TRUSTSTORE_FILE` ([Identity provider with a private CA](security.md#identity-provider-with-a-private-ca)) |
| Your scripts' state-changing requests get `403` | They use a browser session cookie without `X-Requested-With`. Use a bearer token instead |
| Users are signed out of QTT but not the IdP | The IdP doesn't support RP-initiated logout; only the QTT session ends |
| Nobody can sign in because the IdP is down | See [If the identity provider is down](security.md#if-the-identity-provider-is-down) |

## The database

```text
jakarta.persistence.PersistenceException: Unable to acquire connection
```

1. Is the database running and reachable from the container? (`pg_isready -h <host>`, or `docker exec qtt` with a
   TCP check.)
2. Is `DB_URL` right, and does its prefix match the database (`jdbc:postgresql:`, `jdbc:sqlserver:`)? The Settings
   page's **System** shows the database QTT detected.
3. Do `DB_USER` and `DB_PASSWORD` match, and may the account create tables?
4. Under heavy load, raise the pool size ([Connection pool](databases.md#connection-pool)).

## Caching

**"Disconnected" on Settings › Caching, or cached routes slower than expected**

1. Is Redis up? `docker exec <redis> redis-cli -a "$REDIS_PASSWORD" ping` should answer `PONG`.
2. Are `REDIS_ENABLED=true`, `REDIS_HOST`, `REDIS_PORT` and `REDIS_PASSWORD` set as expected
   (`docker exec qtt env | grep REDIS_`)?
3. `GET /queryrest/api/routes/cache/info` shows `connected` and the last error.

With `CACHE_FAIL_OPEN=true` (the default), routes keep working without Redis, just uncached.

**Low hit rate**: requests that differ slightly get different cache entries; normalize values in the template, and
check the TTL isn't too short ([How results are keyed](caching.md#how-results-are-keyed)).

## The web UI

| Symptom | Cause and fix |
|---|---|
| Pages show **Reconnecting** instead of **Live** | A proxy buffers or cuts the live-updates stream. Pages still update by polling. See [Running behind a reverse proxy](reverse-proxy.md) |
| Endpoint URLs in the UI are wrong (internal host name) | Set `QUERY_BASE_URL` to the public query URL |
| No SPARQi button | SPARQi is off, or you don't have the editor role ([SPARQi setup](sparqi.md#troubleshooting)) |
| Buttons are missing | Your role doesn't allow those actions; Settings › Sign-in shows the role you have |

## After upgrading from 1.x

See [Verifying the upgrade](upgrading-to-2.0.md#verifying-the-upgrade) and the breaking changes listed there. The most
common problem is callers still using `http://<host>:8888/<route-id>`; the URL is now `/query/<route-id>` on port
8443 or 8080.
