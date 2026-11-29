# Search and Shortcuts

The search field in the top bar finds routes, datasources and pages, and runs common actions without leaving the
keyboard.

## Opening it

Click the field, press **/** (when you aren't typing in a field), or press **⌘K** (macOS) or **Ctrl+K** (elsewhere).
⌘K/Ctrl+K works everywhere, including in the template editor, where it takes over the editor's own ⌘K/Ctrl+K
shortcuts.

![The quick actions bar, opened on a route's page](../images/quick-actions.webp)

Before you type, the list shows:

- the current page's actions (on a route: save, stop, run a test, edit the template, clear its cache, open SPARQi,
  clone, copy the endpoint URL);
- the routes and datasources you opened recently;
- the pages, and actions available everywhere.

## Searching

Type part of a route or datasource ID, a word from a route's description or a datasource's URL, a page name, or an
action. Matches are highlighted, and letters in order work too: `crc` finds "Clear this route's cache".

![Searching for "books"](../images/quick-actions-search.webp)

- **↑ ↓** move, **Enter** opens or runs the highlighted row, **Esc** closes and puts you back where you were.
- Start with **>** for actions only, **#** for routes only or **@** for datasources only. A chip shows the narrowing;
  **Backspace** in the empty field removes it. Type **?** to see these options.

## Actions

Actions follow your role, like the buttons on the pages: viewers see only what they can do, editors also see route
actions, and admins also see datasource and system actions. An action that can't run right now is greyed out with the
reason (for example "Caching is off for this route").

| Where | Actions |
|---|---|
| Everywhere | Add route (editor), Add datasource, Create API key, Clear all caches (admin), Keyboard shortcuts, API docs (when served), Sign out |
| A route's page | Save route, Turn route on/off, Clear this route's cache, Run test request, Toggle SPARQi assistant (editor); Toggle full-screen editor, Copy endpoint URL |
| A datasource's page | Save datasource, Test connection, Enable/Disable datasource, Delete datasource (admin); Run health check (editor); Show usage |

Clearing all caches, disabling a datasource and deleting ask for confirmation first.

**API docs** opens the management API's interactive reference (Swagger UI) in a new tab; it also matches "swagger",
"openapi" and "rest". It's the way in when sign-in is off and there's no user menu, and it's hidden when your
administrator turned the API docs off. See [API Reference](../reference/api.md#interactive-docs-swagger-ui).

## Keyboard shortcuts

Press **?** anywhere outside a field to see every shortcut.

![The keyboard shortcuts dialog](../images/shortcuts.webp)
