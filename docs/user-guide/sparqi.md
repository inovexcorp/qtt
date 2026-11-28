# SPARQi Assistant

SPARQi is an optional AI assistant built into the route editor. It knows the route you have open (its template,
graphmart and layers) and can look up the graphmart's ontology, so it can answer questions like "how are books
linked to authors?" and write or change the query for you.

SPARQi is available when your administrator has turned it on and connected a language model
([SPARQi setup](../admin/sparqi.md)). Using it needs the **editor** role.

![SPARQi beside the template editor](../images/sparqi-chat.webp)

## Opening SPARQi

On a route's page, click **SPARQi** in the header (or use **Toggle SPARQi assistant** in the quick actions bar). The
panel opens beside the current tab. Drag its edge to make it wider, or focus the edge and use the arrow keys.

SPARQi starts by saying what it can see: the route and how many ontology elements it has loaded from the graphmart.

## Asking questions

Type in the box at the bottom and press **Ctrl+Enter** (or click send). Answers are formatted, and code blocks have a
copy button. Good questions to start with:

- **Exploring:** "What classes are in this graphmart?", "Which properties does a Book have?"
- **Connecting:** "How do I get from a review to the book's author?"
- **Writing:** "Add an optional filter on publication year, from a `from` and `to` parameter."
- **Fixing:** "This route returns nothing when `genre` is set. Why?"
- **Explaining:** "Explain what this template does, line by line."

SPARQi suggests changes; it never edits your template itself. Copy what you want into the editor, then check it on
the [Test tab](routes.md#test-tab) before saving.

## What SPARQi can look up

SPARQi has tools it uses on its own when a question needs them:

| Tool | What it does |
|---|---|
| `lookupOntologyElements` | Searches classes, properties and individuals by keyword |
| `getAllClasses` | Lists the graphmart's classes |
| `getAllProperties` | Lists properties with their domains and ranges |
| `getIndividuals` | Lists named individuals |
| `getPropertyDetails` | Describes one property in detail |

When filling in test values it can also run small read-only queries against the graphmart to find real example data.

The panel's **info** button shows the context SPARQi works from: the route, its template, graphmart and layers, and
the number of ontology elements loaded. Click the count to browse the elements by type.

## Generating test values

On the Test tab, **Let SPARQi fill it in** reads the template, explores the ontology and the data, and fills in the
request with realistic values. It explains its choices and how confident it is. Add **Guidance** to steer it ("use an
author who has written at least two books") or tick **Include edge cases**. See [Test tab](routes.md#test-tab).

## Conversations

- A conversation belongs to you and to the route: other users can't see it (admins can).
- It stays in your browser while you work on the route, so it survives a reload, and ends after an hour without use
  (your administrator can change this).
- The bin button clears the conversation and starts again with the same context.

## Tips

- Name things the way the ontology does; SPARQi looks terms up by keyword.
- Paste the error message when asking about a failing route.
- Ask for one change at a time and test each.
- SPARQi can be wrong. Treat its answers as a draft and check them on the Test tab.

## Privacy

Your questions, the route's template and ontology terms are sent to the language model your administrator
configured. Don't paste secrets into the chat.
