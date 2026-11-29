# Security

QTT has two separate doors, each with its own controls:

| Door | Who uses it | Controlled by |
|---|---|---|
| **Web UI and management API** (`/`, `/queryrest/api`) | People and automation managing QTT | [Single sign-on](#single-sign-on-oidc) and roles |
| **Query routes** (`/query/<route-id>`) | Applications fetching data | Each route's [access setting](#securing-the-query-endpoints): open, or a token or API key |

**Out of the box both are open**, so QTT is easy to evaluate. Before sharing a deployment, work through the
[checklist](#production-checklist).

## Single sign-on (OIDC)

With sign-in on, users sign in through your organization's OpenID Connect identity provider (IdP) before they can
use the UI or the management API. Without it, anyone who can reach ports 8080/8443 can change everything, and QTT logs
a warning at every startup.

Sign-in does not protect the query routes; those follow their own access settings.

### Roles

| Role | Can |
|---|---|
| `qtt-viewer` | See everything: metrics, routes and templates, datasources (never their passwords), settings |
| `qtt-editor` | Everything a viewer can, plus create, change, start, stop, clone and delete routes; clear a route's cache; run template tests; use SPARQi; trigger a health check |
| `qtt-admin` | Everything an editor can, plus manage datasources (they hold the Graph Studio credentials), test connections, clear every cache, and manage API keys |

A signed-in user with none of these roles sees a "No access" page. The exact role needed by each API endpoint is
listed in the [API Reference](../reference/api.md#authentication-and-roles).

Grant roles in either of two ways:

- Give users or groups IdP roles named exactly `qtt-viewer`, `qtt-editor` or `qtt-admin`.
- Map roles or groups you already have: `OIDC_VIEWER_GROUPS`, `OIDC_EDITOR_GROUPS` and `OIDC_ADMIN_GROUPS` each take
  a comma-separated list of names, matched exactly (case-sensitive).

### Turning it on

```bash
docker run -d --name qtt -p 8443:8443 \
  -e OIDC_ENABLED=true \
  -e OIDC_AUTH_SERVER_URL=https://keycloak.example.com/realms/example \
  -e OIDC_CLIENT_ID=qtt \
  -e OIDC_CLIENT_SECRET="$(cat ./secrets/qtt_client_secret)" \
  -e OIDC_ADMIN_GROUPS=platform-admins \
  docker.io/inovexis/qtt:2.0.0
```

`OIDC_AUTH_SERVER_URL` is the issuer URL; QTT reads everything else from its `/.well-known/openid-configuration`.
Startup then logs `Sign-in required for the UI and management API (OIDC issuer …)`, and the Settings page's
**Sign-in** section shows the settings in effect. All sign-in settings are in the
[Configuration Reference](../reference/configuration.md#sign-in-oidc).

### Setting up Keycloak

Keycloak is the identity provider QTT is tested against. `scripts/keycloak/qtt-realm.json` in the repository is a
complete test realm (with test passwords; use it as a reference only).

1. **Client for QTT**: create an OpenID Connect client, for example `qtt`.
    - Client authentication: on (confidential). Copy its secret into `OIDC_CLIENT_SECRET`.
    - Standard flow: on.
    - Valid redirect URIs: `https://qtt.example.com/*` (the URL users open QTT at).
    - Valid post logout redirect URIs: `+`.
2. **Audience**: add a mapper to the client (Client scopes → `qtt-dedicated` → Add mapper → By configuration →
   Audience) with *Included Client Audience* `qtt` and *Add to access token* on. Without it, bearer tokens are
   rejected because they aren't issued for QTT.
3. **Roles**: create realm roles `qtt-viewer`, `qtt-editor` and `qtt-admin` and assign them to users or groups, or
   map existing roles with `OIDC_*_GROUPS`.
4. **Automation** (optional): for scripts and CI, create a second confidential client (for example `qtt-ci`) with
   *Service accounts roles* on and standard flow off, give its service account a QTT role, and add the same audience
   mapper.

Keycloak puts realm roles in the access token, where QTT reads them by default. To use groups instead, add a *Group
Membership* mapper (claim `groups`, *Full group path* off, added to the access token), set `OIDC_ROLES_CLAIM=groups`,
and map the group names with `OIDC_*_GROUPS`.

### Other identity providers

Any OpenID Connect provider should work; only Keycloak is tested.

- **Microsoft Entra ID**: `OIDC_AUTH_SERVER_URL=https://login.microsoftonline.com/<tenant-id>/v2.0`. Define app roles
  on the app registration and assign them; set `OIDC_ROLES_CLAIM=roles` and `OIDC_ROLES_SOURCE=idtoken` (the access
  token Entra issues at sign-in is meant for Microsoft Graph). Prefer app roles to groups: group claims are object IDs
  and are omitted for users in more than 200 groups.
- **Okta**: add a `groups` claim to the authorization server (filtered to the groups QTT needs), then
  `OIDC_ROLES_CLAIM=groups` and map the names with `OIDC_*_GROUPS`.
- Providers without RP-initiated logout (for example Google) end only the QTT session at sign-out.

### Identity provider with a private CA

```bash
-v /path/to/idp-ca.p12:/opt/qtt/etc/idp-ca.p12:ro \
-e OIDC_TRUSTSTORE_FILE=/opt/qtt/etc/idp-ca.p12 \
-e OIDC_TRUSTSTORE_PASSWORD=changeit \
-e OIDC_TRUSTSTORE_TYPE=PKCS12     # or JKS, or PEM (a certificate file; no password)
```

### Several instances

Sessions live in encrypted cookies, so any instance can serve any user. Give every instance the same
`OIDC_CLIENT_SECRET` and, if you set one, the same `OIDC_SESSION_SECRET` (at least 32 characters).

Behind a TLS-terminating proxy, also set `QTT_BEHIND_PROXY` and `QTT_TRUSTED_PROXIES`
([Behind a reverse proxy](installation.md#behind-a-reverse-proxy)).

### Calling the management API from scripts

With sign-in on, scripts send a bearer token from the IdP, for example with Keycloak's client-credentials grant:

```bash
TOKEN=$(curl -s https://keycloak.example.com/realms/example/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=qtt-ci -d client_secret="$QTT_CI_SECRET" | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" https://qtt.example.com/queryrest/api/routes
```

Bearer-token requests need no other headers. (The browser UI uses a session cookie; state-changing requests made with
that cookie must carry an `X-Requested-With` header, which the UI adds, to protect against cross-site request
forgery.)

### API docs

Swagger UI at `https://qtt.example.com/api-docs` documents the management API and lets you try calls. It needs the
same sign-in as the UI, and each operation lists the QTT role it requires. Signed in, "Try it out" uses your browser
session (Swagger adds the `X-Requested-With` header). Tools that read the spec, such as client generators or
Postman, fetch `/api-docs/openapi` with a bearer token as above. The query routes (`/query/*`) aren't described there.
It's linked from the user menu and the quick-actions bar. Set `QTT_API_DOCS_ENABLED=false` to turn the docs off
(the links disappear too). With sign-in off, the docs are as open as the API itself.

The docs list every endpoint, parameter and required role, but never data or secrets. Turn them off if you'd rather
not publish the API's shape to everyone who can reach the UI. Behind a reverse proxy, `/api-docs` falls under the
same rules as the UI (see the [nginx example](installation.md#behind-a-reverse-proxy)).

### If the identity provider is down

Users can't sign in while the IdP is unreachable, and there is no local fallback login. To get back in, restart QTT
with `OIDC_ENABLED=false`. That opens the UI and API to anyone who can reach them, so do it only on a network you
control, and turn sign-in back on as soon as the IdP returns.

## Securing the query endpoints

Applications call routes at `https://<host>:8443/query/<route-id>`. Each route has an **access** setting, edited on
the route's page or sent as `accessPolicy` to the routes API:

| Access | Who can call the route |
|---|---|
| `default` | Follows `QUERY_AUTH_DEFAULT` (`open` unless you change it) |
| `open` | Anyone who can reach the server; credentials are ignored (but invalid ones are refused) |
| `authenticated` | A caller with an OIDC access token carrying the `qtt-query` role, or a QTT API key that names the route (or `*`) |

**Routes are open by default** (`QUERY_AUTH_DEFAULT=open`). Close routes one at a time, or set
`QUERY_AUTH_DEFAULT=authenticated` to close every route left at `default`; routes set explicitly to `open` stay open.
At startup QTT logs how many routes are open; the routes list marks each route with a globe (open) or a lock
(authenticated); and the Settings page warns while any route is open.

Callers send their credential as a bearer token:

```bash
curl -H "Authorization: Bearer $QTT_TOKEN" https://qtt.example.com/query/books-search?author=butler
```

| Situation | Response |
|---|---|
| Open route | 200 |
| Authenticated route, no credential | 401 with `WWW-Authenticate: Bearer` (never a redirect to sign-in) |
| Invalid, expired or revoked token or key, on any route | 401 |
| Valid credential without access to the route | 403; the body names the missing roles (`missingRoles`) or the key's scope |
| Route being changed right now | 503 with `Retry-After: 1` |
| Route that doesn't exist: anonymous caller / caller with a valid credential | 401 / 404 (anonymous callers can't tell a missing route from a protected one) |
| A method the route doesn't accept | 405 with `Allow` |

### The `qtt-query` role

Applications with an OIDC token need the `qtt-query` role. It is separate from the UI roles: an admin can't call
authenticated routes without it, and `qtt-query` alone gives no access to the UI. Grant it as an IdP role named
`qtt-query`, or map existing roles or groups with `OIDC_QUERY_GROUPS`.

For an application, create a confidential client with a service account, give the service account `qtt-query`, and
add the audience mapper ([Setting up Keycloak](#setting-up-keycloak)). The application then uses the
client-credentials grant:

```bash
TOKEN=$(curl -s https://keycloak.example.com/realms/example/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=reporting-app -d client_secret="$SECRET" | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" https://qtt.example.com/query/books-search
```

### Required roles

An authenticated route can also list **required roles** (comma-separated, for example `finance-apps`). An OIDC caller
then needs `qtt-query` and every listed role (IdP role or group names, matched after `OIDC_*_GROUPS` mapping). An API
key holds no IdP roles, so it can call such a route only if the key names the route; a `*` key doesn't reach it.

### API keys

API keys suit applications that don't use your identity provider, and deployments without sign-in. Admins manage
them on the Settings page ([Creating an API key](../user-guide/settings.md#creating-an-api-key)) or through the API
(`/queryrest/api/apikeys`).

- A key looks like `qtt_<id>_<secret>`. It is shown **once**, when created; QTT stores only a SHA-256 hash of the
  secret.
- A key names the routes it may call, or `*` for every authenticated route without required roles. Open routes accept
  any valid key.
- Keys expire after `QUERY_API_KEY_MAX_DAYS` days (365 by default) unless created with a shorter expiry. With
  `QUERY_API_KEY_MAX_DAYS=0`, keys may be created without an expiry.
- Revoking a key takes effect within 30 seconds on every instance (at once on the instance that revoked it). To rotate
  a key, create a second one, switch the application over, then revoke the first.
- Keys work on `/query` only, never on the management API.
- Send keys only in the `Authorization` header, never in a URL, and keep them out of browser code.

### Calling routes from a browser

A web application on another origin needs CORS. List the allowed origins in `QUERY_CORS_ORIGINS` (comma-separated, or
`*`). QTT then answers preflight requests for `/query/*`, allowing `GET`, `POST`, the `Authorization` and
`Content-Type` headers, and no cookies. The management API never allows cross-origin requests. Browser applications
should send an OIDC access token from their own sign-in, not an API key.

### What callers and templates can see

- Templates read query parameters and request headers (`headers.*`), but QTT removes `Authorization`, `Cookie`,
  `Proxy-Authorization`, `Forwarded` and `X-Forwarded-*` first, so a template can't forward a caller's credentials.
- Responses carry `Content-Type` and nothing echoed from the request. The `anzo.query`, `anzo.query_duration` and
  `anzo.graphmart` headers, which reveal the generated SPARQL, are sent only with `QUERY_DEBUG_HEADERS=true`.
- All callers of a route share its cache: access decides who may call a route, not what data each caller sees.
  Graph Studio is always queried with the datasource's stored service account, so give that account access only to
  what the routes should expose.

### Exposing only the query routes

The query routes share ports 8443/8080 with the UI, so separate them by path at your reverse proxy: expose `/query/`
to the networks your applications use, and keep `/` and `/queryrest/` internal. See the nginx example in
[Behind a reverse proxy](installation.md#behind-a-reverse-proxy).

## Templates

Editors write templates that run on the server, so templates are rendered with FreeMarker's safeguards for untrusted
templates: no `?new` or `?api`, no `<#include>` or `<#import>`, and no Java methods on request objects
([What templates can't do](../user-guide/templates.md#what-templates-cant-do)).

FreeMarker does **not** escape request values. A template that pastes a parameter into the query unescaped lets
callers inject SPARQL, limited only by what the datasource's service account can read. Review templates for
[safe use of request values](../user-guide/templates.md#using-request-values-safely), and give the service account
read-only access.

## Graph Studio credentials

Datasource passwords are **write-only** through the API: no response ever contains one. Changing a datasource's URL
or username requires the password again, so stored credentials can't be redirected to another server.

**Encrypt them at rest** with AES-256-GCM:

```bash
PASSWORD_ENCRYPTION_ENABLED=true
PASSWORD_ENCRYPTION_KEY=$(openssl rand -base64 32)
PASSWORD_ENCRYPTION_SALT=$(openssl rand -base64 16)
```

- Passwords are encrypted on every write and decrypted only when QTT connects to Graph Studio.
- At startup, passwords stored in plain text (from before encryption was on) are encrypted.
- A value that looks encrypted but doesn't decrypt with the configured key is left alone and logged, so starting once
  with the wrong key does no damage: restart with the right key.
- There is no automatic re-encryption with a new key. After changing the key or salt, re-enter each datasource's
  password.
- Keep the key and salt in your secret store. Losing them means re-entering every password.

## Audit trail

Routes and datasources record who created and last changed them and when, shown on their pages and returned as
`audit` by the API. Startup and security events (sign-in configuration, open routes) are logged to the console.

## Production checklist

- [ ] **Sign-in on** (`OIDC_ENABLED=true`), with roles granted to the right groups.
- [ ] **Routes closed** that shouldn't be public (`QUERY_AUTH_DEFAULT=authenticated`, or per route).
- [ ] **TLS** with a trusted certificate, at QTT or at the proxy; the bundled self-signed keystore replaced.
- [ ] **Only `/query/` exposed** to application networks; the UI and `/queryrest/` kept internal.
- [ ] **Datasource passwords encrypted** (`PASSWORD_ENCRYPTION_*`), key and salt in your secret store.
- [ ] **Least-privilege service accounts**: Graph Studio accounts read-only and limited to the needed graphmarts;
      the database account limited to QTT's own database.
- [ ] **Templates reviewed** for escaped request values.
- [ ] **Secrets** passed as environment variables from a secret store (QTT doesn't read `*_FILE` variables), never
      baked into images or committed compose files.
- [ ] **Debug headers off** (`QUERY_DEBUG_HEADERS` unset) unless a client needs them.
- [ ] **Rate limiting** at the proxy if routes are reachable from untrusted networks.

### Least-privilege database account

QTT creates and alters its own tables, so its account needs DDL rights in its own database, and nothing more:

```sql
-- PostgreSQL
CREATE DATABASE qtt;
CREATE USER qtt WITH PASSWORD 'change-me';
ALTER DATABASE qtt OWNER TO qtt;
```

```sql
-- SQL Server
CREATE DATABASE qtt;
CREATE LOGIN qtt WITH PASSWORD = 'Change-me-1';
USE qtt;
CREATE USER qtt FOR LOGIN qtt;
ALTER ROLE db_owner ADD MEMBER qtt;
```

### Rate limiting with nginx

```nginx
limit_req_zone $binary_remote_addr zone=qtt_query:10m rate=20r/s;

location /query/ {
    limit_req zone=qtt_query burst=40 nodelay;
    proxy_pass https://qtt:8443;
}
```
