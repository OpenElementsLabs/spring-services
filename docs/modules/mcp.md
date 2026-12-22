# MCP server

`spring-services-mcp` lets AI assistants use your application. It adds a
[Model Context Protocol](https://modelcontextprotocol.io) (MCP) server at `/mcp`, protected by the
library's [API keys](../core/api-keys.md). You write the **tools**, such as "search books" or "get
order"; the module handles the protocol, authentication, logging, paging and errors.

## Quick start

### 1. Add the module and turn it on

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-mcp</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

=== "application.properties"

    ```properties
    openelements.mcp.enabled=true
    openelements.mcp.server-name=Book Store
    openelements.mcp.server-version=1.0.0
    ```

=== "application.yaml"

    ```yaml
    openelements:
        mcp:
            enabled: true 
            server-name: Book Store
            server-version: 1.0.0
    ```

The server is off by default, because its tools can expose your data to external clients.

### 2. Write a tool

Implement `McpToolProvider` as a Spring bean. The static helpers come from `McpTools`:

```java
import static com.openelements.spring.base.mcp.McpTools.*;

@Component
public class BookTools implements McpToolProvider {

    private final McpToolSupport support;
    private final BookDataService books;

    public BookTools(McpToolSupport support, BookDataService books) {
        this.support = support;
        this.books = books;
    }

    @Override
    public List<SyncToolSpecification> toolSpecifications() {
        return List.of(getBook(), listBooks());
    }

    private SyncToolSpecification getBook() {
        return support.spec(
                tool("get_book", "Returns one book by its id.", // (1)!
                        Map.of("id", uuidProp("Id of the book.")),
                        List.of("id")), // (2)!
                args -> {
                    UUID id = requiredUuid(args, "id");
                    return books.findById(id)
                            .orElseThrow(() -> new NoSuchElementException("No book " + id)); // (3)!
                });
    }

    private SyncToolSpecification listBooks() {
        return support.spec(
                tool("list_books", "Lists all books, page by page.", paginationProps(), List.of()),
                args -> support.paginate(books.getAll(), integer(args, "page"), integer(args, "size")));
    }
}
```

1. The assistant reads the name and the description to decide when to use the tool. Be specific.
1. The names of the required arguments.
1. The message is sent to the assistant, so make it helpful and keep internals out of it.

`SyncToolSpecification` is `io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification`.
Whatever a tool returns is sent to the client as JSON.

### 3. Connect a client

Create an [API key](../core/api-keys.md#2-create-a-key) and configure your MCP client with:

| Setting   | Value                     |
| --------- | ------------------------- |
| Transport | Streamable HTTP           |
| URL       | `https://<your-host>/mcp` |
| Header    | `X-API-Key: <your key>`   |

To check the endpoint without a client, send the first message of the protocol yourself:

```bash
curl https://app.example.com/mcp \
  -H "X-API-Key: $API_KEY" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1.0"}}}'
```

The answer contains your `server-name`. A `401` means the key is missing or wrong.

## How it works

### Tools

At startup the module collects the tools of every `McpToolProvider` bean into one server. You can have
as many providers as you like, for example one per feature.

`McpToolSupport.spec(...)` wraps your code. For every call it runs the tool, turns the result into
JSON with your application's Jackson configuration, and writes one log line with the tool name and
the name of the API key. Arguments are never logged.

### Errors

An exception in a tool doesn't break the connection. The client gets a result marked as an error,
with this text:

| Your tool throws           | The client sees                                                                                                 |
| -------------------------- | --------------------------------------------------------------------------------------------------------------- |
| `IllegalArgumentException` | `Invalid argument: <message>`                                                                                   |
| `NoSuchElementException`   | The exception's message                                                                                         |
| `McpUnavailableException`  | The exception's message. Use it when something is temporarily not ready, such as the [search index](search.md). |
| Anything else              | `Internal error executing tool <name>`                                                                          |

### Paging

Return lists as an `McpPage`, so the assistant knows whether there is more to fetch:

```json
{ "items": [], "page": 0, "size": 20, "totalCount": 137, "hasMore": true }
```

`support.paginate(...)` cuts a page out of a list that is already in memory. For larger tables, let
the database do it. Inject `McpPaging` and wrap the Spring Data page:

```java
args -> McpPage.from(books.findAll(
        paging.toPageable(integer(args, "page"), integer(args, "size"), Sort.by("title"))))
```

Pages start at `0`. A missing size uses the default, a size above the maximum is lowered to it, and a
size below `1` or a negative page is an invalid argument.

### Security

`/mcp` has its own filter chain, ahead of the [core chains](../core/security.md). It accepts API keys
only; a JWT doesn't work there. A missing or unknown key gets a `401`.

## Configuration

| Property                                | Default      | Description                                                                                                              |
| --------------------------------------- | ------------ | ------------------------------------------------------------------------------------------------------------------------ |
| `openelements.mcp.enabled`              | `false`      | Starts the server and opens `/mcp`                                                                                       |
| `openelements.mcp.server-name`          | `MCP Server` | Name shown to clients                                                                                                    |
| `openelements.mcp.server-version`       | `0.0.0`      | Version shown to clients                                                                                                 |
| `openelements.mcp.default-page-size`    | `20`         | Page size when the client sends none                                                                                     |
| `openelements.mcp.max-page-size`        | `50`         | Largest page size a client gets                                                                                          |
| `openelements.mcp.auth.api-key.enabled` | `true`       | Registers the API-key filter chain. With `false`, `/mcp` falls under your other filter chains, by default the JWT chain. |
| `openelements.mcp.auth.oidc.enabled`    | `false`      | Reserved for later; has no effect                                                                                        |

The path `/mcp` can't be changed.

## API reference

Package: `com.openelements.spring.base.mcp`

### `McpTools`: describing a tool

| Method                                             | Description                                                                                    |
| -------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| `tool(name, description, properties, required)`    | The tool definition. Arguments that aren't listed in `properties` are declared as not allowed. |
| `prop(type, description)`                          | A property of a JSON type: `"string"`, `"integer"`, `"boolean"`, ...                           |
| `uuidProp(description)` / `uuidArray(description)` | A UUID, or a list of UUIDs                                                                     |
| `paginationProps()`                                | `page` and `size`, as a map you can add your own properties to                                 |

### `McpTools`: reading arguments

| Method                      | Returns      | If the argument is missing        |
| --------------------------- | ------------ | --------------------------------- |
| `string(args, key)`         | `String`     | `null`                            |
| `requiredString(args, key)` | `String`     | Invalid argument; also when blank |
| `integer(args, key)`        | `Integer`    | `null`                            |
| `bool(args, key)`           | `Boolean`    | `null`                            |
| `uuid(args, key)`           | `UUID`       | `null`                            |
| `requiredUuid(args, key)`   | `UUID`       | Invalid argument                  |
| `uuidList(args, key)`       | `List<UUID>` | `null`                            |

A malformed number or UUID is an invalid argument as well.

### Beans

| Bean             | Methods                                                                  |
| ---------------- | ------------------------------------------------------------------------ |
| `McpToolSupport` | `spec(tool, logic)`, `paginate(list, page, size)`                        |
| `McpPaging`      | `toPageable(page, size, sort)`, `resolvePage(page)`, `resolveSize(size)` |

Both exist even while the server is turned off, so your tool providers always start.

## Caveats

**Every API key can call every tool**: There are no permissions per key or per tool. This is also the one
place where an API key isn't limited to reading: if a tool changes data, any key holder can use it.
Prefer read-only tools.

**There is no current user in a tool**: A tool may run on a different thread than the request. Don't use
`AuthService` or `UserService` in it. Changes a tool makes are attributed to the system user in the
[audit log](../core/audit-log.md).

**Reading isn't audited**: Tool calls appear in the application log only.

**Unexpected errors are logged briefly**: For an exception in the "anything else" row, the log contains
only the exception's class name. Catch and log it yourself if you need the details.

**The paging description is fixed**: `paginationProps()` always tells the assistant "default 20, max 50".
If you change the page-size properties, replace the entry:
`props.put("size", prop("integer", "Page size (default 50, max 200)."))`.

**Tools are fixed at startup**: They can't be added or removed while the application runs.
