# Data Layer

`spring-services-core` ships a small set of base types for JPA-backed domain objects: an entity
superclass with a UUID key and timestamps, a repository base interface, and a template data service
that maps entities to DTOs, runs inside a transaction and publishes lifecycle events. The library's
own features (tags, comments, webhooks, users, ...) are built on the same types.

All types live in `com.openelements.spring.base.data` and `com.openelements.spring.base.events`.
For multi-tenant data, use the tenant-aware variants described in
[Multi-tenancy](../modules/tenant.md).

## Quick start

This walkthrough stores books. You need five pieces: a table, an entity, a repository, a DTO and a
service.

### 1. Write the entity

Extend `AbstractEntity` and add your own fields. The id and timestamps are inherited:

```java
@Entity
@Table(name = "books")
public class BookEntity extends AbstractEntity {

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "author", nullable = false)
    private String author;

    @ElementCollection
    @CollectionTable(name = "book_keywords", joinColumns = @JoinColumn(name = "book_id"))
    @Column(name = "keyword")
    private Set<String> keywords = new HashSet<>();

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public Set<String> getKeywords() { return keywords; }
}
```

### 2. Write the repository

Extend `EntityRepository` instead of `JpaRepository`. Derived queries work as usual:

```java
public interface BookRepository extends EntityRepository<BookEntity> {

    Optional<BookEntity> findByTitle(String title);
}
```

### 3. Write the DTO

