# Writing Templates

A route's template is a SPARQL query with [Apache FreeMarker](https://freemarker.apache.org/docs/) directives that
fill in values from the request. When a request arrives, QTT renders the template into plain SPARQL and sends that to
Graph Studio.

```freemarker
PREFIX bk: <http://example.com/bookstore#>

CONSTRUCT { ?book bk:title ?title }
WHERE {
  ?book a bk:Book ; bk:title ?title .
  <#if headers.title??>
  FILTER(CONTAINS(LCASE(?title), "${headers.title?lower_case?j_string}"))
  </#if>
}
LIMIT ${(headers.limit!"25")?number?c}
```

Called as `/query/books?title=Dune&limit=5`, this becomes:

```sparql
PREFIX bk: <http://example.com/bookstore#>

CONSTRUCT { ?book bk:title ?title }
WHERE {
  ?book a bk:Book ; bk:title ?title .
  FILTER(CONTAINS(LCASE(?title), "dune"))
}
LIMIT 5
```

Routes return JSON-LD, so most templates are `CONSTRUCT` queries. The Test tab also shows `SELECT` results as a table.

## Reading the request

| What | In the template | Example |
|---|---|---|
| A query parameter (`?author=Butler`) | `headers.author` | `${headers.author}` |
| An HTTP request header (`X-Tenant: acme`) | `headers["X-Tenant"]` | `${headers["X-Tenant"]}` |
| The request body | `body`, as text | `<#assign req = body?eval_json>` then `${req.author}` |

Query parameters and request headers both arrive as `headers.*`. For a header name with dashes, use the bracket form.

**JSON bodies.** For `POST` routes, the body is the raw text of the request. Parse it once with `?eval_json`, then
read its fields:

```freemarker
<#assign req = body?eval_json>
<#if req.author??>
  ?book bk:writtenBy/bk:name "${req.author?j_string}" .
</#if>
LIMIT ${(req.limit!25)?c}
```

`${body.author}` does **not** work: `body` is text, not an object.

**What templates never see.** QTT removes `Authorization`, `Cookie`, `Proxy-Authorization`, `Forwarded` and
`X-Forwarded-*` before rendering, so a template can't pass a caller's credentials to Graph Studio. Templates also
don't see who the caller is.

## Optional values and defaults

A template fails with `400 TEMPLATE_ERROR` ("The query needs a value that the request did not provide") when it uses
a value the request didn't send. Handle optional values explicitly:

```freemarker
<#-- Only filter when the parameter was sent -->
<#if headers.genre??>
  ?book bk:hasGenre ?genre .
</#if>

<#-- Use a default when it wasn't -->
LIMIT ${(headers.limit!"25")?number?c}
```

- `x??` is true when `x` was sent.
- `x!"default"` uses `"default"` when `x` wasn't sent. Put parentheses around it before a built-in:
  `(headers.limit!"25")?number`.

## Using request values safely

**FreeMarker does not escape anything for you.** Whatever a caller sends is pasted into the query as is, so a value
containing a quote can change the query (SPARQL injection). Every value from the request must be made safe for the
place it goes:

| Where the value goes | Do this | Example |
|---|---|---|
| Inside a string literal | Use double quotes and `?j_string` | `"${headers.name?j_string}"` |
| As a number (`LIMIT`, comparisons) | Convert with `?number`, print with `?c` | `${(headers.limit!"25")?number?c}` |
| As part of an IRI or prefixed name | Allow only safe characters | `bk:${headers.genre?replace("[^A-Za-z0-9_]", "", "r")}` |
| As a full IRI | Check it, then use it | see below |
| As a choice between a few options | Map it, don't paste it | `<#if headers.sort == "year">ORDER BY ?year<#else>ORDER BY ?title</#if>` |

`?j_string` escapes quotes, backslashes and control characters the way SPARQL double-quoted strings expect. Don't
use single quotes around values, and don't use `?js_string` (its escapes aren't valid SPARQL).

`?number` fails with a `400` when the value isn't a number, which is what you want. `?c` prints the number without
thousands separators.

