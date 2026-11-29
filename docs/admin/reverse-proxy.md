# Running Behind a Reverse Proxy

Most production deployments put QTT behind a reverse proxy such as nginx, Caddy, HAProxy, Traefik, a Kubernetes
ingress or a cloud load balancer. The proxy:

- **terminates TLS** with a trusted certificate, so you don't have to manage a Java keystore;
- **publishes QTT under one hostname** on port 443, instead of `:8443`;
- **separates audiences by path**: applications reach the query routes, while the UI and management API stay on
  the staff network;
- adds **rate limiting, access logs and security headers** in one place.

This page lists what QTT needs from a proxy, then gives complete, tested configurations for
[nginx](#nginx) and [Caddy](#caddy) and the equivalent settings for [other proxies](#other-proxies).

## Checklist

| Requirement | Why | If you skip it |
|---|---|---|
| Serve QTT at the **root of its own hostname** | The UI calls `/queryrest/...` and `/logout` by absolute path | The UI loads but every API call fails under a sub-path like `/qtt/` |
| Send **`Host`** (or `X-Forwarded-Host`) and **`X-Forwarded-Proto`**; set `QTT_BEHIND_PROXY=true` | QTT builds the sign-in redirect URL from them | The IdP rejects sign-in with *Invalid parameter: redirect_uri* |
| Allow **large headers in both directions** (at least 16 KB, 32 KB recommended) | Sign-in sessions live in encrypted cookies. The sign-in response sets about 5 KB of cookies, and every later request sends them back | **`502` right after signing in** (nginx: *upstream sent too big header*), or `400` on later requests |
| **Don't buffer or compress** `/queryrest/api/events` | It's a long-lived server-sent events stream | Pages show **Reconnecting** and fall back to slower polling |
| **Read timeout of 120 s** or more | SPARQi waits up to 90 s for the LLM, and slow SPARQL queries can take as long | `504` from the proxy on long SPARQi replies or slow routes |
| Accept **request bodies up to 32 MB** | Route templates are uploaded as form fields of up to 16 MB | `413` when saving a large template |
| Set `QUERY_BASE_URL` to the public query URL | The UI shows endpoint URLs for callers to copy | The UI shows internal host names |

## Paths QTT serves

Everything is on the same ports (8080 HTTP, 8443 HTTPS). Use these paths to decide who can reach what:

| Path | What it is | Who needs it |
|---|---|---|
| `/query/<route-id>` | Query routes | Applications calling routes |
| `/` (static files) | Web UI | Staff |
| `/queryrest/api/...` | Management API used by the UI and scripts | Staff, automation |
| `/queryrest/api/events` | Live updates for the UI (server-sent events) | Staff (same as the UI) |
| `/api-docs`, `/api-docs/openapi` | Swagger UI and the OpenAPI document | Staff, automation |
| `/logout` | Ends the sign-in session | Staff (same as the UI) |

With sign-in on, the identity provider redirects back to the page the user first asked for, such as
`https://qtt.example.com/`, so no separate callback path needs to be opened.

QTT has no unauthenticated health endpoint. For load-balancer health checks, probe the TCP port or an open route
([Monitoring](monitoring.md)).

## Configure QTT

Set these on the QTT container:

| Variable | Value | Notes |
|---|---|---|
| `QTT_BEHIND_PROXY` | `true` | Honor `X-Forwarded-Proto`, `X-Forwarded-Host`, `X-Forwarded-For` and `X-Forwarded-Prefix`. The standard `Forwarded` header is **not** used, so send the `X-Forwarded-*` headers |
| `QTT_TRUSTED_PROXIES` | the proxy's address, CIDR or host name, comma-separated | Headers from other senders are ignored. **Left empty, every sender is trusted**, so anyone who can reach QTT's ports directly can forge them. Prefer IP addresses or CIDRs: host names are looked up on each request |
| `OIDC_FORCE_HTTPS_REDIRECT` | `true` | Only if the proxy can't send `X-Forwarded-Proto`. Forces `https://` in sign-in redirect URLs |
| `QUERY_BASE_URL` | for example `https://qtt.example.com/query` | The public URL of the query routes, including `/query` |

For example, with the proxy on a container network:

```bash
QTT_BEHIND_PROXY=true
QTT_TRUSTED_PROXIES=10.89.0.0/24
QUERY_BASE_URL=https://qtt.example.com/query
```

!!! tip "Don't publish QTT's ports"
    Once the proxy is in place, don't publish 8080 or 8443 on the host (drop `-p`/`PublishPort`). Put QTT and the
    proxy on a private network, so the proxy is the only way in and its access rules can't be bypassed.

### Plain HTTP or HTTPS to QTT?

| Upstream | When | Setup |
|---|---|---|
| `http://qtt:8080` | The proxy and QTT share a host or a private container network | Nothing more to do. The examples below use this |
| `https://qtt:8443` | Traffic between the proxy and QTT crosses a network you don't trust | Give QTT a real certificate ([TLS](installation.md#tls)) and have the proxy verify it |

## nginx

A complete server for `qtt.example.com`. The query routes are open to all networks; the UI, management API and API
docs are limited to a staff network (`10.0.0.0/8` here). Remove the `allow`/`deny` lines to expose everything.

```nginx
upstream qtt {
    server qtt:8080;
    keepalive 16;
}

server {
    listen 80;
    server_name qtt.example.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl;
    http2 on;
    server_name qtt.example.com;

    ssl_certificate     /etc/nginx/certs/qtt.crt;
    ssl_certificate_key /etc/nginx/certs/qtt.key;

    add_header Strict-Transport-Security "max-age=31536000" always;

    # Sign-in sessions live in encrypted cookies: allow large headers in both directions
    large_client_header_buffers 4 32k;
    proxy_buffer_size 32k;
    proxy_buffers 8 32k;
    proxy_busy_buffers_size 64k;

    # Route templates are uploaded as form fields of up to 16 MB
    client_max_body_size 32m;

    # SPARQi waits up to 90 s for the LLM; slow SPARQL queries can take as long
    proxy_read_timeout 120s;

    proxy_http_version 1.1;
    proxy_set_header Connection        "";
    proxy_set_header Host              $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;

    # Query routes: reachable by applications
    location /query/ {
        proxy_pass http://qtt;
    }

    # Live updates (server-sent events): never buffered or compressed
    location = /queryrest/api/events {
        allow 10.0.0.0/8;
        deny  all;
        proxy_pass http://qtt;
        proxy_buffering off;
        proxy_cache off;
        gzip off;
        proxy_read_timeout 1h;
    }

    # Web UI, management API, API docs, sign-in: staff network only
    location / {
        allow 10.0.0.0/8;
        deny  all;
        proxy_pass http://qtt;
    }
}
```

Notes:

- **The buffer settings matter.** With nginx's defaults (4 or 8 KB), the response that completes sign-in is too
  large and users get a `502` as soon as they sign in. `proxy_buffer_size` covers headers from QTT;
  `large_client_header_buffers` covers the cookies browsers send back. Raise both further if your tokens carry
  many groups.
- `proxy_set_header` directives are inherited by a `location` only if it sets none of its own. If you add one to a
  location, repeat all of them there.
- `$host` drops the port. If the proxy listens on a port other than 443, use `$http_host` so the redirect URL keeps
  it.
- QTT sends `X-Accel-Buffering: no` on the events stream, so nginx won't buffer it even without the dedicated
  location. Keep the location anyway: it also turns off `gzip`, which would buffer the stream if `text/event-stream`
  were in `gzip_types`.
- `keepalive` in the upstream, together with `proxy_http_version 1.1` and an empty `Connection` header, reuses
  connections to QTT instead of opening one per request.

**Proxying to 8443 with verification.** nginx doesn't verify upstream certificates by default. To use QTT's HTTPS
port across an untrusted network, verify it:

```nginx
upstream qtt {
    server qtt.internal.example.com:8443;
}

# in the server block
proxy_ssl_verify              on;
proxy_ssl_trusted_certificate /etc/nginx/certs/internal-ca.pem;
proxy_ssl_name                qtt.internal.example.com;
proxy_ssl_server_name         on;

# and in each location
proxy_pass https://qtt;
```

### Rate limiting

Limit callers of the query routes per client address:

```nginx
# in the http block
limit_req_zone $binary_remote_addr zone=qtt_query:10m rate=20r/s;

# replaces the /query/ location above
location /query/ {
    limit_req zone=qtt_query burst=40 nodelay;
    limit_req_status 429;
    proxy_pass http://qtt;
}
```

If nginx is itself behind a load balancer, set `real_ip_header X-Forwarded-For;` and `set_real_ip_from` to the load
balancer's address, so limits apply to real clients rather than to the load balancer.

## Caddy

Caddy obtains and renews certificates automatically, redirects HTTP to HTTPS, sends the `X-Forwarded-*` headers,
streams server-sent events without buffering, and has no small header or body limits. A complete Caddyfile:

```caddy
qtt.example.com {
	header Strict-Transport-Security "max-age=31536000"

	# Query routes: reachable by applications
	handle /query/* {
		reverse_proxy qtt:8080
	}

	# Web UI, management API, live updates, API docs, sign-in: staff network only
	handle {
		@outside not remote_ip 10.0.0.0/8
		respond @outside 403
		reverse_proxy qtt:8080
	}
}
```

Notes:

- For automatic certificates, `qtt.example.com` must resolve to Caddy and ports 80 and 443 must be reachable from
  the internet. Otherwise use your own certificate with `tls /path/to/cert.pem /path/to/key.pem`, or `tls internal`
  for a test setup.
- Don't add `encode` (compression) to the block that serves `/queryrest/api/events`.
- Caddy forwards the `Host` header with its port, so the sign-in redirect URL is right even on a non-standard port.
- `QTT_TRUSTED_PROXIES` must contain the address QTT sees Caddy connecting from: its container IP or network CIDR,
  or `127.0.0.1` if both run on the same host.

**Proxying to 8443 with verification:**

```caddy
reverse_proxy https://qtt.internal.example.com:8443 {
	transport http {
		tls_trust_pool file /etc/caddy/internal-ca.pem
	}
}
```

Rate limiting isn't built into Caddy. Use the [`caddy-ratelimit`](https://github.com/mholt/caddy-ratelimit) plugin,
or rate-limit at a load balancer in front of Caddy.

## Separate hostnames for applications and staff

Rather than splitting by path on one hostname, you can give applications their own hostname that serves only the
query routes. This keeps the UI's hostname off application networks entirely and makes firewall rules simpler.

```caddy
# Applications: query routes only
data.example.com {
	handle /query/* {
		reverse_proxy qtt:8080
	}
	respond 404
}

# Staff: everything
qtt.example.com {
	@outside not remote_ip 10.0.0.0/8
	respond @outside 403
	reverse_proxy qtt:8080
}
```

The same in nginx is two `server` blocks: one for `data.example.com` with only the `/query/` location (and
`location / { return 404; }`), and one for `qtt.example.com` as above. Set
`QUERY_BASE_URL=https://data.example.com/query` so the UI shows the application-facing URL.

## Other proxies

Every proxy needs the settings from the [checklist](#checklist). Where to find them:

| Proxy | Headers and timeouts | Notes |
|---|---|---|
| **HAProxy** | `option forwardfor`, `http-request set-header X-Forwarded-Proto https if { ssl_fc }`, `timeout server 120s` | The default 16 KB buffer fits typical sign-in cookies; raise `tune.bufsize` if tokens carry many groups |
| **Traefik** | Sends `X-Forwarded-*`, keeps `Host` and streams server-sent events by default | If you set `forwardingTimeouts.responseHeaderTimeout` on a servers transport, keep it at 120 s or more |
| **Kubernetes ingress** | Most controllers send `X-Forwarded-*` | Set the controller's proxy buffer size (32 KB), body size (32 MB) and read timeout (120 s) |
| **AWS Application Load Balancer** | Sends `X-Forwarded-Proto` and `X-Forwarded-For`, and keeps `Host` | Raise the idle timeout from 60 s to 120 s for SPARQi |
| **Azure Application Gateway** | Sends `X-Forwarded-Proto` and `X-Forwarded-For` | Keep the original host name (don't override it with the backend's), and raise the request timeout from 20 s to 120 s |
| **Google Cloud load balancers** | Send `X-Forwarded-Proto` and `X-Forwarded-For`, and keep `Host` | Raise the backend service timeout from 30 s to 120 s |

When a cloud load balancer sits in front of QTT, its address range belongs in `QTT_TRUSTED_PROXIES`.

## Sign-in through a proxy

With sign-in on ([Single sign-on](security.md#single-sign-on-oidc)), register the public URL with the identity provider:

| IdP setting | Value |
|---|---|
| Valid redirect URIs | `https://qtt.example.com/*` |
| Valid post-logout redirect URIs | `https://qtt.example.com/` |

If the identity provider is behind the same proxy, give it its own hostname and its own public URL
(Keycloak: `--hostname https://sso.example.com`), and set `OIDC_AUTH_SERVER_URL` to that public URL. The issuer in
the tokens must match `OIDC_AUTH_SERVER_URL` exactly.

Sessions are kept in cookies, not on the server, so you can load-balance several QTT instances without sticky
sessions ([Several instances](security.md#several-instances)).

## Recommendations

- **Expose only `/query/`** to application networks. Keep `/`, `/queryrest/`, `/api-docs` and `/logout` on the staff
  network, or behind a separate hostname.
- **Turn sign-in on** even when the UI is limited to an internal network. Network rules decide who can reach QTT;
  sign-in decides who can change it.
- **Don't cache at the proxy.** QTT caches query results itself ([Caching](caching.md)), and responses to
  authenticated routes must never be served to other callers.
- **Don't add CORS headers at the proxy.** QTT sends them for `/query/` when `QUERY_CORS_ORIGINS` is set; adding
  them at the proxy as well produces duplicate headers that browsers reject.
- **Pass `Authorization` through unchanged.** Authenticated routes and scripts send bearer tokens or API keys in it.
  Proxies forward it by default; don't strip or replace it.
- **Rate-limit the query routes** if they're reachable from untrusted networks.
- **Send HSTS** (`Strict-Transport-Security`) once HTTPS works, as in the examples.

## Checking the setup

Run these from a machine on the staff network.

**The UI loads and sign-in redirects to the public URL.** With sign-in on, the redirect URL must start with
`https://` and your public hostname:

```bash
curl -s -o /dev/null -w '%{redirect_url}\n' https://qtt.example.com/ | grep -o 'redirect_uri=[^&]*'
# redirect_uri=https%3A%2F%2Fqtt.example.com%2F
```

`http%3A` or an internal host name means QTT isn't trusting the proxy's headers: check `QTT_BEHIND_PROXY`,
`QTT_TRUSTED_PROXIES` and that the proxy sends `X-Forwarded-Proto`.

**Sign in once in a browser.** A `502` straight after signing in means the proxy's response header buffer is too
small (nginx: `proxy_buffer_size`).

**Live updates stream.** Events should print at once, followed by a `: keep-alive` line every 20 seconds (with sign-in
on, add your session cookie or open the Metrics page and look for **Live**):

```bash
curl -N "https://qtt.example.com/queryrest/api/events?topics=datasources,metrics"
```

If nothing appears until the command ends, the proxy is buffering the stream.

**The query routes are reachable from application networks, and the UI isn't.** From an application host:

```bash
curl -s -o /dev/null -w '%{http_code}\n' https://qtt.example.com/query/<route-id>   # 200 (or 401 for an authenticated route)
curl -s -o /dev/null -w '%{http_code}\n' https://qtt.example.com/                   # 403
```

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `502` right after signing in; nginx logs *upstream sent too big header* | The sign-in response's cookies exceed the proxy's response header buffer. nginx: `proxy_buffer_size 32k; proxy_buffers 8 32k; proxy_busy_buffers_size 64k;` |
| `400` *Request Header Or Cookie Too Large* after signing in | The cookies browsers send back exceed the request header limit. nginx: `large_client_header_buffers 4 32k;`. Granting access through a few roles rather than many groups keeps tokens small |
| The IdP shows *Invalid parameter: redirect_uri* | QTT built an `http://` or internal URL. Set `QTT_BEHIND_PROXY=true`, make sure the proxy's address matches `QTT_TRUSTED_PROXIES`, and send `X-Forwarded-Proto` (the standard `Forwarded` header isn't used). Or set `OIDC_FORCE_HTTPS_REDIRECT=true` |
| The redirect URL is missing the proxy's port | nginx's `$host` drops the port: use `proxy_set_header Host $http_host;` |
| Pages show **Reconnecting** instead of **Live** | The proxy buffers, compresses or cuts the events stream. Turn off buffering and compression for `/queryrest/api/events`, and keep idle timeouts above 20 s |
| `504` from the proxy on SPARQi replies or slow routes | The proxy's read timeout is shorter than the request. Raise it to 120 s (nginx: `proxy_read_timeout`) |
| `413` when saving a route | The template exceeds the proxy's body limit. nginx: `client_max_body_size 32m;` |
| The UI loads but shows errors under a path like `/qtt/` | QTT must be served at the root of a hostname. Give it its own hostname |
| Endpoint URLs in the UI show an internal host name | Set `QUERY_BASE_URL` to the public query URL |

More sign-in problems are covered in [Troubleshooting](troubleshooting.md#sign-in).