The DTO is what your service accepts and returns, and what lifecycle events carry. A record is the
best choice, because records get a correct `equals` for free (see [Caveats](#caveats)):

```java
public record BookDto(UUID id, String title, String author, Set<String> keywords)
        implements WithId {

    @NameSupplier // (1)!
    public String displayName() {
        return title + " (" + author + ")";
    }
}
```

1. Optional. The audit log uses this method to label entries, for example
    `Effective Java (Joshua Bloch)`. Without it, entries are labelled `UNKNOWN`.

### 4. Write the service

Extend `AbstractDbBackedDataService` and implement four methods that translate between entity and
DTO:

```java
@Service
public class BookDataService extends AbstractDbBackedDataService<BookEntity, BookDto> {

    private final BookRepository repository;

    public BookDataService(BookRepository repository, ApplicationEventPublisher eventPublisher) {
        super(eventPublisher);
        this.repository = repository;
    }

    @Override
    protected BookEntity createDetachedEntity() {
        return new BookEntity();
    }

    @Override
    protected void updateEntity(BookEntity entity, BookDto data) {
        entity.setTitle(data.title());
        entity.setAuthor(data.author());
        entity.getKeywords().clear(); // (1)!
        entity.getKeywords().addAll(data.keywords());
    }

    @Override
    protected BookDto toData(BookEntity entity) {
        return new BookDto(
                entity.getId(),
                entity.getTitle(),
                entity.getAuthor(),
                Set.copyOf(entity.getKeywords())); // (2)!
    }

    @Override
    protected BookRepository getRepository() { // (3)!
        return repository;
    }
}
```

1. Update the collection Hibernate already manages rather than replacing it with a new one, so
    Hibernate doesn't have to rewrite every row of `book_keywords`.
1. **Always copy collections into the DTO.** A DTO that shares the entity's collection breaks
    update events; see [Caveats](#caveats).
1. You may narrow the return type to your own repository interface.

That's it, your entity and repository are picked up by Spring Boot's normal scanning of your
application package. If you declare `@EntityScan` yourself, see
[Database](database.md#entity-and-repository-scanning).

| Method you implement     | Responsibility                                                                                          |
| ------------------------ | ------------------------------------------------------------------------------------------------------- |
| `createDetachedEntity()` | Return a new, unsaved entity, usually `new BookEntity()`.                                               |
| `updateEntity(E, D)`     | Copy the DTO's fields onto the entity. Don't touch the id or the timestamps.                            |
| `toData(E)`              | Build a DTO from an entity. The DTO must not share mutable state (collections, arrays) with the entity. |
| `getRepository()`        | Return the repository.                                                                                  |

## Using the service

```java
// Insert: a null id creates a new row
BookDto created = books.save(new BookDto(null, "Effective Java", "Joshua Bloch", Set.of("java")));

// Read
BookDto loaded = books.findById(created.id()).orElseThrow();
Page<BookDto> page = books.findAll(PageRequest.of(0, 20, Sort.by("title")));

// Update: an existing id updates that row
books.save(new BookDto(created.id(), "Effective Java, 3rd ed.", "Joshua Bloch", Set.of("java")));

// Delete
books.delete(created.id());
```

| Method                            | Behavior                                                                                                                                            |
| --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| `save(D)`                         | **Insert or update.** A `null` id inserts a new row; any other id loads that row and updates it. Returns the saved DTO, including the generated id. |
| `findById(UUID)`                  | Returns the DTO, or an empty `Optional` if the id is unknown.                                                                                       |
| `findById(String)`                | Same, for an id given as text. A malformed UUID throws `IllegalArgumentException`.                                                                  |
| `findByIdOrThrow(UUID)`           | Returns the DTO or throws `IllegalArgumentException` if the id is unknown.                                                                          |
| `findAll(Pageable)`               | One page of DTOs, sorted as requested.                                                                                                              |
| `getAll()`                        | **Every** row. Use only for tables that stay small.                                                                                                 |
| `existsById(UUID)`                | Checks whether a row exists, without loading it.                                                                                                    |
| `delete(UUID)` / `delete(String)` | Loads the row, then deletes it.                                                                                                                     |
| `delete(D)`                       | Deletes the row with the DTO's id.                                                                                                                  |

`save` with an unknown id, `findByIdOrThrow` and every `delete` variant throw
`IllegalArgumentException` when the row doesn't exist.

Every public method runs in a transaction. If a transaction is already open, the method joins it.

### What `save` does, step by step

Knowing the order helps when you add hooks or listeners:

=== "Insert (id is null)"

    1. `preSave(data)`
    1. `createDetachedEntity()`, then `updateEntity(entity, data)`
    1. The entity is saved; the database assigns the id and timestamps.
    1. `toData(entity)` builds the returned DTO.
    1. `postInsert(saved)` publishes `OnObjectCreate`.

=== "Update (id is set)"

    1. `preSave(data)`
    1. The entity is loaded. If it doesn't exist: `IllegalArgumentException`.
    1. `toData(entity)` captures the **previous** state.
    1. `updateEntity(entity, data)`, then the entity is saved.
    1. `toData(entity)` builds the **current** state.
    1. `postUpdate(previous, current)` publishes `OnObjectUpdate`, unless the two are equal.

=== "Delete"

    1. `preDelete(data)`
    1. The entity is loaded. If it doesn't exist: `IllegalArgumentException`.
    1. The entity is deleted.
    1. `postDelete(data)` publishes `OnObjectDelete`.

### Returning 404 from a REST controller

`IllegalArgumentException` is not mapped to an HTTP status, so a request for an unknown id ends as
`500 internal-error` by default. Check for the row in your controller and throw a
[problem](problem-details.md) instead:

```java
@GetMapping("/api/books/{id}")
public BookDto get(@PathVariable UUID id) {
    return books.findById(id)
            .orElseThrow(() -> new ProblemException(StandardProblemType.NOT_FOUND, "No book " + id));
}
```

## Hooks

Override these protected methods to add validation or side effects:

| Hook                                | Called                                                       | Default behavior                                              |
| ----------------------------------- | ------------------------------------------------------------ | ------------------------------------------------------------- |
| `preSave(D data)`                   | Before every insert or update, with the DTO passed to `save` | Nothing                                                       |
| `postInsert(D data)`                | After an insert, with the saved DTO                          | Publishes `OnObjectCreate`                                    |
| `postUpdate(D previous, D current)` | After an update                                              | Publishes `OnObjectUpdate`, unless `previous.equals(current)` |
| `preDelete(D data)`                 | Before a delete                                              | Nothing                                                       |
| `postDelete(D data)`                | After a delete                                               | Publishes `OnObjectDelete`                                    |

For example, to reject invalid data before it is written:

```java
@Override
protected void preSave(BookDto data) {
    if (data.title() == null || data.title().isBlank()) {
        throw new ProblemException(StandardProblemType.BAD_REQUEST, "A book needs a title");
    }
}
```

Throwing from `preSave` or `preDelete` stops the operation and rolls back the transaction.
[Tags](tags.md) use `preDelete` this way to let other features veto a deletion.

!!! warning "Call `super` in the `post` hooks"

    The default `postInsert`, `postUpdate` and `postDelete` publish the lifecycle events. If you
    override one without calling `super`, that event is no longer published, and the audit log and
    webhooks silently stop seeing those changes.

### Turning events off

A service that must not publish lifecycle events passes `false` as the second constructor argument:

```java
public BookDataService(BookRepository repository, ApplicationEventPublisher eventPublisher) {
  super(eventPublisher, false);
  this.repository = repository;
}
```

The library's own audit-log service does this, so writing an audit entry doesn't create another
audit entry.

## Lifecycle events

Every successful write through `AbstractDbBackedDataService` publishes a Spring application event.
All three events extend `GenericDataEvent<T extends WithId>`:

| Event               | Published after                  | Carries                                         |
| ------------------- | -------------------------------- | ----------------------------------------------- |
| `OnObjectCreate<T>` | an insert                        | the saved DTO                                   |
| `OnObjectUpdate<T>` | an update that changed something | the DTO after the update, and the DTO before it |
| `OnObjectDelete<T>` | a delete                         | the DTO of the deleted row                      |

| Method                             | Returns                                    |
| ---------------------------------- | ------------------------------------------ |
| `getData()`                        | The DTO (same as `getSource()`)            |
| `getType()`                        | The DTO class, for example `BookDto.class` |
| `entityId()`                       | The id of the object                       |
| `OnObjectUpdate.getPrevious()`     | `Optional` with the DTO before the update  |
| `OnObjectUpdate.isPreviousKnown()` | Whether the previous state is available    |

### Listening for changes

A listener declared for one DTO type is only called for that type, so `OnObjectCreate<BookDto>`
never receives a tag or a comment:

```java
@Component
public class BookListener {

    private static final Logger log = LoggerFactory.getLogger(BookListener.class);

    @EventListener
    public void onCreated(OnObjectCreate<BookDto> event) {
        log.info("New book {}", event.getData().title());
    }

    @EventListener
    public void onUpdated(OnObjectUpdate<BookDto> event) {
        event.getPrevious()
                .filter(previous -> !previous.title().equals(event.getData().title()))
                .ifPresent(previous ->
                        log.info("Renamed {} -> {}", previous.title(), event.getData().title()));
    }
}
```

To react to every change, whatever the type, listen for `GenericDataEvent<?>` and check `getType()`.

Events contain no diff and no information about who made the change. Compare the fields you care
about yourself, and use `UserService` or `AuthService` if you need the current user.

### Listeners and transactions

Events are published **synchronously, inside the service's transaction**. Pick the listener type
based on what should happen if something goes wrong:

| Listener                                            | Runs                           | If the listener throws         | Use for                                                                       |
| --------------------------------------------------- | ------------------------------ | ------------------------------ | ----------------------------------------------------------------------------- |
| `@EventListener`                                    | Immediately, before the commit | The whole write is rolled back | Work that must succeed together with the write, such as related database rows |
| `@TransactionalEventListener(phase = AFTER_COMMIT)` | Only after a successful commit | The write stays committed      | Side effects outside the database: email, search indexes, other systems       |

```java
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void onBookDeleted(OnObjectDelete<BookDto> event) {
    searchClient.remove(event.entityId());
}
```

### Publishing events yourself

If your code changes data outside a data service, for example when syncing from an external system,
you can publish the events yourself so listeners still see the change:

```java
eventPublisher.publishEvent(new OnObjectUpdate<>(previous, current)); // previous state known
eventPublisher.publishEvent(new OnObjectUpdate<>(current));           // previous state unknown
```

With the one-argument constructor, `isPreviousKnown()` returns `false`. That means "unknown", not
"unchanged". The two-argument constructor rejects a `previous` with a different class or id.

Publish inside a transaction. [Webhooks](webhooks.md) wait for the commit, so they ignore events that are
published without one.

## Building blocks reference

| Type                                | Purpose                                                                                                                                                                     |
| ----------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `WithId`                            | Anything identified by a `UUID id()`. A `null` id means "not saved yet". DTOs implement it. Helpers `toIdSet`, `toIdList` and `toIdStream` collect the ids of a collection. |
| `DbEntity`                          | `WithId` plus `Serializable` for JPA entities, with `getId()` / `setId(UUID)`.                                                                                              |
| `AbstractEntity`                    | `@MappedSuperclass` implementing `DbEntity`, with the generated UUID id and the timestamps.                                                                                 |
| `EntityRepository<E>`               | Base repository (`JpaRepository<E, UUID>`). Adds `findAllByIds(Iterable<UUID>)`, which returns a `Stream`, and `findByIdOrThrow(UUID)`.                                     |
| `DataService<D>`                    | DTO-only CRUD contract: `save`, `getAll`, `findById`, `findByIdOrThrow`, `delete`.                                                                                          |
| `DbBackedDataService<E, D>`         | `DataService` plus `Page<D> findAll(Pageable)`.                                                                                                                             |
| `AbstractDbBackedDataService<E, D>` | Template implementation of the above. Extend this.                                                                                                                          |
| `NameSupplier`                      | Marks a public, no-argument DTO method returning `String` as the display name for the [audit log](audit-log.md).                                                            |
| `GenericReference`                  | `referenceId()` and `referenceType()`, for DTOs that point at an object of any type.                                                                                        |

### `AbstractEntity` columns

| Column       | Java type | Behavior                                         |
| ------------ | --------- | ------------------------------------------------ |
| `id`         | `UUID`    | Generated by Hibernate on insert; never updated. |
| `created_at` | `Instant` | Set once on insert.                              |
| `updated_at` | `Instant` | Refreshed on every update.                       |

All three must exist in your table as `NOT NULL`.

Two entities are equal when they have the same class and the same id. Unsaved entities all have a
`null` id, so they are equal to each other: don't put unsaved entities in a `Set` or use them as map
keys.

## Image utilities

The package `com.openelements.spring.base.data.image` helps with entities that store one image as
bytes plus a content type, such as a profile picture or a book cover.

```java
@PostMapping(path = "/api/books/{id}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
public void uploadCover(@PathVariable UUID id, @RequestParam MultipartFile file) throws IOException {
    ImageData jpeg = ImageData.of(file).asJpeg(1024, 1024);
    covers.store(id, jpeg);
}

@GetMapping("/api/books/{id}/cover")
public ResponseEntity<byte[]> cover(@PathVariable UUID id) {
    return covers.load(id).toHttpResponse(); // 200 OK with the right Content-Type
}
```

| Type                    | Purpose                                                                                                                                                                                                                                                                                   |
| ----------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ImageType`             | Supported formats: `PNG`, `JPEG`, `WEBP`, `HEIC`, `HEIF`, `SVG`. `fromContentType(String)` accepts exactly `image/png`, `image/jpeg`, `image/webp`, `image/heic`, `image/heif` and `image/svg+xml`.                                                                                       |
| `ImageData`             | Record of `byte[] data` and `ImageType imageType`. Rejects empty data and data over `ImageData.MAX_IMAGE_SIZE` (20 MiB). Create it with `of(byte[], String)` or `of(MultipartFile)`. `toHttpResponse()` builds a `200 OK` response; `asJpeg()` and `asJpeg(maxWidth, maxHeight)` convert. |
| `EntityWithImage`       | Interface for an entity with `getRawImageData()` / `getContentType()` and their setters. Default methods `imageData()` and `setImageData(ImageData)` convert to and from `ImageData`.                                                                                                     |
| `util.ImageUtilities`   | Static `toJpeg(...)` methods behind `asJpeg`.                                                                                                                                                                                                                                             |
| `util.HeicSupportCheck` | `verifyHeicSupport()` tells you whether this JVM can decode HEIC/HEIF.                                                                                                                                                                                                                    |

### What conversion does

`asJpeg(maxWidth, maxHeight)` scales the image down to fit inside the box, keeping its proportions.
It never scales up. What else happens depends on the input format:

| Input                      | Re-encoded                 | EXIF orientation applied | Transparency         | Metadata |
| -------------------------- | -------------------------- | ------------------------ | -------------------- | -------- |
| PNG                        | Yes                        | No (PNG rarely has it)   | Flattened onto white | Dropped  |
| WebP, HEIC, HEIF           | Yes                        | Yes                      | Flattened onto white | Dropped  |
| JPEG, already small enough | **No: returned unchanged** | No                       | n/a                  | **Kept** |
| JPEG, larger than the box  | Yes                        | **No**                   | n/a                  | Dropped  |
| SVG                        | Not supported: `400`       |                          |                      |          |

!!! warning "JPEG uploads may keep location data or end up sideways"

    JPEG input that needs no scaling, and any JPEG passed to `asJpeg()` without a size, is returned
    **byte for byte**, including EXIF metadata such as the GPS position where a phone photo was
    taken. And because the EXIF orientation of JPEG input is not applied, a portrait phone photo
    that gets scaled down can come out rotated. If users upload photos, strip or re-encode JPEGs
    yourself before storing or publishing them.

### Errors and format support

- **Unsupported content type** (including `image/jpg`, or a missing content type):
    `IllegalArgumentException` or `NullPointerException` from `ImageData.of(...)`. Neither is mapped
    to `400` for you, so check the content type in your controller first.
- **Image that can't be decoded**, and **SVG** passed to `asJpeg`: `ResponseStatusException` with
    status `400`.
- **Empty file or file over 20 MiB:** `IllegalArgumentException`.

!!! info "WebP and HEIC need an extra plugin"

    Java itself can decode PNG and JPEG, but not WebP or HEIC/HEIF. Without a plugin, `asJpeg` answers those
    uploads with `400`. The dependencies to add are listed in the
    [0.16 upgrade guide](../releases/upgrade-to-0.16.md).

Also set Spring's upload limit to match the 20 MiB cap of `ImageData`:

=== "application.properties"

    ```properties
    spring.servlet.multipart.max-file-size=20MB
    spring.servlet.multipart.max-request-size=20MB
    ```

=== "application.yaml"

    ```yaml
    spring:
        servlet:
            multipart:
                max-file-size: 20MB
                max-request-size: 20MB
    ```

## Caveats

**DTOs must be snapshots**: During an update, `toData` captures the previous state *before* `updateEntity` changes the
entity. If the DTO holds the entity's own collection, the "previous" DTO changes together with the entity, both DTOs compare equal, and **no update event is published**, so there is no audit entry and no webhook. Always copy collections with `List.copyOf(...)` or `Set.copyOf(...)`.

**Updates that change nothing publish no event**: If the previous and current DTOs are `equal`, `OnObjectUpdate` is skipped. A DTO class that doesn't implement `equals` (that is, not a record and no override) is never equal to another
instance, so every update publishes an event, even one that changed nothing.

**`delete(D)` publishes the DTO you pass in**: `OnObjectDelete` carries the exact DTO given to `delete(D)`, not one freshly loaded from the database. If you pass a partly filled DTO, listeners see partial data. `delete(UUID)` loads the
full DTO first, so prefer it when listeners need the complete state.

**Unknown ids end as `500`**: Missing rows are reported with `IllegalArgumentException`, which becomes `500 internal-error` in
a REST response. Map it yourself; see [Returning 404](#returning-404-from-a-rest-controller).

**`getAll()` loads everything**: Use `findAll(Pageable)` for any table that can grow.
