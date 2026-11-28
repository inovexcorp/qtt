# Glossary

| Term | Meaning |
|---|---|
| **Access (route)** | Who may call a route: open, authenticated, or the server default |
| **Altair Graph Studio** | The graph database platform QTT queries; formerly Cambridge Semantics Anzo |
| **Anzo** | Earlier name of Altair Graph Studio; still used in QTT's API paths and headers |
| **API key** | A secret (`qtt_<id>_<secret>`) that lets an application call authenticated routes without an identity provider |
| **Apache Camel** | The integration framework QTT builds its query routes on |
| **Blocked** | A started route whose datasource is down or disabled, so calls fail |
| **Cache hit / miss** | A request answered from the result cache / one that had to query Graph Studio |
| **Camel Quarkus** | Apache Camel running on the Quarkus framework; QTT's runtime |
| **CONSTRUCT** | A SPARQL query form that returns a graph; QTT routes usually use it, since they return JSON-LD |
| **Datasource** | A connection to one Graph Studio server: URL and service account |
| **Exchange** | One call handled by a route, as counted in metrics |
| **FreeMarker** | The template language QTT uses to turn requests into SPARQL |
| **Graphmart** | A dataset in Graph Studio; every route queries one |
| **Health check** | QTT's periodic check that a datasource is reachable and accepts its credentials |
| **IdP** | Identity provider: the OpenID Connect service users sign in with (Keycloak, Entra ID, Okta, …) |
| **IRI** | Internationalized Resource Identifier: the identifier of a resource in RDF |
| **JSON-LD** | JSON format for linked data; what QTT routes return |
| **Layer** | A part of a graphmart; routes can be limited to some layers |
| **Monaco** | The code editor component (from VS Code) used for templates |
| **OIDC** | OpenID Connect, the sign-in protocol QTT uses |
| **Ontology** | The classes and properties that describe a graphmart's data; used for editor completion and SPARQi |
| **`qtt-query`** | The role an application's token needs to call authenticated routes |
| **`qtt-viewer` / `qtt-editor` / `qtt-admin`** | Roles for the web UI and management API |
| **RDF** | Resource Description Framework, the data model of knowledge graphs |
| **Redis** | The in-memory store QTT uses for its optional result cache |
| **Route** | A query endpoint at `/query/<route-id>`, defined by a template, graphmart, access and caching settings |
| **Server-sent events** | The HTTP streaming technique QTT uses for live updates in the UI |
| **SPARQi** | QTT's optional AI assistant for writing templates |
| **SPARQL** | The query language for RDF graphs |
| **Stop reason** | Why a route is stopped: by someone (`MANUAL`), by the health check (`HEALTH_CHECK`), or no template (`NO_TEMPLATE`) |
| **Template** | A route's SPARQL query with FreeMarker directives that fill in request values |
| **TTL** | Time to live: how long a cached result is kept |
