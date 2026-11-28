# Getting Started

This tutorial takes you from a fresh QTT to a working query endpoint in about ten minutes. You will connect QTT to
Graph Studio, publish a route, test it, and call it.

**You need:**

- QTT running and reachable in your browser (to start one locally:
  `docker run -d --name qtt -p 8443:8443 docker.io/inovexis/qtt:latest`, then open <https://localhost:8443>)
- A Graph Studio (Anzo) server, a service account on it, and a graphmart to query
- The **editor** role in QTT to create routes, and **admin** to create datasources (when sign-in is off, everyone has
  every role)
- Basic familiarity with SPARQL

The screenshots use a demo "Book Store" graphmart; use your own data as you follow along.

## Step 1: Sign in

Open QTT in your browser. If your administrator turned on single sign-on, you are sent to your organization's
sign-in page first; sign in with your usual account and you land back in QTT. With sign-in off you go straight in.

![Signing in through the identity provider](../images/sign-in.webp)

QTT opens on the **Metrics** page. The menu button (☰) at the top left opens the main sections: **Metrics**,
**Routes**, **Datasources** and **Settings**. The search field in the middle of the top bar finds anything in QTT
(see [Search and Shortcuts](search-and-shortcuts.md)), and your name at the top right shows who you are signed in as.

Click your name to open the user menu. It shows your username and QTT role, **API docs** (the management API's
interactive reference, in a new tab; see [API Reference](../reference/api.md#interactive-docs-swagger-ui)) and
**Sign out**. With sign-in off there is no user menu; find **API docs** in the search field instead. If your
administrator turned the API docs off, the item isn't shown.

## Step 2: Connect a datasource

A **datasource** tells QTT how to reach a Graph Studio server.

1. Open **Datasources** and click **Add datasource**.
2. Fill in the form:
    - **Datasource ID**: a short name such as `bookstore-dev`. Routes and the API refer to it by this name, and it
      can't be changed later.
    - **URL**: the Graph Studio server, for example `https://graphstudio.example.com`.
    - **Username** and **Password**: the service account QTT signs in with. Use an account with read access to the
      graphmarts your routes will query.
    - **Timeout** (30 seconds) and **Max query header length** (1024) can stay as they are.
    - Leave **Validate HTTPS certificates** on, unless the server is a test system with a self-signed certificate.
3. Click **Test connection**. QTT signs in and reads the server's graphmarts; "Connection succeeded" means the
   settings work.

    ![The new datasource form after a successful connection test](../images/datasource-new.webp)

4. Click **Create datasource**. Its page opens, and within a couple of minutes the first health check shows it as
   **Up**.

## Step 3: Create a route

A **route** is a query endpoint. You give it a name, point it at a graphmart, and write the query as a template.

1. Open **Routes** and click **Add route**.
2. **Request**:
    - **Route name**: `books-by-genre`. This becomes the endpoint's URL, `/query/books-by-genre`, shown under the
      form along with a ready-to-copy `curl` command.
    - **HTTP methods**: leave **GET** selected.
    - **Description**: `Books in one genre, oldest first`. Callers see this, so say what the route answers.
3. **Data**:
    - **Datasource**: pick `bookstore-dev`. Its health is shown next to its name.
    - **Graphmart**: start typing and pick one from the list QTT reads from Graph Studio.
    - **Layers** (optional): pick layers to limit the query, or leave it empty to query every layer.
4. **Template**: paste the query. Values from the request are filled in with `${headers.<name>}`; here the `genre`
   and `limit` query parameters, each with a default:

    ```freemarker
    PREFIX bk: <http://example.com/bookstore#>

    CONSTRUCT {
      ?book bk:title ?title ;
        bk:publishedYear ?year ;
        bk:writtenBy ?author .
      ?author bk:name ?authorName .
    }
    WHERE {
      ?book a bk:Book ;
        bk:title ?title ;
        bk:hasGenre bk:${headers.genre!"ScienceFiction"} ;
        bk:writtenBy ?author .
      ?author bk:name ?authorName .
      OPTIONAL { ?book bk:publishedYear ?year }
    }
    ORDER BY ?year
    LIMIT ${(headers.limit!"20")?number?c}
    ```

    The editor checks the template as you type: **Parses** means it is valid FreeMarker.

5. **Access** and **Caching** can stay at their defaults for now. The warning under Access is a reminder that, by
   default, anyone who can reach the server can call the route; see [Who can call a route](routes.md#who-can-call-a-route).

![The new route form, filled in](../images/route-new.webp)

6. Click **Create route**. The route's page opens, and the route is already **Running**.

![The new route's page](../images/route-created.webp)

!!! note "Using a value safely"
    The genre value above is inserted into the query as part of a name, so a caller could try to inject SPARQL. That
    is fine for a tutorial, but before publishing a route, read
    [Using request values safely](templates.md#using-request-values-safely).

## Step 4: Test it

Open the **Test** tab. QTT reads the template and lists the values it uses as query parameters. Fill one in (for
example `genre` = `Mystery`) and click **Run test**. QTT runs the route as it is in the editor (saved or not) and shows
the results, with the SPARQL it built under **SPARQL it built**.

![The Test tab with results](../images/route-test.webp)

If SPARQi is enabled, **Generate test values** asks it to read the template, look at the ontology and the data, and
fill in realistic values for you.

## Step 5: Call it

The route is live at the URL shown on its page. From a terminal:

```bash
curl "https://localhost:8443/query/books-by-genre?genre=Mystery&limit=5"
```

(Add `-k` if QTT still uses its bundled self-signed certificate.) The response is JSON-LD:

```json
{
  "@graph" : [ {
    "@id" : "http://example.com/bookstore/book/b3",
    "@type" : "bk:Book",
    "bk:title" : "The Name of the Rose",
    "bk:publishedYear" : 1980,
    "bk:writtenBy" : { "@id" : "http://example.com/bookstore/author/eco" }
  } ]
}
```

A `POST` with a JSON body works too if you enable **POST** for the route; see
[Reading the request](templates.md#reading-the-request).

## Step 6: Watch it work

Open **Metrics** to see calls per minute, processing time and the busiest routes, updated live. The Routes page also
shows each route's last 30 minutes of traffic. See [Monitoring with Metrics](metrics.md).

## Next steps

- Learn the template language: [Writing Templates](templates.md)
- Everything a route can do: [Working with Routes](routes.md)
- Close the route to anonymous callers: [Who can call a route](routes.md#who-can-call-a-route)
- Get help writing queries: [SPARQi](sparqi.md)
