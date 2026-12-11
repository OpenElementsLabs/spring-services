# MCP server

`spring-services-mcp` turns your application into a [Model Context Protocol](https://modelcontextprotocol.io)
server. It serves the Streamable HTTP transport at `/mcp`, protects it with the library's API-key
authentication, and exposes the tools that your application contributes through `McpToolProvider`
beans. The module carries no domain knowledge: every tool comes from your code.

## Installation

Add the module next to `spring-services-core`. The version is managed by the BOM (see
[Installation](../getting-started/installation.md)):

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-mcp</artifactId>
</dependency>
```

The module pulls in the official Java MCP SDK (`io.modelcontextprotocol.sdk:mcp-core` and
`mcp-json-jackson3`) and Spring AI's WebMVC transport (`org.springframework.ai:mcp-spring-webmvc`). If
you depend on `spring-services-all`, the MCP module is already included.

## Activation

The auto-configuration `McpAutoConfiguration` is registered when the module is on the classpath and is
guarded by `@ConditionalOnClass(io.modelcontextprotocol.server.McpServer.class)`. It imports
`McpConfiguration`, which works in two stages:

- **Always** (module on the classpath): `McpProperties` is bound and the helper beans `McpPaging` and
  `McpToolSupport` are registered, so your tool providers can be wired in any environment.
- **Only with `openelements.mcp.enabled=true`**: the MCP server, the `/mcp` endpoint and its security
  filter chain are created.

The endpoint is **off by default**. While it is off there is no `/mcp` endpoint, no server and no
security chain, and your `McpToolProvider` beans are simply unused. Turn it on deliberately per
environment, because the tools can expose your application's data to external clients.

When enabled, the server needs these beans from the rest of the application. If one is missing,
startup fails:

- `ApiKeyDataService` and the `apiKeyAuthenticationEntryPoint` from the core security and API-key
  setup (see [Security](../core/security.md)),
- a Jackson 3 `JsonMapper` (provided by Spring Boot's Jackson auto-configuration),
- Spring WebMVC, which serves the endpoint.

## Configuration

| Property                                  | Default      | Description                                                                                         |
|-------------------------------------------|--------------|-----------------------------------------------------------------------------------------------------|
| `openelements.mcp.enabled`                | `false`      | Master switch for the server, the `/mcp` endpoint and its security chain.                          |
| `openelements.mcp.server-name`            | `MCP Server` | Server name advertised to clients during `initialize` (often shown in their tool picker).          |
| `openelements.mcp.server-version`         | `0.0.0`      | Server version advertised to clients.                                                               |
| `openelements.mcp.default-page-size`      | `20`         | Page size used by `McpPaging` / `McpToolSupport.paginate` when a call omits `size`.                |
| `openelements.mcp.max-page-size`          | `50`         | Upper bound for `size`; larger requests are clamped to this value.                                  |
| `openelements.mcp.auth.api-key.enabled`   | `true`       | Registers the `X-API-Key` security chain for `/mcp`.                                                |
| `openelements.mcp.auth.oidc.enabled`      | `false`      | Reserved for a future per-user OIDC profile. Currently bound but has no effect.                     |

Example:

```properties
openelements.mcp.enabled=true
openelements.mcp.server-name=Example App
openelements.mcp.server-version=1.4.0
```

The endpoint path `/mcp` is fixed and cannot be configured.

## Authentication

With `auth.api-key.enabled=true` (the default) the module registers a dedicated
`SecurityFilterChain` for `/mcp` and `/mcp/**` with `@Order(0)`, ahead of the library's other chains.
It is stateless, has CSRF disabled, and requires every request to carry a valid API key in the
`X-API-Key` header. Keys are the same API keys the core library manages (see
[Security](../core/security.md)).

A missing or invalid key is answered with `401` by the library's API-key entry point. With problem
details enabled (the default) the body is `application/problem+json` and the response carries
`WWW-Authenticate: ApiKey realm="external"` (see [Problem details](../core/problem-details.md)).

!!! warning "Any valid API key can call every tool"
    The MCP chain only checks that the key is valid. It allows `POST` (unlike the library's external
    API chain, which is limited to `GET`), and it applies no per-tool or per-role authorization. If a
    tool must be restricted, check that inside the tool. Keep tools read-only unless every key holder
    may perform the write.

Setting `openelements.mcp.auth.api-key.enabled=false` removes this chain while the endpoint stays
active. `/mcp` is then handled by whichever other filter chain in your application matches it. Only
do this if you provide your own chain for `/mcp`.

The calling key's name is used for logging only: every tool call logs one `INFO` line
`MCP tool call tool=<name> actor=apikey:<key-name>`. Tool arguments are never logged, and MCP calls
are not written to the audit log.

## Usage

### Contribute tools

Implement `McpToolProvider` as a Spring bean. All providers are collected into a single synchronous
MCP server at startup; there is no ordering between them. Build each tool with `McpTools.tool(...)` and
wrap its logic with `McpToolSupport.spec(...)`, which handles logging, JSON serialization of the
result and error mapping.

```java
import static com.openelements.spring.base.mcp.McpTools.paginationProps;
import static com.openelements.spring.base.mcp.McpTools.integer;
import static com.openelements.spring.base.mcp.McpTools.prop;
import static com.openelements.spring.base.mcp.McpTools.requiredUuid;
import static com.openelements.spring.base.mcp.McpTools.string;
import static com.openelements.spring.base.mcp.McpTools.tool;
import static com.openelements.spring.base.mcp.McpTools.uuidProp;

import com.openelements.spring.base.mcp.McpToolProvider;
import com.openelements.spring.base.mcp.McpToolSupport;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Component;

@Component
public class BookMcpTools implements McpToolProvider {

    private final McpToolSupport support;
    private final BookService bookService;

    public BookMcpTools(final McpToolSupport support, final BookService bookService) {
        this.support = support;
        this.bookService = bookService;
    }

    @Override
    public List<SyncToolSpecification> toolSpecifications() {
        final Map<String, Object> listProps = paginationProps();
        listProps.put("title", prop("string", "Optional case-insensitive title filter."));

        return List.of(
                support.spec(
                        tool("list_books", "Lists books, paginated.", listProps, List.of()),
                        args -> support.paginate(
                                bookService.findByTitle(string(args, "title")),
                                integer(args, "page"),
                                integer(args, "size"))),
                support.spec(
                        tool("get_book", "Returns a single book by its id.",
                                Map.of("id", uuidProp("Id of the book.")), List.of("id")),
                        args -> bookService.findById(requiredUuid(args, "id"))
                                .orElseThrow(() -> new NoSuchElementException("Book not found"))));
    }
}
```

`BookService` stands for your own service. The value a tool returns is serialized with the
application's Jackson mapper and sent to the client as a single text content item containing JSON.

### Schema and argument helpers

`McpTools` holds static helpers. Every input schema built with `tool(...)` is an `object` schema with
`additionalProperties: false`.

| Helper                                  | Purpose                                                                                     |
|-----------------------------------------|---------------------------------------------------------------------------------------------|
| `tool(name, description, props, required)` | Builds the tool definition.                                                              |
| `prop(type, description)`               | Property of a JSON-schema type such as `"string"`, `"integer"`, `"boolean"`.                |
| `uuidProp(description)`                 | String property with `format: uuid`.                                                        |
| `uuidArray(description)`                | Array of UUID strings.                                                                      |
| `paginationProps()`                     | Mutable map with `page` and `size` properties; add your own properties to it.               |
| `string`, `requiredString`              | Read a string argument; the `required` variant rejects missing or blank values.             |
| `integer`, `bool`                       | Read an optional integer or boolean.                                                        |
| `uuid`, `requiredUuid`, `uuidList`      | Read UUID arguments.                                                                        |

The readers throw `IllegalArgumentException` for missing required or malformed values, which the
client receives as an invalid-argument error.

### Pagination

Collection tools should return `McpPage<T>` instead of a bare list. The envelope carries `items`,
`page`, `size`, `totalCount` and `hasMore`, so the model can tell that further pages exist.

- `McpToolSupport.paginate(list, page, size)` slices a list that is already fully loaded.
- `McpPage.from(springDataPage)` wraps a Spring Data `Page`. Build the `Pageable` with
  `McpPaging.toPageable(page, size, sort)` so the configured default and maximum apply.

A `null` page means `0` and a `null` size means `default-page-size`. A size above `max-page-size` is
clamped. A size below `1` or a negative page is rejected as an invalid argument.

## Errors and caveats

Exceptions thrown by tool logic do not fail the JSON-RPC request. `McpToolSupport.spec` turns them
into a tool result with `isError: true` and a text message:

| Thrown by your tool        | Text returned to the client                         | Logged as |
|----------------------------|-----------------------------------------------------|-----------|
| `IllegalArgumentException` | `Invalid argument: <message>`                       | `INFO`    |
| `NoSuchElementException`   | the exception message                               | `INFO`    |
| `McpUnavailableException`  | the exception message                               | `INFO`    |
| any other exception        | `Internal error executing tool <name>`              | `WARN`    |

Throw `McpUnavailableException` when a backing subsystem is temporarily unavailable, for example while
the [search index](search.md) is still bootstrapping.

Further points to keep in mind:

- Messages of the first three exception types are sent to the client verbatim. Do not put internal
  details in them. The `NoSuchElementException` from a plain `Optional.orElseThrow()` reads
  `No value present`, so pass a supplier with a meaningful message.
- For other exceptions only the exception's simple class name is logged, without message or stack
  trace. Log inside the tool if you need more detail for debugging.
- `paginationProps()` describes `size` as "default 20, max 50" regardless of your configuration. If you
  change the page-size properties, override the `size` property description in your own schema.
- `McpTools.integer` truncates fractional numbers, and `McpTools.bool` reads any string other than
  `true` (case-insensitive) as `false`.
- The tool catalog is built once at startup. Tools cannot be added or removed at runtime.
