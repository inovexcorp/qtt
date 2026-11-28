# Settings

The **Settings** page shows how this QTT server is set up and whether anything needs attention. Everyone can view
it; managing API keys needs the **admin** role. Settings are changed by your administrator through configuration
([Configuration Reference](../reference/configuration.md)), not on this page.

The page has five sections, listed on the left. A warning sign next to a section means it needs attention. The current
section is kept in the URL (`?section=access`), so you can share a link to it.

## Overview

![Settings: Overview](../images/settings-overview.webp)

- **Status**: one line per subsystem (sign-in, query access, query cache, ontology cache, SPARQi) with a summary
  and a warning when something needs attention, such as routes open to anyone. Click a line to open its section.
- **System**: the QTT version, uptime, the database in use (Apache Derby, PostgreSQL or Microsoft SQL Server) and its
  connection URL, and the number of datasources and routes.

## Sign-in

![Settings: Sign-in](../images/settings-sign-in.webp)

Whether single sign-on is on, who you are signed in as and with which role, and the settings in effect:

- **Identity provider**: issuer, client ID, whether a client secret is configured, the accepted token audience, and
  whether a private CA trust store is set.
- **Users and roles**: the claims QTT reads the user name and roles from, and which identity-provider groups grant
  each QTT role.
- **Browser session**: the sign-in flow, which key encrypts session cookies, and the sign-out path.

Secrets are never shown, only whether they are set.

## Query access

![Settings: Query access, with an API key](../images/settings-access.webp)

- **Access policy**: the default for routes left at "default", how many routes are open to anyone, and how callers
  authenticate.
- **API keys** (admin): keys that let applications call authenticated routes without your identity provider.

### Creating an API key

1. Click **New API key**.
2. Enter a **Name** (who uses it, for example "reporting service"), the **Routes** it may call (route IDs separated
   by commas, or `*` for every authenticated route without required roles), and optionally an expiry in days and a
   description.

    ![Creating an API key](../images/apikey-form.webp)

3. Click **Create key**. The key is shown **once**: copy it and store it in your application's secret store, then
   click **I've stored it**.

    ![A new API key, shown once](../images/apikey-created.webp)

The application sends the key as `Authorization: Bearer qtt_…`. The table lists every key with its routes, status,
expiry and when it was last used. The revoke button stops a key working within 30 seconds. To rotate a key, create a
new one, switch the application to it, then revoke the old one.

Keys only work on query routes, never on the management API. More in
[Security › API keys](../admin/security.md#api-keys).

## Caching

![Settings: Caching](../images/settings-caching.webp)

- **Ontology cache**: the in-memory cache of ontology terms used for editor completion and SPARQi, with its hit rate.
- **Query cache**: the Redis cache of query results: whether it is connected, the server, the number of cached
  results, hit rate, default time to live and compression.

## SPARQi

![Settings: SPARQi](../images/settings-sparqi.webp)

When SPARQi is on: messages, sessions and tokens used, and the estimated cost, based on the token prices your
administrator configured. **View detailed analytics** breaks usage down over time and by route.
