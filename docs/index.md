# Query Templating Tool

QTT turns SPARQL queries into simple REST endpoints. A graph specialist writes a query once, as a template with
parameters; applications call it like any API and get JSON-LD back, without ever writing SPARQL.

```bash
curl "https://qtt.example.com/query/books-search?author=butler&limit=10"
```

![The QTT Routes page: every endpoint with its state, datasource health and live traffic](images/routes-list.webp)

## Start here

| If you want to… | Read |
|---|---|
| **Decide** whether QTT fits: what it does, what it costs to run, how it's secured | [Product Overview](overview/index.md), [Architecture](overview/architecture.md) |
| **Use** QTT: connect Graph Studio, publish and test routes | [Getting Started](user-guide/getting-started.md), then the [User Guide](user-guide/routes.md) |
| **Write queries** with templates | [Writing Templates](user-guide/templates.md) |
| **Run** QTT: install, secure, monitor and upgrade it | [Installation](admin/installation.md), [Security](admin/security.md) |
| **Upgrade** from QTT 1.x | [Upgrading to 2.0](admin/upgrading-to-2.0.md) |
| **Integrate** with the API or configure every setting | [API Reference](reference/api.md) (and Swagger UI at `/api-docs` on your QTT), [Configuration Reference](reference/configuration.md) |
| **Build** QTT from source | [Development Setup](contributing/development-setup.md) |

## Try it in one command

```bash
docker run -d --name qtt -p 8443:8443 docker.io/inovexis/qtt:latest
```

Open <https://localhost:8443> (it uses a self-signed certificate) and follow [Getting Started](user-guide/getting-started.md).

## Highlights

- **Routes without code**: create, change and publish query endpoints from the browser; changes take effect at once.
- **A real editor**: syntax highlighting, ontology-aware completion, live syntax checking and a Test tab that runs
  your unsaved changes.
- **SPARQi** (optional): an AI assistant that knows your ontology and writes and explains queries.
- **Live operations**: datasource health checks, per-route traffic and latency, pushed to the browser as they happen.
- **Fast**: optional Redis result caching; starts in about two seconds.
- **Secure**: single sign-on with roles, per-route access with tokens or API keys, encrypted credentials, sandboxed
  templates.
