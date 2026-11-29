# Architecture

QTT is a single Java service (Camel Quarkus) with an Angular web UI. It sits between your applications and Altair
Graph Studio, and keeps its own configuration (datasources, routes, templates, API keys, metrics history) in a
relational database.

```mermaid
flowchart LR
    apps["Applications<br/>(REST clients)"] -- "GET/POST /query/{route}" --> qtt
    users["Users<br/>(browser)"] -- "Web UI + /queryrest/api" --> qtt
    subgraph qtt["QTT container"]
        direction TB
        ui["Web UI<br/>(Angular)"]
        api["Management API<br/>/queryrest/api"]
        routes["Query routes<br/>(Apache Camel)"]
        tpl["FreeMarker<br/>renderer"]
        routes --> tpl
    end
    tpl -- "SPARQL" --> gs[("Altair Graph Studio<br/>graphmarts and layers")]
    qtt --- db[("Configuration DB<br/>Derby / PostgreSQL / SQL Server")]
    qtt -. optional .- redis[("Redis<br/>result cache")]
    qtt -. optional .- idp["OpenID Connect<br/>identity provider"]
    qtt -. optional .- llm["LLM API<br/>(SPARQi)"]
```

## How a query is answered

```mermaid
sequenceDiagram
    participant C as Caller
    participant Q as QTT route
    participant R as Redis (optional)
    participant G as Graph Studio
    C->>Q: GET /query/books-search?author=butler
    Q->>Q: Check access (open, or token / API key)
    Q->>Q: Render the FreeMarker template into SPARQL
    Q->>R: Look up cache key (route + SPARQL + graphmart + layers)
    alt cached
        R-->>Q: Stored result
    else not cached
        Q->>G: Run SPARQL on the route's graphmart and layers
        G-->>Q: RDF results
        Q->>R: Store result (TTL)
    end
    Q-->>C: 200 JSON-LD
```

1. **Access check.** Each route is open, or requires an OIDC access token with the `qtt-query` role or a QTT API key
   ([Security](../admin/security.md#securing-the-query-endpoints)).
2. **Rendering.** The route's FreeMarker template reads the request's query parameters and headers (`headers.*`) and
   its JSON body, and produces a SPARQL query. Templates run in a sandbox: they can't create Java objects, read files
   or call methods.
3. **Cache.** With caching on for the route, QTT looks the query up in Redis first.
4. **Graph Studio.** QTT sends the SPARQL to the route's datasource, scoped to its graphmart and layers, using the
   datasource's stored service account.
5. **Response.** Results are returned as JSON-LD.

The management API and the query routes share one HTTP listener: port 8443 (HTTPS) and 8080 (HTTP).

## Components

| Component | Responsibility |
|---|---|
| **Query routes** | One Apache Camel route per QTT route, created and replaced at runtime as routes are saved |
| **Template renderer** | Sandboxed FreeMarker that turns a request into SPARQL; also checks template syntax for the editor |
| **Anzo client** | Sends SPARQL to Graph Studio, lists graphmarts and layers, and reads ontologies for autocompletion |
| **Management API** | REST API under `/queryrest/api` used by the UI and by automation, described as OpenAPI with Swagger UI at `/api-docs` |
| **Health checker** | Checks every datasource on a schedule; can stop routes after repeated failures |
| **Metrics** | Collects per-route exchange counts and timings every minute and keeps a 30-minute history |
| **Live events** | Pushes datasource health and route metrics to open browser pages (server-sent events) |
| **Cache** | Optional Redis store for query results |
| **SPARQi** | Optional LLM assistant with tools that read the route's ontology |
| **Web UI** | Angular single-page application served by the same process |

## Technology

| Layer | Technology |
|---|---|
| Runtime | Java 25, Camel Quarkus 3.40 (Apache Camel 4.22), JVM mode |
| Persistence | Hibernate ORM 7 on Derby 10.16, PostgreSQL or SQL Server |
| Templates | Apache FreeMarker |
| UI | Angular 22, Angular Material, Monaco editor, Chart.js |
| Container image | Debian slim with a trimmed (`jlink`) Java 25 runtime and an AppCDS archive; runs as uid 1001 |

## What QTT stores

| Data | Where |
|---|---|
| Datasources (URL, service account; password write-only, optionally encrypted) | Configuration database |
| Routes (template, graphmart, layers, access, caching, audit) | Configuration database |
| API keys (SHA-256 hash only) | Configuration database |
| Metrics history (30 minutes) and health-check history (7 days) | Configuration database |
| Template files | `data/templates` in the working directory |
| Query results | Redis, when caching is on (expire after their TTL) |
| Browser sessions | Encrypted cookies; no server-side session store |

Because sessions live in cookies and all state is in the database, several QTT instances can serve the same
configuration database behind a load balancer.

## Source modules

| Module | Purpose |
|---|---|
| `camel-anzo` | Apache Camel component for Graph Studio |
| `query-service-core` | RDF and JSON-LD serialization |
| `query-service-route-builder` | Builds Camel routes from stored routes; management REST controllers |
| `query-service-persistence` | JPA entities and services |
| `query-service-scheduler` | Metrics collection, health checks and cleanup jobs |
| `query-service-metrics` | JMX-based route metrics |
| `query-service-health` | Datasource health checks |
| `query-service-testing` | The editor's Test tab: finds a template's variables and runs unsaved routes |
| `query-service-cache` | Redis result cache |
| `query-service-ontology` | Ontology lookup and cache for autocompletion and SPARQi |
| `query-service-sparqi` | SPARQi assistant |
| `query-service-derby` | Embedded Derby support |
| `query-service-web` | Angular UI |
| `query-service-app` | The Quarkus application and container image |
| `query-service-it` | Black-box HTTP regression suite |

Building and running from source: [Development Setup](../contributing/development-setup.md).
