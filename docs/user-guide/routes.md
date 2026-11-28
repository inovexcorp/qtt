# Working with Routes

A route is a query endpoint at `/query/<route-id>`. This page covers finding, creating, editing, testing and
controlling routes. Writing the query itself is covered in [Writing Templates](templates.md).

Everyone can see routes and their templates. Creating, changing, starting, stopping, cloning and deleting routes
needs the **editor** role.

## The Routes page

The Routes page lists every route with its state, its datasource's health, who may call it, and its traffic over the
last 30 minutes, all updated live as the server pushes changes.

![The Routes page](../images/routes-list.webp)

### Summary and filters

The card at the top sums up the routes in one line ("11 routes · 7 running · 1 blocked by its datasource ·
3 stopped") with a bar split by state. Below it:

- **All / Running / Blocked / Stopped** filter by state.
- **Datasource** and **Access** filter by datasource, or by open or authenticated routes.
- **Sort** by name, by what needs attention first, or by traffic (busiest, slowest, most errors).
- **Group by datasource** shows a section per datasource, troubled ones first.
- **Find a route** searches names, descriptions and datasources.

Your sort and grouping are remembered in this browser. **Live**, pause and refresh are at the top right.

### Route states

| State | Marker | Meaning |
|---|---|---|
| **Running** | green dot | Started, and its datasource can serve it |
| **Blocked** | red dot (amber if the datasource is disabled) | Started, but its datasource is down or disabled, so calls fail. The row says why |
| **Stopped** | hollow dot | Not serving. The row says why: stopped by someone, by the health check, or because it has no template yet |

### A route's row

Each row shows:

- the route name (click to open it), its HTTP methods, and a **globe** (open to anyone) or **lock** (callers need a
  token or API key);
- its datasource and that datasource's health (click to open the datasource);
- the last 30 minutes: a line of calls per minute (red ticks mark minutes with failures), calls per minute averaged
  over the last five, the share of failed calls, and the mean time per call;
- **Start** or **Stop**, **Copy endpoint URL**, and a menu with **Open**, **Test**, **Clone** and **Delete**.

**Stop** asks first, and warns when the route is in use. **Start** is disabled while the route's datasource is down
or disabled.

![Stopping a route that is in use asks first](../images/route-stop-confirm.webp)

### Acting on several routes

Select routes with the checkboxes to start, stop or delete them together. One confirmation lists them, and one
message reports the outcome, including any that failed or were skipped.

### Routes stopped by the health check

If your administrator set a failure threshold, QTT stops a datasource's routes after that many failed health checks
in a row. They are not restarted automatically. When the datasource is healthy again, a banner offers to start them:

![The banner offering to start routes stopped while their datasource was down](../images/routes-banner.webp)

**Start it** (or **Start them**) restarts those routes; **Review** filters the list to just them.

## Creating a route

**Add route** opens the new-route page. It has the same sections as a route's Overview tab, plus the template:

![The new route page](../images/route-new.webp)

- **Request**: the route name, which becomes `/query/<name>` (letters, digits, `.`, `_` and `-`, up to 128
  characters); the HTTP methods it accepts; and a description for the people who call it. The endpoint URL and a
  `curl` command update as you type.
- **Data**: the datasource (with its health), the graphmart and the layers, listed live from Graph Studio. No layers
  means every layer of the graphmart.
- **Template**: the FreeMarker template. It can be added later: a route without one is created **stopped** and
  starts when it is saved with a template.
- **Access** and **Caching**: see below.

**Create route** creates the route and opens its page; if something is missing, it says what. Leaving the page with
something entered asks before discarding it.

## A route's page

![A route's page, Overview tab](../images/route-overview.webp)

The header stays at the top of every tab:

- the route's name and state, its description, who may call it, its datasource's health, and who created and last
  changed it;
- **Stop**/**Start**, **SPARQi** (when enabled) and a menu with **Copy endpoint URL**, **Clone** and **Delete**;
- a strip with the last 30 minutes of traffic: calls per minute, errors, mean time and total calls.

Below it are three tabs. The tab is kept in the URL (`?tab=template`, `?tab=test`), so a reload or a shared link opens
the same tab.

### Overview tab

- **Request**: methods, description, and the endpoint URL with a `curl` command. Click the URL to open it in a new
  tab, or use the copy buttons.
- **Data**: datasource, graphmart and layers. If Graph Studio can't list graphmarts or layers (the datasource is
  down), the saved ones are kept, shown by their IRIs, and the route can still be saved.
- **Access**: who may call the route (below).
- **Caching**: whether results are cached, for how long, the number of results cached for this route, and
  **Clear cache**.

### Template tab

The editor fills the window:

![The template editor](../images/route-template.webp)

- FreeMarker and SPARQL syntax highlighting, and completion of ontology terms (classes, properties and individuals
  from the route's graphmart): press **Ctrl+Space**.
- Syntax checking as you type. **Parses** means the template is valid; otherwise the bar shows the line, column and
  message, and the error is marked in the editor. A template that doesn't parse can't be saved.

    ![A syntax error, reported above the editor](../images/route-template-error.webp)

- **Upload** replaces the template with a file; the full-screen button (or **Esc** to leave) gives the editor the
  whole window.

### Test tab

The Test tab runs the route as it is in the editor, saved or not, against its datasource. Nothing is saved.

![The Test tab](../images/route-test.webp)

- **Request** lists the values the template reads: a JSON body, and query parameters for each `headers.*` value it
  found. **Add parameter** adds one by hand; **Re-read template** looks again after you edit.
- **Run test** shows the result as a table (for SELECT results) or JSON, and the generated SPARQL under **SPARQL it
  built**.
- **Let SPARQi fill it in** (when SPARQi is enabled): **Generate test values** reads the template, explores the
  ontology and data, and fills in realistic values, explaining its choices. Add **Guidance** ("use an author from the
  catalog") or tick **Include edge cases** to steer it.

![SPARQi filling in test values](../images/route-test-sparqi.webp)

!!! note "Parameters the Test tab doesn't find"
    The Test tab recognizes `${headers.name}` and `${headers.name!"default"}`. A value used only with a built-in,
    such as `${headers.title?lower_case}` or `${headers.title?j_string}`, isn't listed: add it with **Add parameter**.

### Saving

All three tabs edit the same route. **Save** (in the tab bar) saves everything; the bar says what is unsaved
("Unsaved: template, caching"), and **Discard** throws the changes away. Leaving the page or closing the browser tab
with unsaved changes asks first.

Saving takes effect immediately, with no restart. While a route is being replaced, callers briefly get `503` with
`Retry-After: 1`. Saving a stopped route keeps it stopped.

### SPARQi panel

**SPARQi** opens the assistant beside any tab; drag its edge (or focus it and use the arrow keys) to resize it. See
[SPARQi](sparqi.md).

## Who can call a route

The **Access** section decides who may call the route:

| Setting | Who can call it |
|---|---|
| **Server default** | Whatever your administrator set as the default (`open` unless changed); shown in brackets |
| **Open** | Anyone who can reach the server |
| **Authenticated** | Applications with an OIDC access token carrying the `qtt-query` role, or a QTT API key |

An authenticated route can also list **Required roles**: callers with a token then also need each listed role. API
keys can call such a route only if the key names it.

![An authenticated route with a required role](../images/route-access-authenticated.webp)

The endpoint panel then shows the `curl` command with the `Authorization` header callers need. API keys are created
by admins on the Settings page; see [Settings](settings.md#query-access) and, for the details,
[Securing the query endpoints](../admin/security.md#securing-the-query-endpoints).

!!! note
    Access decides who may call a route, not which data each caller sees. Every caller gets the same results, from
    the same cache, queried with the datasource's service account.

## Caching

With **Cache this route's results** on, QTT stores each result in Redis and answers identical requests from the
cache until the result expires.

- **Keep results for**: the time to live, in seconds (empty uses the server default, usually one hour).
- **A cached result is reused for** the same SPARQL query: two requests share a result only if they build exactly
  the same query (and graphmart and layers).
- **Clear cache** removes this route's cached results, for example after the data in Graph Studio changed.

Caching needs Redis, which your administrator configures ([Caching](../admin/caching.md)).

## Cloning and deleting

- **Clone** copies the route, its template and settings to `<route>Clone` (or `<route>Clone2`, … when that is
  taken). The copy runs if it has a template; open it from the list to change it.
- **Delete** removes the route and its endpoint after you confirm. It can't be undone.
