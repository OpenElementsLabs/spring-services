# Tags

Tags are small, named, color-coded labels with an optional description. The library stores them in
its own table and provides a CRUD service; attaching tags to your domain objects is up to your
application.

## What is stored

Table `oe_spring_services.tags` (see [Database](database.md)):

| Column | Type | Notes |
| --- | --- | --- |
| `id`, `created_at`, `updated_at` | | From `AbstractEntity`, see [Data layer](data-layer.md#abstractentity). |
| `name` | string | Required, unique (case-sensitive at the database level). |
| `description` | string | Optional. |
| `color` | string(7) | Required. Intended for a CSS hex code such as `#aabbcc`. |

The DTO is `TagDto(UUID id, String name, String description, String color)`.

## Usage

`TagDataService` extends `AbstractDbBackedDataService<TagEntity, TagDto>`, so it offers the standard
`save`, `findById`, `findAll(Pageable)`, `getAll` and `delete` methods described in
[Data layer](data-layer.md#using-the-service).

```java
@Service
public class LabelService {

  private final TagDataService tags;

  public LabelService(TagDataService tags) {
    this.tags = tags;
  }

  public TagDto createUrgentTag() {
    return tags.save(new TagDto(null, "urgent", "Needs attention today", "#d32f2f"));
  }
}
```

`TagRepository` adds lookups you can inject directly:

| Method | Behaviour |
| --- | --- |
| `findByNameIgnoreCase(String)` | Case-insensitive lookup by name. |
| `existsByNameIgnoreCase(String)` | Case-insensitive existence check. |
| `findAll(List<UUID>)` | Loads all given tags as an unmodifiable `Set<TagEntity>`; throws `IllegalArgumentException` if any id is unknown. Useful for validating tag ids sent by a client. |

### Referencing tags from your entities

A typical pattern is a many-to-many association from your entity to `TagEntity`:

```java
@ManyToMany
@JoinTable(
    name = "book_tags",
    joinColumns = @JoinColumn(name = "book_id"),
    inverseJoinColumns = @JoinColumn(name = "tag_id"))
private Set<TagEntity> tags = new HashSet<>();
```

The join table belongs to your schema. A foreign key from your table to
`oe_spring_services.tags(id)` is fine; the library never references your tables.

## Events

Besides the standard `OnObjectCreate<TagDto>`, `OnObjectUpdate<TagDto>` and `OnObjectDelete<TagDto>`
[lifecycle events](data-layer.md#lifecycle-events), `TagDataService` publishes a
`PreTagDeleteEvent` immediately before a tag is deleted, inside the delete transaction.
`getTag()` returns the tag in its current state.

A listener can:

- remove references to the tag from your own rows (for example clear the join table), or
- veto the deletion by throwing an exception. The transaction is rolled back and the tag stays.

```java
@Component
public class BookTagCleanup {

  private final BookRepository books;

  public BookTagCleanup(BookRepository books) {
    this.books = books;
  }

  @EventListener
  public void onTagDelete(PreTagDeleteEvent event) {
    UUID tagId = event.getTag().id();
    if (books.countByTagsId(tagId) > 100) {
      throw new IllegalStateException("Tag is still used by many books");
    }
    books.removeTagFromAll(tagId);
  }
}
```

(`countByTagsId` and `removeTagFromAll` stand for methods in your own repository.)

Use a plain `@EventListener` for this, not `@TransactionalEventListener`: the veto only works if the
listener runs synchronously before the row is deleted.

## Caveats

- The service does not validate input. A duplicate `name` fails with a database constraint
  violation on flush; `color` is not checked to be a hex code, but is limited to 7 characters and
  must not be `null`. Validate before calling `save`, for example with Bean Validation on your
  request DTO.
- The unique constraint is case-sensitive while the repository lookups are case-insensitive. Check
  `existsByNameIgnoreCase` before creating a tag if `Urgent` and `urgent` should be the same tag.
- The library ships no REST endpoint for tags.
