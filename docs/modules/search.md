# Search (Meilisearch)

`spring-services-search` connects your application to a [Meilisearch](https://www.meilisearch.com/)
instance that runs next to it. At startup it can exchange the master key for a scoped key, apply
per-index settings and run a full reindex. At runtime it gives you `MeilisearchClient` for writes and
queries, and `Highlighter` to render highlighted results safely. The library never sees your domain
types: your application supplies already-mapped documents and the index definitions.

## Installation

Add the module next to `spring-services-core`. The version is managed by the BOM (see
[Installation](../getting-started/installation.md)):

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-search</artifactId>
</dependency>
```

The module adds no third-party dependency. It talks to Meilisearch over Spring's `RestClient`, which
`spring-services-core` already provides. If you depend on `spring-services-all`, the search module is
already included.

## Activation

The auto-configuration `SearchAutoConfiguration` is registered when the module is on the classpath and
imports `SearchConfig`. `SearchConfig` is guarded by
`@ConditionalOnProperty(prefix = "openelements.meilisearch", name = "enabled", havingValue = "true")`:

- **Not enabled (default):** no search bean exists, and no connection settings are needed. Code that
  injects `MeilisearchClient` will fail to start, so guard such beans with the same condition or use
  `ObjectProvider`.
- **Enabled:** `openelements.meilisearch.host` is required. A missing or blank host fails startup with a
  validation error; there is no `localhost` fallback.

Once enabled, a Meilisearch instance that is unreachable at startup does not stop the application.
Each startup step checks `GET /health`, logs a `WARN` and skips its work (see
[Startup sequence](#startup-sequence)).

## Configuration

| Property                                  | Default      | Description                                                                                        |
|-------------------------------------------|--------------|----------------------------------------------------------------------------------------------------|
| `openelements.meilisearch.enabled`        | `false`      | Turns the feature on.                                                                              |
| `openelements.meilisearch.host`           | none         | Base URL of the Meilisearch instance. Required when enabled.                                       |
| `openelements.meilisearch.master-key`     | none         | Master key, sent as `Authorization: Bearer …`. May be omitted for an instance without authentication. |
| `openelements.meilisearch.index-prefix`   | `""`         | Prefix for index names, applied by `MeilisearchProperties.resolveIndex(suffix)`.                   |
| `openelements.meilisearch.request-timeout`| `5s`         | Bound, but currently not applied to the HTTP client (see [Caveats](#errors-and-caveats)).          |

```properties
openelements.meilisearch.enabled=true
openelements.meilisearch.host=http://meilisearch:7700
openelements.meilisearch.master-key=${MEILI_MASTER_KEY}
openelements.meilisearch.index-prefix=myapp_
```

The master key is a secret. Supply it through an environment variable or your secret manager and
never commit it. See [Configuration](../getting-started/configuration.md) for how properties are
supplied in general.

The prefix is not applied automatically. Every index UID you pass to the library (in `IndexSettings`,
`SearchIndexBootstrapStep` or `MeilisearchClient` calls) must already be the full name; build it with
`MeilisearchProperties.resolveIndex("books")`, which returns `myapp_books` for the example above.

## Startup sequence

Three `ApplicationRunner`s run in order after the context has started:

1. **Scoped key** (`@Order(10)`): if a `ScopedKeySpec` bean exists, the library calls `POST /keys` with
   the master key and switches the client to the new key for every later request. Without a
   `ScopedKeySpec` the master key stays in use. If the exchange fails, a `WARN` is logged and the
   master key stays in use.
2. **Index settings** (`@Order(20)`): for every `IndexSettings` bean, the index is created if it does
   not exist and its searchable, filterable and sortable attributes are written. Errors are logged at
   `ERROR`; the application keeps running.
3. **Reindex** (`@Order(30)`): for every `SearchIndexBootstrapStep` bean, the documents are streamed
   into Meilisearch in batches of 500. Each batch waits up to 10 seconds for its Meilisearch task. A
   failed or timed-out batch is logged at `WARN` and the next batch continues. A step that throws is
   logged at `ERROR` and the remaining steps still run. A summary line reports how many steps succeeded
   and failed.

The reindex upserts documents; it does not delete documents that no longer exist in your database.

## Usage

### Define indexes and the reindex

Register one `IndexSettings` and one `SearchIndexBootstrapStep` bean per index, and optionally one
`ScopedKeySpec`:

```java
import com.openelements.spring.base.services.search.IndexSettings;
import com.openelements.spring.base.services.search.MeilisearchProperties;
import com.openelements.spring.base.services.search.ScopedKeySpec;
import com.openelements.spring.base.services.search.SearchIndexBootstrapStep;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Configuration
@ConditionalOnProperty(prefix = "openelements.meilisearch", name = "enabled", havingValue = "true")
public class BookSearchConfig {

    @Bean
    IndexSettings bookIndexSettings(final MeilisearchProperties properties) {
        return new IndexSettings(
                properties.resolveIndex("books"),
                "id",
                List.of("title", "author", "summary"),
                List.of("language"),
                List.of("publishedYear"));
    }

    @Bean
    ScopedKeySpec searchKey(final MeilisearchProperties properties) {
        return new ScopedKeySpec(
                List.of(properties.resolveIndex("*")),
                List.of("search", "documents.add", "documents.delete",
                        "indexes.create", "settings.update", "tasks.get"));
    }

    @Bean
    @Order(1)
    SearchIndexBootstrapStep bookBootstrapStep(
            final MeilisearchProperties properties, final BookRepository repository) {
        return new SearchIndexBootstrapStep() {
            @Override
            public String indexUid() {
                return properties.resolveIndex("books");
            }

            @Override
            public Stream<Map<String, Object>> documents() {
                return repository.findAll().stream().map(book -> Map.<String, Object>of(
                        "id", book.getId().toString(),
                        "title", book.getTitle(),
                        "author", book.getAuthor(),
                        "summary", book.getSummary(),
                        "language", book.getLanguage(),
                        "publishedYear", book.getPublishedYear()));
            }
        };
    }
}
```

`BookRepository` and the `Book` getters stand for your own types. Steps run in Spring `@Order` order;
the interface has no ordering method. The library closes the returned stream. `documents()` runs
outside any transaction, so a stream that depends on an open JPA transaction will not work; load the
data inside the method instead, page by page for large tables.

!!! warning "The scoped key is used for everything after the exchange"
    Once the scoped key is in place, the library uses it for all calls, including the index-settings
    step, the reindex and your own `MeilisearchClient` calls. Grant every action those need, as in the
    example above. A key that only allows `search` makes the settings and reindex steps fail. A new key
    without expiry is created on every startup and the library never deletes old ones.

### Run the reindex asynchronously

The reindex runs through a Spring `@Async("searchIndexExecutor")` method. Without `@EnableAsync` it
runs synchronously on the startup thread, so `ApplicationReadyEvent` is only published once the reindex
is done. To run it in the background, enable async processing and provide an executor with exactly
that bean name. With `@EnableAsync` active, Spring needs this bean to resolve the qualifier:

```java
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableAsync
public class SearchAsyncConfig {

    @Bean(name = "searchIndexExecutor")
    ThreadPoolTaskExecutor searchIndexExecutor() {
        final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setThreadNamePrefix("search-index-");
        return executor;
    }
}
```

### Check readiness

`SearchReadinessState.isBootstrapping()` is `true` while the reindex is running. Search endpoints
should short-circuit, for example with `503`, until it returns `false`:

```java
if (readinessState.isBootstrapping()) {
    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Search index is being rebuilt");
}
```

In an [MCP tool](mcp.md), throw `McpUnavailableException` instead. The flag starts as `true` and is set
to `false` when the reindex finishes, and also when it is skipped because Meilisearch was unreachable.

### Keep the index up to date

The library only reindexes at startup. Push changes yourself, for example from a listener on the
[lifecycle events](../core/data-layer.md) of your data services:

```java
final String index = properties.resolveIndex("books");
client.addDocuments(index, List.of(Map.of("id", book.getId().toString(), "title", book.getTitle())));
client.deleteDocument(index, deletedId.toString());
```

Both methods return the Meilisearch task UID; Meilisearch processes the write asynchronously. Use
`client.waitForTask(taskUid, Duration.ofSeconds(5))` if you need to wait for the result, which returns
a `TaskOutcome` of `SUCCEEDED`, `FAILED` or `TIMED_OUT`.

### Search and highlight

`MeilisearchClient.multiSearch` posts the given body to `/multi-search` and returns the raw response as
a Jackson 3 `tools.jackson.databind.JsonNode`. You build the query yourself.

`Highlighter.safeHighlight` makes Meilisearch's `_formatted` output safe to render as HTML: it escapes
`&`, `<`, `>`, `"` and `'` in the whole string and only then turns the markers `Highlighter.PRE_MARK`
(U+E000) and `Highlighter.POST_MARK` (U+E001) into `<em>` and `</em>`. It only works if your query asks
Meilisearch to use these markers as highlight tags; the library does not set them for you.

```java
import com.openelements.spring.base.services.search.Highlighter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

final JsonNode response = client.multiSearch(Map.of("queries", List.of(Map.of(
        "indexUid", properties.resolveIndex("books"),
        "q", query,
        "limit", 20,
        "attributesToHighlight", List.of("title"),
        "highlightPreTag", Highlighter.PRE_MARK,
        "highlightPostTag", Highlighter.POST_MARK))));

final List<String> titles = new ArrayList<>();
for (final JsonNode hit : response.path("results").path(0).path("hits")) {
    titles.add(Highlighter.safeHighlight(hit.path("_formatted").path("title").asString("")));
}
```

The resulting strings contain only escaped user text plus `<em>` tags, so a frontend can insert them as
HTML. `safeHighlight(null)` returns an empty string.

## Errors and caveats

- **`MeilisearchException`** (unchecked) is thrown by `MeilisearchClient` for any HTTP error status
  except `404`. The message contains the status, the URL and the response body.
- **`404` is not an error.** The response body is parsed as usual, so for example `deleteDocument` on a
  missing index returns a task UID of `0` instead of throwing.
- **Network errors** propagate as Spring's `RestClientException` (for example
  `ResourceAccessException`). Only `isHealthy()` catches them and returns `false`.
- **Timeouts:** `request-timeout` is bound but not passed to the `RestClient`, so the HTTP client's
  default timeouts apply. `waitForTask` polls with a backoff from 25 ms up to 250 ms until the given
  timeout.
- **No retries.** If Meilisearch is unreachable at startup, the settings and reindex steps are skipped
  and are not retried; the index stays as it was until the next restart. Startup also does not wait for
  Meilisearch to become healthy.
- **Settings are replaced.** The index-settings step writes all three attribute lists every time; an
  empty list clears that setting in Meilisearch.
- **Primary key changes are not applied.** The primary key in `IndexSettings` is only used when the
  index is created; for an existing index the "index already exists" error is ignored.
