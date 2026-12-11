# Comments

`CommentService` stores free-text comments and records the authenticated user who wrote each one.
A comment is a standalone row with text and an author; linking comments to your domain objects is
up to your application.

## What is stored

Table `oe_spring_services.comments` (see [Database](database.md)):

| Column | Type | Notes |
| --- | --- | --- |
| `id`, `created_at`, `updated_at` | | From `AbstractEntity`, see [Data layer](data-layer.md#abstractentity). |
| `text` | text | Required. |
| `author_id` | UUID | Required. Foreign key `fk_comments_author` to `oe_spring_services.users(id)`. |

The DTO is `CommentDto(UUID id, String text, UserDto author, Instant createdAt, Instant updatedAt)`.
`CommentCreateDto(String text)` is a request DTO with `@NotBlank` on `text`, for use in your own
controllers.

## Usage

`CommentService` extends `AbstractDbBackedDataService<CommentEntity, CommentDto>` and offers the
standard methods from [Data layer](data-layer.md#using-the-service).

```java
@RestController
@RequestMapping("/api/books/{bookId}/comments")
public class BookCommentController {

  private final CommentService comments;
  private final BookCommentLinks links;

  public BookCommentController(CommentService comments, BookCommentLinks links) {
    this.comments = comments;
    this.links = links;
  }

  @PostMapping
  public CommentDto add(@PathVariable UUID bookId, @Valid @RequestBody CommentCreateDto request) {
    CommentDto created = comments.save(new CommentDto(null, request.text(), null, null, null));
    links.link(bookId, created.id());
    return created;
  }
}
```

(`BookCommentLinks` stands for your own code that stores which comments belong to which book.)

On insert, only `text` is taken from the DTO. The author is set to the current user, and `id`,
`createdAt` and `updatedAt` are generated, so pass `null` for them. On update, only `text` is
changed; the author never changes.

The author is resolved through `UserService.getCurrentUserEntity()`, which also provisions the local
user row on a user's first request. See [Users](users.md).

## Events

The standard `OnObjectCreate<CommentDto>`, `OnObjectUpdate<CommentDto>` and
`OnObjectDelete<CommentDto>` [lifecycle events](data-layer.md#lifecycle-events) are published, so
comment changes show up in the [audit log](audit-log.md) and in [webhooks](webhooks.md).

## Caveats

- **Creating a comment requires a JWT-authenticated request.** Without a JWT bound to the current
  thread (API-key requests, scheduled jobs, startup code), `save` of a new comment throws
  `IllegalStateException`. An inactive user cannot create comments either.
- **No ownership checks.** `save` and `delete` do not check that the caller is the author. Enforce
  that in your controller if users may only edit their own comments.
- **No parent reference.** The table has no column pointing at the commented object. Keep that
  mapping in your own schema, for example in a join table with a foreign key to
  `oe_spring_services.comments(id)`, and delete the mapping when you delete the comment.
- The library ships no REST endpoint for comments.
