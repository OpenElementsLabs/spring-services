# Search

`spring-services-search` adds full-text search with [Meilisearch](https://www.meilisearch.com/), a
search engine you run next to your application. The module sets up your indexes and fills them at
startup, gives you a client for updates and queries, and makes highlighted results safe to show in a
browser.

You decide what is searchable: you turn your objects into documents, and the module sends them.

## Quick start

This example makes books searchable.

### 1. Add the module and connect it

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-search</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

=== "application.properties"

    ```properties
    openelements.meilisearch.enabled=true
    openelements.meilisearch.host=http://localhost:7700
    openelements.meilisearch.master-key=${MEILI_MASTER_KEY}
    openelements.meilisearch.index-prefix=myapp_
    ```

=== "application.yaml"

    ```yaml
    openelements:
      meilisearch:
         enabled: true 
         host: http://localhost:7700
         master-key: ${MEILI_MASTER_KEY}
         index-prefix: myapp_
    ```

### 2. Describe the index

Register one `IndexSettings` bean per index, and one `SearchIndexBootstrapStep` that delivers its
documents at startup:

```java
@Configuration
@ConditionalOnProperty("openelements.meilisearch.enabled") // (1)!
public class BookSearchConfig {

    @Bean
    IndexSettings bookIndex(MeilisearchProperties properties) {
        return new IndexSettings(
                properties.resolveIndex("books"), // (2)!
                "id",
                List.of("title", "author"),  // searchable
                List.of("author"),           // usable in filters
                List.of("title"));           // usable for sorting
    }

    @Bean
    SearchIndexBootstrapStep bookDocuments(MeilisearchProperties properties, BookDataService books) {
        return new SearchIndexBootstrapStep() {

            @Override
            public String indexUid() {
                return properties.resolveIndex("books");
            }

            @Override
            public Stream<Map<String, Object>> documents() {
                return books.getAll().stream().map(BookSearchConfig::toDocument);
            }
        };
    }

    static Map<String, Object> toDocument(BookDto book) {
        return Map.of("id", book.id().toString(), "title", book.title(), "author", book.author());
    }
}
```

1. While search is turned off, none of the module's beans exist. Put the same condition on your own
    beans that inject them, or the application won't start.
1. Adds the prefix: `myapp_books`. The module **never** adds it for you, so use `resolveIndex`
    wherever you pass an index name.

### 3. Keep the index up to date

The index is filled at startup. After that, send changes yourself, for example from the
[lifecycle events](../core/data-layer.md#lifecycle-events) of your data service:

```java
@Component
@ConditionalOnProperty("openelements.meilisearch.enabled")
public class BookIndexer {

    private final MeilisearchClient client;
    private final String index;

    public BookIndexer(MeilisearchClient client, MeilisearchProperties properties) {
        this.client = client;
        this.index = properties.resolveIndex("books");
    }

    @TransactionalEventListener
    public void onCreate(OnObjectCreate<BookDto> event) {
        client.addDocuments(index, List.of(BookSearchConfig.toDocument(event.getData())));
    }

    @TransactionalEventListener
    public void onUpdate(OnObjectUpdate<BookDto> event) {
        client.addDocuments(index, List.of(BookSearchConfig.toDocument(event.getData()))); // (1)!
    }

    @TransactionalEventListener
    public void onDelete(OnObjectDelete<BookDto> event) {
        client.deleteDocument(index, event.entityId().toString());
    }
}
```

1. `addDocuments` replaces a document that has the same id.

`@TransactionalEventListener` waits for the commit, so the index never contains a change that was
rolled back.

### 4. Search

You build the query as described in the
[Meilisearch documentation](https://www.meilisearch.com/docs/reference/api/multi_search), and
`multiSearch` returns the raw answer:

```java
@RestController
@ConditionalOnProperty("openelements.meilisearch.enabled")
public class BookSearchController {

    private final MeilisearchClient client;
    private final MeilisearchProperties properties;
    private final SearchReadinessState readiness;

    public BookSearchController(MeilisearchClient client, MeilisearchProperties properties,
                                SearchReadinessState readiness) {
        this.client = client;
        this.properties = properties;
        this.readiness = readiness;
    }

    public record Hit(String id, String titleHtml) {}

    @GetMapping("/api/books/search")
    public List<Hit> search(@RequestParam String q) {
        if (readiness.isBootstrapping()) { // (1)!
            throw new ProblemException(StandardProblemType.SERVICE_UNAVAILABLE,
                    "The search index is being built");
        }
        JsonNode response = client.multiSearch(Map.of("queries", List.of(Map.of(
                "indexUid", properties.resolveIndex("books"),
                "q", q,
                "limit", 20,
                "attributesToHighlight", List.of("title"),
                "highlightPreTag", Highlighter.PRE_MARK, // (2)!
                "highlightPostTag", Highlighter.POST_MARK))));

        List<Hit> hits = new ArrayList<>();
        for (JsonNode hit : response.path("results").path(0).path("hits")) {
            hits.add(new Hit(
                    hit.path("id").asString(""),
                    Highlighter.safeHighlight(hit.path("_formatted").path("title").asString(""))));
        }
        return hits;
    }
}
```

1. `true` until the index has been filled after startup.
1. Always use these two markers for highlighting; see [Safe highlighting](#safe-highlighting).

`JsonNode` is Jackson 3's `tools.jackson.databind.JsonNode`.

## How it works

### What happens at startup

Once the application has started, three steps run in this order:

| Step              | What happens                                                                                                        | If it fails                                          |
| ----------------- | ------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------- |
| 1. Restricted key | If you declare a [`ScopedKeySpec`](#use-a-restricted-key), the master key is exchanged for a key with fewer rights. | A warning is logged and the master key stays in use. |
| 2. Index settings | Every `IndexSettings` index is created if needed, and its three attribute lists are written.                        | An error is logged.                                  |
| 3. Reindex        | Every `SearchIndexBootstrapStep` delivers its documents, which are sent in batches of 500.                          | An error is logged, and the other steps still run.   |

None of these failures stop the application. If Meilisearch can't be reached, the steps are skipped
with a warning and run again only at the next start.

### Safe highlighting

Meilisearch can mark the matching words in a result. If you let it insert `<em>` tags and show the
result as HTML, any HTML inside your data is shown too, which opens the door to script injection.

`Highlighter` avoids that. You ask Meilisearch to use two invisible marker characters instead of tags,
and `safeHighlight` first escapes the whole text and only then turns the markers into `<em>` and
`</em>`. The result is safe to insert as HTML.

### Reindex in the background

By default, the reindex runs on the startup thread. For a large index, move it to the background:
enable async processing and provide an executor named exactly `searchIndexExecutor`:

```java
@Configuration
@EnableAsync
public class SearchAsyncConfig {

    @Bean
    ThreadPoolTaskExecutor searchIndexExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setMaxPoolSize(1);
        executor.setThreadNamePrefix("search-index-");
        return executor;
    }
}
```

!!! warning "If your application already uses `@EnableAsync`"

    Then the `searchIndexExecutor` bean is **required** when search is enabled. Without it, startup
    fails as soon as the reindex begins.

### Use a restricted key

The master key can do everything in Meilisearch. Declare a `ScopedKeySpec` to work with a key that is
limited to your indexes:

```java
@Bean
ScopedKeySpec searchKey(MeilisearchProperties properties) {
    return new ScopedKeySpec(
            List.of(properties.resolveIndex("*")),
            List.of("search", "documents.add", "documents.delete",
                    "indexes.create", "settings.update", "tasks.get"));
}
```

The new key is used for **everything** from then on, including the index settings and the reindex.
Grant all the actions above, or those steps fail.

## Configuration

| Property                                   | Default                         | Description                                                                       |
| ------------------------------------------ | ------------------------------- | --------------------------------------------------------------------------------- |
| `openelements.meilisearch.enabled`         | `false`                         | Turns search on                                                                   |
| `openelements.meilisearch.host`            | none, **required** when enabled | Address of Meilisearch. If it's missing or blank, the application doesn't start.  |
| `openelements.meilisearch.master-key`      | none                            | Master key *(secret)*. Leave it out only if Meilisearch runs without one.         |
| `openelements.meilisearch.index-prefix`    | empty                           | Prefix that `resolveIndex` adds, for sharing one Meilisearch between applications |
| `openelements.meilisearch.request-timeout` | `5s`                            | **Not applied yet**; see [Caveats](#caveats)                                      |

## API reference

Package: `com.openelements.spring.base.services.search`

### `MeilisearchClient`

| Method                                                            | Description                                               |
| ----------------------------------------------------------------- | --------------------------------------------------------- |
| `multiSearch(Map<String, Object> body)`                           | Runs one or more searches and returns the raw `JsonNode`. |
| `addDocuments(String index, List<Map<String, Object>> documents)` | Adds or replaces documents. Returns a task id.            |
| `deleteDocument(String index, String id)`                         | Removes a document. Returns a task id.                    |
| `waitForTask(long taskId, Duration timeout)`                      | Waits for a task: `SUCCEEDED`, `FAILED` or `TIMED_OUT`.   |
| `updateSettings(String index, Map<String, Object> settings)`      | Writes any Meilisearch index settings. Returns a task id. |
| `isHealthy()`                                                     | Whether Meilisearch is reachable and ready. Never throws. |

Meilisearch applies writes in the background. `addDocuments` returns before the change is searchable;
use `waitForTask` if you need to know the outcome, for example in a test.

| Exception                      | When                                                                                                       |
| ------------------------------ | ---------------------------------------------------------------------------------------------------------- |
| `MeilisearchException`         | Meilisearch answers with an error status other than `404`. The message contains the status and the answer. |
| Spring's `RestClientException` | Meilisearch can't be reached                                                                               |

### Other types

| Type                       | Description                                                                                         |
| -------------------------- | --------------------------------------------------------------------------------------------------- |
| `IndexSettings`            | `indexUid`, `primaryKey`, `searchableAttributes`, `filterableAttributes`, `sortableAttributes`      |
| `SearchIndexBootstrapStep` | `indexUid()` and `documents()`. The module closes the stream. Use `@Order` to control the sequence. |
| `ScopedKeySpec`            | `indexes` and `actions` of the restricted key                                                       |
| `SearchReadinessState`     | `isBootstrapping()`                                                                                 |
| `MeilisearchProperties`    | The configuration, plus `resolveIndex(String)`                                                      |
| `Highlighter`              | `PRE_MARK`, `POST_MARK` and `safeHighlight(String)`; `null` becomes an empty string                 |

## Caveats

**Deleted objects can stay in the index**: The reindex adds and replaces documents but never removes any.
If a delete doesn't reach Meilisearch, the document stays until you remove it.

**`request-timeout` has no effect yet**: The property is read but not passed to the HTTP client, so the
client's default timeouts apply.

**`404` answers don't throw**: `addDocuments` and `deleteDocument` then return task id `0`. If changes don't
show up, check first that you built the index name with `resolveIndex`.

**`documents()` runs outside a transaction**: A stream that reads from the database lazily fails. Load the
data inside the method, page by page for large tables.

**Each start creates a new restricted key**: With a `ScopedKeySpec`, a key without an expiry date is added
to Meilisearch at every start, and old ones are never deleted. Clean them up from time to time.

**Settings are replaced, not merged**: The three attribute lists are written at every start. An empty list
clears that setting in Meilisearch.
