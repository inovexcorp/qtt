# Key Concepts

A few terms come up everywhere in QTT. This page explains them and how they fit together.

```mermaid
flowchart LR
    ds["Datasource<br/>a Graph Studio server"] --> gm["Graphmart<br/>a dataset on it"]
    gm --> ly["Layers<br/>parts of the graphmart"]
    rt["Route<br/>/query/books-search"] -- queries --> gm
    rt -- "optionally limited to" --> ly
    rt --- tp["Template<br/>FreeMarker + SPARQL"]
    rt --- ac["Access<br/>open or authenticated"]
    rt --- ca["Caching<br/>on or off, TTL"]
```

### Datasource

A connection to one Altair Graph Studio (Anzo) server: its URL and the service account QTT signs in with. QTT checks each datasource's health on a schedule. A datasource can be **disabled** for maintenance, which makes its routes refuse calls until it is enabled again.


### Graphmart

A dataset in Graph Studio. Every route queries one graphmart on its datasource.


### Layer

A part of a graphmart (for example a "Catalog" or "Reviews" layer). A route can be limited to some layers; with none selected it queries every layer of the graphmart.


### Route

A query endpoint, served at `/query/<route-id>`. A route ties together a datasource, a graphmart and its layers, a template, the HTTP methods it accepts, who may call it, and whether its results are cached. Routes are **running** (serving calls) or **stopped**; a running route whose datasource is down or disabled is **blocked**.


### Template

The route's query, written in SPARQL with [FreeMarker](https://freemarker.apache.org/) directives that fill in request values. For example, `${headers.author}` inserts the `author` query parameter. See [Writing Templates](../user-guide/templates.md).


### Access

Who may call a route: **open** (anyone who can reach the server) or **authenticated** (an OIDC token with the `qtt-query` role, or a QTT API key). Routes left at **default** follow the server-wide setting. See [Securing the query endpoints](../admin/security.md#securing-the-query-endpoints).


### API key

A secret that lets an application call authenticated routes without your identity provider. Created by admins on the Settings page, scoped to named routes.


### Roles

What a signed-in user can do in the UI: **viewer** (read everything), **editor** (also change routes and use SPARQi) and **admin** (also manage datasources, API keys and caches). A separate **qtt-query** role lets applications call authenticated routes.


### Exchange

One call to a route, as counted in metrics. An exchange **fails** when the route could not answer it (for example Graph Studio returned an error).


### SPARQi

The optional AI assistant in the route editor. See [SPARQi](../user-guide/sparqi.md).


More terms are in the [Glossary](../reference/glossary.md).
