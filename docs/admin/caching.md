# Caching

QTT has two caches:

| Cache | What it holds | Where |
|---|---|---|
| **Query result cache** | Results of routes that have caching turned on | Redis (optional) |
| **Ontology cache** | Ontology terms per route, for editor completion and SPARQi | In memory |

## Query result cache

With Redis configured, editors can turn caching on per route ([Caching](../user-guide/routes.md#caching)). A cached
route answers repeat requests from Redis in about a millisecond, without calling Graph Studio.

### Turning it on

```bash
REDIS_ENABLED=true
REDIS_HOST=redis.example.com
REDIS_PORT=6379
REDIS_PASSWORD=change-me
```

Size Redis for your result sizes and set an eviction policy, so the cache can never fill it:

```bash
redis-server --requirepass change-me --maxmemory 512mb --maxmemory-policy allkeys-lru
```

Every setting is in the [Configuration Reference](../reference/configuration.md#query-result-cache-redis).

### How results are keyed

A cache key is the route ID plus a SHA-256 hash of the generated SPARQL, the graphmart and the layers
(the route's, or those in the request's `qtt-layers` header when it has one):

```
qtt:cache:books-search:a3f8b9c2e1d4…
```

So two requests share a result only when the template renders exactly the same query for both. `?author=Butler` and
`?author=butler` are two entries unless the template normalizes the value (for example with `?lower_case`). Different
callers of the same route share entries: caching never mixes data between routes, but it doesn't separate callers
either.

### Expiry and clearing

- Entries expire after the route's **Keep results for** time, or `CACHE_DEFAULT_TTL` (one hour) when the route has
  none.
- **Clear cache** on a route's page removes that route's entries; **Clear all caches** (admin, in the quick actions
  bar) removes all of them. Through the API: `DELETE /queryrest/api/routes/{routeId}/cache` and
  `DELETE /queryrest/api/routes/cache`.
- Clear a route's cache after the data behind it changes in Graph Studio, or choose a TTL that matches how fresh the
  data must be:

| Data | Suggested TTL |
|---|---|
| Reference data that rarely changes | 86400 (a day) |
| Data refreshed daily or hourly | 3600 (an hour, the default) |
| Frequently updated data | 60–300 |

### Request coalescing

When several identical requests arrive while the first is still waiting for Graph Studio, QTT sends only one query and
gives all of them its result (`CACHE_COALESCING_ENABLED`, on by default; waiters give up after
`CACHE_COALESCING_TIMEOUT_MS`, 30 s). This protects Graph Studio from bursts after an entry expires. If
that query fails, one of the waiting requests tries next while the others keep waiting, so a struggling Graph Studio
gets one attempt at a time.

### When Redis is unavailable

With `CACHE_FAIL_OPEN=true` (the default), cache errors are logged and requests go straight to Graph Studio: routes
keep working, only slower, and Graph Studio takes the full load. With `CACHE_FAIL_OPEN=false`, requests to cached
routes fail with `500` while Redis is down, which makes problems obvious but takes routes down with Redis.

Use fail-open in production. The Settings page's **Caching** section shows whether Redis is connected.

### Tuning

- **Compression** (`CACHE_COMPRESSION_ENABLED`, on) gzips cached results; it pays off for results over a few KB. Turn
  it off for small results on CPU-constrained hosts.
- **Connection pool**: `REDIS_POOL_MAX_TOTAL` (20), `REDIS_POOL_MAX_IDLE` (10), `REDIS_POOL_MIN_IDLE` (5). Raise them
  for high request rates.
- **Hit rate**: shown in Settings › Caching, and per route via `GET /queryrest/api/routes/{routeId}/cache/stats`. A low
  hit rate usually means requests differ slightly (normalize values in the template) or the TTL is too short.

## Ontology cache

The editor's completion and SPARQi read each route's ontology from Graph Studio; QTT keeps the result in memory.
Entries are kept per source (datasource, graphmart and layers), so routes that read the same sources share one entry,
and changing a route's graphmart or layers picks up the new ontology straight away.

Once an entry is older than `ONTO_CACHE_TTL`, the next read still gets it at once while a fresh copy loads in the
background; an entry nobody reads for twice the TTL is dropped. If Graph Studio fails or times out, nothing is cached:
the editor shows no completions and the next read tries again. A failed **Refresh** keeps the copy already cached.

| Variable | Default | Meaning |
|---|---|---|
| `ONTO_CACHE_ENABLED` | `true` | Cache ontology lookups |
| `ONTO_CACHE_TTL` | `60` | Minutes before an entry is reloaded in the background |
| `ONTO_CACHE_MAX_ENTRIES` | `20` | Ontologies (distinct sources) kept at once |
| `ONTO_CACHE_QUERY_TIMEOUT` | `30` | Seconds allowed for the ontology query |
| `ONTO_CACHE_QUERY_LIMIT` | `1000` | Most ontology elements read per query |

Raise `ONTO_CACHE_MAX_ENTRIES` when many people edit different routes, and `ONTO_CACHE_TTL` for ontologies that rarely
change.
