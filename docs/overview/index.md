# Product Overview

This page is for people deciding whether to adopt QTT: what problem it solves, what it costs to run, and how it is
secured. For how it works inside, see [Architecture](architecture.md).

## The problem

Knowledge graphs in Altair Graph Studio (formerly Anzo) hold valuable, connected data, but getting it out takes
SPARQL. Most application teams don't write SPARQL, and the ones that do end up embedding queries in their code, where
they are hard to review, tune or reuse. Every new consumer means another hand-written integration against the graph.

## What QTT does

QTT turns SPARQL queries into ordinary HTTP endpoints. A graph specialist writes a query once, as a template with
parameters, and publishes it as a **route**. Applications then call the route like any REST API:

```bash
curl "https://qtt.example.com/query/books-search?author=butler&limit=10"
```

QTT fills the parameters into the template, runs the query against Graph Studio, and returns the results as JSON-LD.
Callers never see SPARQL. Graph specialists can change or tune a query without touching the applications that use it.

![The routes list, showing each endpoint with its state, datasource health, access and live traffic](../images/routes-list.webp)

## Who it is for

| Role | What QTT gives them |
|---|---|
| **Application developers** | Stable REST endpoints with plain parameters and JSON-LD results; no SPARQL needed |
| **Graph and data specialists** | One place to write, test and publish queries, with ontology-aware autocompletion, live syntax checking and an optional AI assistant (SPARQi) |
| **Operations teams** | A single container with health checks, live metrics, caching, single sign-on and per-route access control |
| **Security and compliance** | Sign-in through your identity provider, roles, API keys, encrypted credentials and an audit trail of who changed what |

## Key capabilities

- **Routes without code.** Create, change, stop and clone query endpoints from the web UI or the REST API (with
  built-in Swagger docs). Changes take effect immediately, with no restart or redeployment.
- **Template editor.** FreeMarker templates with syntax highlighting, completion of ontology classes and properties,
  syntax checking as you type, and a Test tab that runs the route as you edit it.
- **SPARQi assistant (optional).** An LLM assistant that knows your route's ontology and template, explains and
  writes queries, and fills in realistic test requests. Works with OpenAI, Azure OpenAI, LiteLLM or local models.
- **Live operations view.** Health checks for every Graph Studio datasource, live per-route traffic, error rates and
  latency, pushed to the browser as they happen.
- **Result caching.** Optional Redis cache per route, to cut load on Graph Studio and answer repeat requests in
  milliseconds.
- **Access control.** Single sign-on (OpenID Connect) for the UI and API with viewer, editor and admin roles; each
  query route is open or requires an OIDC token or a QTT API key, optionally with extra roles.

## Footprint and performance

QTT ships as one container image (about 390 MB) and needs a database for its configuration: embedded Apache Derby
for evaluation, or PostgreSQL or SQL Server in production. Redis is optional.

Measured on the 2.0 image against the 1.x release under the same conditions (container limited to 2 CPUs and 2 GB,
PostgreSQL and Redis, a mock Graph Studio, 8 concurrent clients):

| Metric | 1.x | 2.0 |
|---|---|---|
| Cold start to API ready | 12.2 s | 2.2 s |
| Idle memory | 893 MB | 317 MB |
| Cached query throughput | 6,312 requests/s | 8,654 requests/s |
| Uncached query throughput | 1,022 requests/s | 1,215 requests/s |

Uncached throughput is bounded by Graph Studio's response time, not by QTT.

**Minimum resources:** 2 CPUs and 2 GB of memory for the container (4 GB recommended), 2 GB of disk. Details in the
[Installation guide](../admin/installation.md).

## Security at a glance

- **Sign-in:** OpenID Connect (tested with Keycloak; Microsoft Entra ID and Okta documented). Off by default for
  evaluation; turn it on for any shared deployment.
- **Roles:** `qtt-viewer`, `qtt-editor`, `qtt-admin` for the UI and management API; `qtt-query` for applications
  calling authenticated routes.
- **API keys** for applications outside your identity provider: scoped to routes, hashed at rest, shown once,
  expiring, revocable.
- **Credentials:** Graph Studio passwords are write-only through the API and can be encrypted at rest (AES-256-GCM).
- **Templates run sandboxed:** no Java object creation, file access or method calls; caller credentials are stripped
  before a template runs.
- **Audit:** routes and datasources record who created and last changed them.
- **TLS** on the built-in listener, or behind your reverse proxy.

Full details: [Security](../admin/security.md).

## Requirements

| Component | Supported |
|---|---|
| Graph database | Altair Graph Studio (Anzo) |
| Container runtime | Docker 20.10+, Podman 3.0+, or Kubernetes |
| Configuration database | Embedded Derby (evaluation), PostgreSQL 16+, SQL Server 2019+ |
| Cache (optional) | Redis 6+ |
| Identity provider (optional) | Any OpenID Connect provider |
| LLM for SPARQi (optional) | Any OpenAI-compatible API |
| Browser | Current Chrome, Edge, Firefox or Safari |

## License

QTT is open source under the [MIT License](https://github.com/inovexcorp/qtt/blob/main/LICENSE).

## Next steps

- Try it in five minutes: [Getting Started](../user-guide/getting-started.md)
- Plan a deployment: [Installation](../admin/installation.md)
- Upgrading from 1.x: [Upgrading to 2.0](../admin/upgrading-to-2.0.md)