For a full IRI, accept only what you expect:

```freemarker
<#if !headers.book?matches("https://data\\.example\\.com/book/[A-Za-z0-9-]+")>
  <#stop "book must be a book IRI">
</#if>
BIND(<${headers.book}> AS ?book)
```

## Common patterns

### Optional filters

```freemarker
PREFIX bk: <http://example.com/bookstore#>
PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>

CONSTRUCT { ?book bk:title ?title ; bk:publishedYear ?year . }
WHERE {
  ?book a bk:Book ; bk:title ?title .
  OPTIONAL { ?book bk:publishedYear ?year }
  <#if headers.from??>
  FILTER(?year >= ${headers.from?number?c})
  </#if>
  <#if headers.to??>
  FILTER(?year <= ${headers.to?number?c})
  </#if>
}
```

### A list of values

`/query/books?genres=Mystery,History`:

```freemarker
<#if headers.genres??>
VALUES ?genre {
  <#list headers.genres?split(",") as g>
  bk:${g?trim?replace("[^A-Za-z0-9_]", "", "r")}
  </#list>
}
?book bk:hasGenre ?genre .
</#if>
```

### Returning more only when asked

```freemarker
CONSTRUCT {
  ?book bk:title ?title .
  <#if (headers.include!"") == "reviews">
  ?review bk:reviewOf ?book ; bk:rating ?rating .
  </#if>
}
WHERE {
  ?book a bk:Book ; bk:title ?title .
  <#if (headers.include!"") == "reviews">
  OPTIONAL { ?review bk:reviewOf ?book ; bk:rating ?rating . }
  </#if>
}
```

### Paging

```freemarker
<#assign pageSize = (headers.size!"50")?number>
<#if pageSize < 1 || pageSize gt 500><#assign pageSize = 50></#if>
<#assign page = (headers.page!"1")?number>
LIMIT ${pageSize?c}
OFFSET ${((page - 1) * pageSize)?c}
```

### Comments

Use FreeMarker comments, `<#-- ... -->`, to document a template; they are removed before the query is sent. (SPARQL
`#` comments are sent to Graph Studio.)

```freemarker
<#--
  books-search: find books by title, author or genre.
  Parameters (all optional): title, author, genre, limit (default 25)
-->
```

## What templates can't do

Anyone with the editor role can save a template, so templates run in a sandbox and can only work with the request:

- `?new` (creating Java objects) and `?api` are switched off.
- `<#include>` and `<#import>` don't work (no access to files on the server).
- Methods and properties of Java objects can't be called (for example `${headers.something.getClass()}`).

A template that tries fails with `400 TEMPLATE_ERROR` naming the reason. Every other FreeMarker built-in works; see
the [built-in reference](https://freemarker.apache.org/docs/ref_builtins.html).

## Editor help

- **Completion**: press **Ctrl+Space** for classes, properties and individuals from the route's graphmart.
- **Syntax checking**: errors are shown above the editor as you type, with line and column, and a template that
  doesn't parse can't be saved. Only syntax is checked; a template that parses can still fail for a request without a
  value it needs.
- **Test tab**: run the template with real values and see the SPARQL it built ([Test tab](routes.md#test-tab)).
- **SPARQi**: ask the assistant to explain the ontology or write the query ([SPARQi](sparqi.md)).

## Errors callers may see

| Response | Cause |
|---|---|
| `400 TEMPLATE_ERROR` | The template needs a value the request didn't send (the message names it), a value failed `?number` or a `<#stop>`, or a sandbox rule was broken |
| `400 QUERY_ERROR` | Graph Studio rejected the generated SPARQL; run the request on the Test tab to see it |
| `500 TEMPLATE_ERROR` | The saved template has a syntax error (only possible for templates saved before 2.0) |

## Templates and caching

When caching is on, two requests share a cached result only if they produce exactly the same SPARQL. Normalizing
values in the template (`?lower_case`, `?trim`, default values) means more requests share results:
`?title=Dune` and `?title=dune` both produce `"dune"` in the example at the top.
