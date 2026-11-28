# Monitoring with Metrics

The **Metrics** page is a live dashboard of how your routes are performing. It is the page QTT opens on.

![The Metrics dashboard](../images/metrics.webp)

The page updates itself while it is open (the **Live** dot at the top right) and stops while the browser tab is hidden.
Pause live updates or refresh from there.

## Filters

- **Datasource**: only the routes that use one datasource.
- **Routes**: pick one or more routes to compare; **Show all routes** clears the selection.

Everything on the page follows the filters.

## Summary tiles

| Tile | Shows |
|---|---|
| **Endpoints** | How many routes are in scope, and how many are not started |
| **Avg processing time** | Average time per exchange, across every exchange the routes have handled |
| **Busiest route** | The route with the most exchanges, and its share of the traffic |
| **Success rate** | Successful exchanges as a share of all of them, with the number that failed |

Until a route has handled a request, there is nothing to average: the tiles show a dash and say why ("No exchanges
yet") rather than a zero.

## Charts

- **Exchanges per minute**: the last 30 minutes, sampled every minute, one line per route. Switch between
  **Exchanges**, **Failures** and **Avg time**. The seven busiest routes get their own line; the rest are combined into
  one grey line. Hover to read every route's value at a given minute.
- **Exchanges by route**: successful and failed exchanges per route since it started, busiest first (the ten busiest;
  the table lists them all).
- **Processing time by route**: each route's fastest-to-slowest range since it started, with its average marked,
  slowest first. Routes that haven't handled a request yet are left out.

## Routes table

Every route in scope, with its state, successful and failed exchanges, success rate, average and min–max processing
time, and uptime. Sort by any column or find a route by name.

## Reading the numbers

- **Since it started**: the totals, averages and table count from when each route was last started. Saving a route,
  changing its datasource, or restarting QTT starts the count again.
- **History**: the per-minute charts keep 30 minutes. Your administrator can keep more
  ([Monitoring](../admin/monitoring.md#metrics)).
- **Cached routes** answer from Redis in about a millisecond, so their average processing time is close to zero.
- **Failed exchanges** count requests QTT could not process. A request that Graph Studio answers with an error, and
  that QTT passes on to the caller as a `502` or `503`, is currently counted as successful. Watch Graph Studio errors
  in the logs or at the caller as well ([Known limitations](../admin/upgrading-to-2.0.md#known-limitations-in-20)).

## Other places to watch traffic

- The **Routes** page shows each route's last 30 minutes: calls per minute, failure share and mean time, with a
  sparkline.
- A **route's page** has the same numbers in its header.
- A **datasource's page** totals the traffic of its routes under **Usage**.
