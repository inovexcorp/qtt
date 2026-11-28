# Query Templating Tool (QTT)

QTT turns SPARQL queries against Altair Graph Studio (Anzo) into simple REST endpoints. A graph specialist writes a
query once, as a FreeMarker template with parameters; applications call it like any API and get JSON-LD back,
without writing SPARQL.

```bash
curl "https://qtt.example.com/query/books-search?author=butler&limit=10"
```

![The QTT Routes page](docs/images/routes-list.webp)

**Documentation:** [`docs/`](docs/index.md)

## How it works

```
HTTP request → FreeMarker template → SPARQL → Graph Studio → JSON-LD response
```

1. An application calls a route, for example `GET /query/books-search?author=butler`.
2. QTT checks the caller may use the route, and renders the route's template into SPARQL.
3. The query runs against the route's Graph Studio graphmart (or is answered from the Redis cache).
4. The results come back as JSON-LD.

## Features

- **Routes without code**: create, change and publish query endpoints from the web UI or the REST API; changes take
  effect immediately.
- **Template editor**: syntax highlighting, ontology-aware completion, live syntax checking, and a Test tab that runs
  unsaved changes.
- **SPARQi** (optional): an AI assistant that knows the route's ontology and writes, explains and tests queries.
- **Live operations**: datasource health checks and per-route traffic, latency and errors, pushed to the browser.
- **Result caching**: optional Redis cache per route.
- **Security**: OpenID Connect sign-in with viewer/editor/admin roles, per-route access with OIDC tokens or API keys,
  encrypted datasource credentials, sandboxed templates, audit trail.
- **Runs anywhere containers run**: one image, Derby for evaluation, PostgreSQL or SQL Server in production.

## Quick start

```bash
docker run -d --name qtt -p 8443:8443 docker.io/inovexis/qtt:latest
```

Open <https://localhost:8443> (self-signed certificate by default) and follow
[Getting Started](docs/user-guide/getting-started.md). For production, see [Installation](docs/admin/installation.md)
and [Security](docs/admin/security.md).

## Documentation

| For | Start with |
|---|---|
| Decision-makers | [Product Overview](docs/overview/index.md), [Architecture](docs/overview/architecture.md) |
| Users | [Getting Started](docs/user-guide/getting-started.md), [Working with Routes](docs/user-guide/routes.md), [Writing Templates](docs/user-guide/templates.md) |
| Administrators | [Installation](docs/admin/installation.md), [Security](docs/admin/security.md), [Monitoring](docs/admin/monitoring.md), [Upgrading to 2.0](docs/admin/upgrading-to-2.0.md) |
| Integrators | [API Reference](docs/reference/api.md), [Configuration Reference](docs/reference/configuration.md) |
| Contributors | [Development Setup](docs/contributing/development-setup.md) |

## Building from source

Requires Java 25, Maven 3.6+, Node.js (version in `query-service-web/.nvmrc`) and Docker or Podman.

```bash
make build         # full build with tests (Java and Angular)
make run           # run on https://localhost:8443
make build_docker  # build the container image inovexis/qtt:latest
```

See [Development Setup](docs/contributing/development-setup.md) for the module layout, test suites and local stacks.

## License

MIT; see [LICENSE](LICENSE).
