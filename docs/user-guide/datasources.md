# Datasources

A datasource is a connection to one Altair Graph Studio (Anzo) server. Every route queries a graphmart on one
datasource. Admins create and change datasources; everyone can see them (passwords are never shown).

## The Datasources page

The page gives a live overview of every datasource and its health.

![The Datasources page: a summary bar, status filters and one card per datasource](../images/datasources-list.webp)

- **The summary** says how many active datasources are up or down, with a bar split by status.
- **Filters**: **All**, **Up**, **Down**, **Not checked** and **Disabled**, plus a search by ID or URL.
- **Each card** shows the datasource's ID, server, status and its last ten health checks: purple bars for
  response time, red bars for failed checks. A failing datasource shows the last error, and how many checks in a row
  have failed. The footer says when it was last checked and how many routes use it.

Health updates arrive live (the **Live** dot at the top right); pause them or refresh from there. Click a card to
open the datasource.

### Status

| Status | Meaning |
|---|---|
| **Up** | The last health check signed in and listed the server's graphmarts |
| **Down** | The last health check failed; the card shows why |
| **Not checked** | New, and not checked yet. Checks run every two minutes by default |
| **Disabled** | Switched off by an admin: health checks don't run, and its routes refuse calls |

## Adding a datasource

**Add datasource** opens the new-datasource page (admin only):

- **Datasource ID**: letters, digits, dots, dashes and underscores. It can't be changed later, and QTT tells you if
  it is already taken.
- **URL** of the Graph Studio server, and the **Username** and **Password** QTT signs in with.
- **Timeout**: how long a query may run before QTT gives up (default 30 seconds).
- **Max query header length**: the longest generated query, in bytes, returned in the `anzo.query` debug response
  header (default 1024); longer queries are replaced there by a note. It matters only when your administrator turns
  on debug headers (`QUERY_DEBUG_HEADERS`).
- **Validate HTTPS certificates**: leave on; turn off only for test servers with self-signed certificates.

**Test connection** tries the settings without saving them. **Create datasource** saves it and opens its page.
Leaving the page with something typed asks first. A full walkthrough is in [Getting Started](getting-started.md#step-2-connect-a-datasource).

## A datasource's page

![A datasource's page: health, connection settings and usage](../images/datasource-page.webp)

The header shows the status and who created and last changed the datasource, with:

- **Check now** (editor): run a health check immediately.
- **Disable** / **Enable** (admin): switch the datasource off for maintenance and back on. Disabling asks first.
- **Delete** (admin, the bin icon): remove it. You are told which routes use it before you confirm.

The page has three parts:

- **Health**: how the datasource is doing ("Responding in 7 ms", or "Failing for 3 min"), how many checks have passed
  or failed in a row, and a bar per recent check.
- **Connection**: the same fields as on the new-datasource page. The password field stays empty: leave it blank to
  keep the stored password, or type a new one. Changing the URL or username requires the password again, so stored
  credentials are never sent to a different server. **Test connection** tries the form as it is; **Save changes**
  applies it and rebuilds the datasource's routes with the new settings.
- **Usage**: the datasource's routes, total exchanges, average processing time and success rate, and a table of its
  routes with their traffic since they started. Click a route to open it.

## When a datasource is down

![A datasource that is down, with the error from its last check](../images/datasource-down.webp)

A datasource that fails its health check turns red, shows the error from the last check, and counts the failed checks
in a row. Its routes show as **Blocked** on the Routes page, and calls to them fail.

Things to check, in order:

1. **The error message.** "Connection refused" or "Timeout" means QTT can't reach the server: check the URL, DNS
   and firewalls between QTT and Graph Studio. "401" or "403" means the username or password is wrong or the account
   lacks access.
2. **Test connection** with the current settings, after any fix, then **Check now**.
3. If the server is down for maintenance, consider **Disable** so callers get a clear "datasource disabled" error.

Your administrator can set QTT to **stop** a datasource's routes after a number of failed checks in a row
(`HEALTH_CHECK_FAILURE_THRESHOLD`). Routes stopped that way are not restarted automatically: when the datasource is
back up, the Routes page offers to start them (see [Routes stopped by the health check](routes.md#routes-stopped-by-the-health-check)).

## Disabling for maintenance

Disabling a datasource:

- stops its health checks,
- makes its routes answer `503` with the status `DISABLED` straight away (they are not stopped, and pick up again
  when you enable it),
- shows those routes as **Blocked** (amber) on the Routes page.

Enable it again from its page, or with the quick actions bar (**Enable datasource**).
