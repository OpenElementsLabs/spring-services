# Tags

Tags are small, named, color-coded labels with an optional description, like `urgent` in red or
`customer` in blue. The library stores the tags themselves and gives you a service to manage them;
**you decide which of your objects can be tagged** and store those links in your own tables.

## Quick start

### Create and find tags

`TagDataService` is a standard data service, so it offers `save`, `findById`, `findAll(Pageable)`,
`getAll` and `delete` as described in [Data layer](data-layer.md#using-the-service):

```java
@Service
public class LabelService {

    private final TagDataService tags;
    private final TagRepository tagRepository;

    public LabelService(TagDataService tags, TagRepository tagRepository) {
        this.tags = tags;
        this.tagRepository = tagRepository;
    }

    public TagDto createUrgentTag() {
        return tags.save(new TagDto(null, "urgent", "Needs attention today", "#d32f2f"));
    }

    public Optional<TagEntity> findByName(String name) {
        return tagRepository.findByNameIgnoreCase(name);
    }
}
```

A tag is a `TagDto(UUID id, String name, String description, String color)`. Pass `null` as the id
to create a tag, and an existing id to update one.

### Expose tags over REST

The service checks nothing itself (see [Caveats](#caveats)), so validate the request and check for
duplicates in your controller:

```java
public record TagRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 255) String description,
        @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String color) {}
```

```java
@RestController
@RequestMapping("/api/tags")
public class TagController {

    private final TagDataService tags;
    private final TagRepository tagRepository;

    public TagController(TagDataService tags, TagRepository tagRepository) {
        this.tags = tags;
        this.tagRepository = tagRepository;
    }

    @GetMapping
    public Page<TagDto> list(Pageable pageable) {
        return tags.findAll(pageable);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TagDto create(@Valid @RequestBody TagRequest request) {
        if (tagRepository.existsByNameIgnoreCase(request.name())) { // (1)!
            throw new ProblemException(StandardProblemType.CONFLICT,
                    "A tag named '" + request.name() + "' already exists");
        }
        return tags.save(new TagDto(null, request.name(), request.description(), request.color()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        if (!tags.existsById(id)) {
            throw new ProblemException(StandardProblemType.NOT_FOUND, "No tag " + id);
        }
        tags.delete(id);
    }
}
```

1. Treats `Urgent` and `urgent` as the same tag and answers with `409 Conflict` instead of a
    database error. Two requests arriving at the same moment can still both pass this check; the
    unique constraint on `name` is the final safeguard.

## Tagging your own objects

The library never references your tables, but your tables may reference `oe_spring_services.tags`.
The usual approach is a many-to-many link from your entity to `TagEntity`. This example lets books be
tagged.

### 1. Map the association

```java
@Entity
@Table(name = "books")
public class BookEntity extends AbstractEntity {

    // ... title, author, other stuff ...

    @ManyToMany
    @JoinTable(
            name = "book_tags",
            joinColumns = @JoinColumn(name = "book_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<TagEntity> tags = new HashSet<>();

    public Set<TagEntity> getTags() { return tags; }
}
```

### 2. Carry tag ids in your DTO

Keep only the tag **ids** in your DTO, and resolve them in your data service:

```java
public record BookDto(UUID id, String title, String author, Set<UUID> tagIds) implements WithId {}
```

```java
@Override
protected void updateEntity(BookEntity entity, BookDto data) {
    entity.setTitle(data.title());
    entity.setAuthor(data.author());
    entity.getTags().clear();
    entity.getTags().addAll(tagRepository.findAll(List.copyOf(data.tagIds()))); // (1)!
}

@Override
protected BookDto toData(BookEntity entity) {
    return new BookDto(entity.getId(), entity.getTitle(), entity.getAuthor(),
            WithId.toIdSet(entity.getTags())); // (2)!
}
```

1. `TagRepository.findAll(List<UUID>)` throws if any id is unknown. When
    ids come from a client, check them first and answer with `400`, otherwise the request ends as
    `500`.
1. `WithId.toIdSet` collects the ids into a new, unmodifiable set, so the DTO stays a snapshot.

## Deleting tags that are in use

Just before a tag is deleted, `TagDataService` publishes a **`PreTagDeleteEvent`**. It runs inside the
delete transaction, and `getTag()` returns the tag being deleted. A listener for it can:

- **clean up** references to the tag in your own tables, or
- **veto** the deletion by throwing an exception. The transaction is rolled back and the tag stays.

```java
@Component
public class BookTagCleanup {

    private final BookRepository books;

    public BookTagCleanup(BookRepository books) {
        this.books = books;
    }

    @EventListener // (1)!
    public void onTagDelete(PreTagDeleteEvent event) {
        UUID tagId = event.getTag().id();
        if (books.countByTagsId(tagId) > 100) {
            throw new ProblemException(StandardProblemType.CONFLICT,
                    "Tag is still used by more than 100 books"); // (2)!
        }
        books.removeTagFromAll(tagId);
    }
}
```

1. Use a plain `@EventListener`, **not** `@TransactionalEventListener`. A veto only works if the
    listener runs right away, before the row is deleted.
1. A `ProblemException` reaches the client as `409 Conflict`. Any other exception also vetoes the
    deletion but ends as `500`.

The two repository methods belong in your own `BookRepository`:

```java
public interface BookRepository extends EntityRepository<BookEntity> {

    long countByTagsId(UUID tagId); // (1)!

    @Modifying
    @Query(value = "DELETE FROM book_tags WHERE tag_id = :tagId", nativeQuery = true)
    void removeTagFromAll(@Param("tagId") UUID tagId);
}
```

1. A derived query: Spring Data builds it from the method name.

!!! tip "No veto needed? Let the database clean up"

    If tags may always be deleted, add `ON DELETE CASCADE` to the `tag_id` foreign key and skip
    the listener: the database removes the links for you. The trade-off is that the affected books
    change without an `OnObjectUpdate` event, so the audit log and webhooks don't see it.

Besides `PreTagDeleteEvent`, tags publish the standard `OnObjectCreate<TagDto>`,
`OnObjectUpdate<TagDto>` and `OnObjectDelete<TagDto>`
[lifecycle events](data-layer.md#lifecycle-events), so creating, renaming and deleting tags appears in
the [audit log](audit-log.md) and triggers [webhooks](webhooks.md).

## API reference

### Table `oe_spring_services.tags`

See [Database](database.md) for the schema as a whole.

| Column                           | Type                       | Rules                                                                          |
| -------------------------------- | -------------------------- | ------------------------------------------------------------------------------ |
| `id`, `created_at`, `updated_at` |                            | From `AbstractEntity`; see [Data layer](data-layer.md#abstractentity-columns). |
| `name`                           | text, up to 255 characters | Required, unique                                                               |
| `description`                    | text, up to 255 characters | Optional                                                                       |
| `color`                          | text, up to 7 characters   | Required. Meant for a CSS hex color such as `#aabbcc`.                         |

### `TagRepository`

Inject it directly for these extra lookups:

| Method                           | Behavior                                                                                                            |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| `findByNameIgnoreCase(String)`   | Finds a tag by name, ignoring case.                                                                                 |
| `existsByNameIgnoreCase(String)` | Checks whether a tag with this name exists, ignoring case.                                                          |
| `findAll(List<UUID>)`            | Loads the given tags as an unmodifiable `Set<TagEntity>`. Throws if any id is unknown. Duplicate ids are collapsed. |

`findAll(List<UUID>)` looks the tags up one by one, which is fine for the handful of tags on one
object but not for hundreds of ids.

### `PreTagDeleteEvent`

| Method     | Returns                                     |
| ---------- | ------------------------------------------- |
| `getTag()` | The `TagDto` of the tag about to be deleted |

## Caveats

**The service doesn't validate input**: `TagDataService` accepts any name, description and color.
A duplicate `name`, a missing value or a value that is too long only fails in the database, as a `DataIntegrityViolationException`
when the change is written. That reaches the client as `500`. Validate before calling `save`,
as shown in [Expose tags over REST](#expose-tags-over-rest).

**Names are unique by exact spelling, but lookups ignore case**: On PostgreSQL the unique constraint treats `Urgent` and `urgent` as different names, while
`findByNameIgnoreCase` and `existsByNameIgnoreCase` treat them as the same. Check
`existsByNameIgnoreCase` before creating a tag if they should count as one tag.

**The color isn't checked**: Anything up to 7 characters is accepted, so `red` and `#abc` are stored as given. Validate the
format yourself if your front end expects `#rrggbb`.

**Delete by id so the event has the full tag**: With `delete(TagDto)`, `PreTagDeleteEvent` and `OnObjectDelete` carry the DTO you passed in,
not the tag as stored. With `delete(UUID)`, the tag is loaded first, so listeners see its real
state.

**The event fires before the existence check**: `PreTagDeleteEvent` is published before the service checks that the tag exists. Deleting an unknown id still calls your listener, then fails with `IllegalArgumentException` and rolls back
whatever the listener did. Check `existsById` first, as the controller example does.
