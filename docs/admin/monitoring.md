# Monitoring

What QTT tells you about itself, and how to watch it in production.

## At a glance

- **Settings › Overview** lists each subsystem (sign-in, query access, caches, SPARQi) with a warning when something
  needs attention ([Settings](../user-guide/settings.md#overview)).
- **Datasources** shows the health of every Graph Studio connection ([Datasources](../user-guide/datasources.md)).
- **Metrics** and **Routes** show traffic, latency and errors per route ([Metrics](../user-guide/metrics.md)).

## Datasource health checks

QTT checks every enabled datasource on a schedule by signing in and listing its graphmarts.

| Variable | Default | Meaning |
|---|---|---|
| `HEALTH_CHECK_ENABLED` | `true` | Run health checks |
| `HEALTH_CHECK_INTERVAL_CRON` | `0 0/2 * * * ?` | When to check (every two minutes) |
| `HEALTH_CHECK_FAILURE_THRESHOLD` | `-1` | Stop a datasource's routes after this many failed checks in a row; `-1` never stops them |

Cron expressions have six fields: `second minute hour day-of-month month day-of-week`, for example `0 0/5 * * * ?`
(every five minutes) or `0 0 2 * * ?` (daily at 02:00).

With a threshold set, routes are stopped with the reason `HEALTH_CHECK` and are **not** restarted automatically when
the datasource recovers; the Routes page offers to start them. Stopping fails callers fast (`404`) instead of making
them wait for timeouts, but someone has to restart the routes, so consider whether your callers prefer that.

Health-check history is kept for 7 days. A check can also be run at any time from a datasource's page (**Check now**)
or with `POST /queryrest/api/datasources/{id}/healthcheck`.

## Metrics

Every minute QTT samples each route's Camel counters (exchanges, failures, processing times) and stores the sample.

| Property (set as an environment variable or `-D` option) | Default | Meaning |
|---|---|---|
| `COM_INOVEXCORP_QUERYSERVICE_SCHEDULER_CLEANMETRICS_MINUTESTOLIVE` | `30` | Minutes of samples kept |
| `com.inovexcorp.queryservice.scheduler.QueryMetrics.scheduler.expression` | `0 0/1 * * * ?` | When samples are taken |

Keeping more history (for example 1440 for a day) stores one row per route per minute in the configuration database.
The UI's charts show the last 30 minutes either way.

Counters restart from zero whenever a route is rebuilt (saved, its datasource changed, or QTT restarted).

!!! warning "Graph Studio errors are not counted as failures"
    When Graph Studio answers with an error and QTT returns `502`/`503` to the caller, the exchange is currently
    counted as successful. Monitor Graph Studio errors through the logs or your callers until this is fixed.

The metrics API (`/queryrest/api/metrics/...`) returns the same data for external dashboards; see the
[API Reference](../reference/api.md#metrics).

## Logs

QTT logs to the console only; your container engine or platform collects and rotates them.

```bash
docker logs -f qtt          # Docker
podman logs -f qtt          # Podman
journalctl -u qtt -f        # Podman Quadlet
```

**Levels** are set at startup with environment variables (a restart is needed to change them):

```bash
QUARKUS_LOG_LEVEL=INFO                                    # everything
QUARKUS_LOG_CATEGORY__COM_INOVEXCORP__LEVEL=DEBUG         # QTT itself
QUARKUS_LOG_CATEGORY__IO_QUARKUS_OIDC__LEVEL=DEBUG        # sign-in problems
QUARKUS_LOG_CATEGORY__ORG_APACHE_CAMEL__LEVEL=WARN        # quieter Camel
```

At DEBUG, QTT logs each query's generated SPARQL, its Graph Studio duration and cache hits.

**Worth alerting on:**

| Log line | Means |
|---|---|
| `ERROR` from `com.inovexcorp.queryservice` | A route or scheduler job failed |
| `Query request failed with HTTP 5xx` | Graph Studio returned an error to a route |
| Health-check failures for a datasource | Graph Studio unreachable or credentials rejected |
| `QTT management API and UI are UNAUTHENTICATED` (startup) | Sign-in is off: the UI and API are open |
| `… query routes are OPEN` (startup) | Routes anyone can call; the next line lists them |

## External monitoring

- **Liveness**: probe the TCP port, or call an open route. QTT has no unauthenticated health endpoint.
- **Readiness after start**: startup logs `started in …s. Listening on …` when it accepts requests (about 2 seconds).
- **Synthetic checks**: call an important route with a dedicated API key and alert on non-200 responses or slow
  answers. This also catches Graph Studio errors that the metrics don't count.
- **JVM**: the image runs with `-XX:+ExitOnOutOfMemoryError`, so an out-of-memory condition restarts the container
  rather than leaving it half-working; alert on container restarts.

## Live updates

The Datasources, Routes and Metrics pages receive changes over a server-sent events stream
(`/queryrest/api/events`). The server rescans every 5 seconds while any stream is open and sends only what changed.

| Variable | Default | Meaning |
|---|---|---|
| `QTT_EVENTS_INTERVAL` | `5s` | How often the server rescans while a stream is open |
| `QTT_EVENTS_KEEP_ALIVE` | `20s` | Keep-alive comment interval, so proxies don't close idle streams |
| `QTT_EVENTS_MAX_AGE` | `10m` | Each stream ends after this long; browsers reconnect at once |
| `QTT_EVENTS_MAX_SUBSCRIBERS` | `200` | Open streams allowed; beyond that browsers poll instead |

If the pages keep showing **Reconnecting** instead of **Live**, a proxy is probably buffering or cutting the stream
([Behind a reverse proxy](installation.md#behind-a-reverse-proxy)).
