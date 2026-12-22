# Comments

Comments are free-text notes written by your users. The library stores each comment together with
its **author**, the signed-in user who wrote it, so you can show "Jane Doe, 3 hours ago" next to it.
**You decide what can be commented on** (a book, an order, a ticket) and store that link in your own
tables.

## Quick start

The `comments` table has no column for what a comment belongs to, so you link comments to your
objects in your own table. The steps below use books as the example; replace them with any entity of
yours.

### 1. Map the comments on your entity

```java
@Entity
@Table(name = "books")
public class BookEntity extends AbstractEntity {

    // ... title, author, other stuff ...

    @OneToMany
    @JoinTable(
            name = "book_comments",
            joinColumns = @JoinColumn(name = "book_id"),
            inverseJoinColumns = @JoinColumn(name = "comment_id"))
    @OrderBy("createdAt")
    private Set<CommentEntity> comments = new LinkedHashSet<>();

    public Set<CommentEntity> getComments() { return comments; }
}
```

### 2. Add, list and delete comments in one service

Creating the comment and linking it to the book must happen in **one transaction**. Otherwise a
failure in between leaves a comment that belongs to nothing.

```java
@Service
@Transactional // (1)!
public class BookCommentService {

    private final BookRepository books;
    private final CommentService comments;
    private final CommentRepository commentRepository;
    private final UserService userService;

    public BookCommentService(BookRepository books, CommentService comments,
                              CommentRepository commentRepository, UserService userService) {
        this.books = books;
        this.comments = comments;
        this.commentRepository = commentRepository;
        this.userService = userService;
    }

    public CommentDto add(UUID bookId, String text) {
        BookEntity book = book(bookId);
        CommentDto created = comments.save(new CommentDto(null, text, null, null, null));
        book.getComments().add(commentRepository.getReferenceById(created.id()));
        return created;
    }

    @Transactional(readOnly = true)
    public List<CommentDto> list(UUID bookId) {
        return book(bookId).getComments().stream()
                .map(c -> new CommentDto(c.getId(), c.getText(), UserDto.fromEntity(c.getAuthor()),
                        c.getCreatedAt(), c.getUpdatedAt()))
                .toList();
    }

    public void delete(UUID bookId, UUID commentId) {
        BookEntity book = book(bookId);
        CommentEntity comment = book.getComments().stream()
                .filter(c -> c.getId().equals(commentId))
                .findFirst()
                .orElseThrow(() -> new ProblemException(StandardProblemType.NOT_FOUND,
                        "No comment " + commentId + " on book " + bookId)); // (2)!

        UUID me = userService.getCurrentUserEntity().getId();
        if (!comment.getAuthor().getId().equals(me)) { // (3)!
            throw new ProblemException(StandardProblemType.FORBIDDEN,
                    "You can only delete your own comments");
        }

        book.getComments().remove(comment);
        comments.delete(commentId); // (4)!
    }

    private BookEntity book(UUID bookId) {
        return books.findById(bookId)
                .orElseThrow(() -> new ProblemException(StandardProblemType.NOT_FOUND,
                        "No book " + bookId));
    }
}
```

1. Every public method runs in one transaction, so `CommentService.save` and the link to the book
    commit together, or not at all.
1. Checking that the comment belongs to *this* book stops callers from deleting any comment by
    guessing its id under another book's URL.
1. `CommentService` doesn't check who the caller is. This is where "users may only delete their own
    comments" is enforced. Adapt the rule to your application, for example to let moderators delete
    any comment.
1. Delete through `CommentService`, not the repository, so `OnObjectDelete` is published and the
    deletion shows up in the audit log.

### 3. Expose it over REST

The controller stays thin. Use the library's `CommentCreateDto` as the request body; it checks that
`text` isn't blank:

```java
@RestController
@RequestMapping("/api/books/{bookId}/comments")
public class BookCommentController {

    private final BookCommentService bookComments;

    public BookCommentController(BookCommentService bookComments) {
        this.bookComments = bookComments;
    }

    @GetMapping
    public List<CommentDto> list(@PathVariable UUID bookId) {
        return bookComments.list(bookId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CommentDto add(@PathVariable UUID bookId, @Valid @RequestBody CommentCreateDto request) {
        return bookComments.add(bookId, request.text());
    }

    @DeleteMapping("/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID bookId, @PathVariable UUID commentId) {
        bookComments.delete(bookId, commentId);
    }
}
```

```json
[
  {
    "id": "8d1e4f2a-6c3b-4a9e-b7d5-0f2e1c3a4b5d",
    "text": "The chapter on generics is worth the price alone.",
    "author": {
      "id": "3f2a9c1e-7b4d-4c8a-9e21-5d6f0a1b2c3d",
      "name": "Jane Doe",
      "email": "jane@example.com",
      "avatarUrl": "https://idp.example.com/media/avatars/jane.png",
      "createdAt": "2026-11-02T08:14:00Z",
      "updatedAt": "2026-12-20T10:15:30Z"
    },
    "createdAt": "2026-12-20T09:02:11Z",
    "updatedAt": "2026-12-20T09:02:11Z"
  }
]
```

!!! note "The response includes the author's email address"

    `CommentDto` embeds the full `UserDto`, including `email`. If everyone who can read comments
    shouldn't see each other's email addresses, map the result to your own response record before
    returning it.

### 4. Delete comments with the commented object

Deleting a book removes its rows from `book_comments`, but **not the comments themselves**. Delete
them first, for example in your book data service:

```java
@Override
protected void preDelete(BookDto data) {
    repository.findByIdOrThrow(data.id()).getComments()
            .stream().map(CommentEntity::getId).toList()
            .forEach(commentService::delete);
}
```

## How it works

A comment is a `CommentDto`:

```java
record CommentDto(UUID id, String text, UserDto author, Instant createdAt, Instant updatedAt)
```

| Operation                                 | What `CommentService` does                                                                                                                        |
| ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Create** (`save` with `id == null`)     | Takes `text` from the DTO and sets the author to the current user. `author`, `createdAt` and `updatedAt` in your DTO are ignored, so pass `null`. |
| **Update** (`save` with an existing `id`) | Changes `text` only. The author never changes.                                                                                                    |
| **Read** (`findById`, `findAll`, ...)     | Returns the comment with its author as a `UserDto`.                                                                                               |
| **Delete** (`delete`)                     | Removes the comment.                                                                                                                              |

The author comes from `UserService.getCurrentUserEntity()`. A user's first comment therefore also
creates their local user row if it doesn't exist yet; see [Users](users.md).

You can also call `CommentService` directly, for example to add a note from your own code:

```java
CommentDto created = comments.save(new CommentDto(null, "Price updated", null, null, null));
comments.save(new CommentDto(created.id(), "Price updated to 39 EUR", null, null, null)); // text only
```

### Events

`CommentService` publishes the standard `OnObjectCreate<CommentDto>`, `OnObjectUpdate<CommentDto>` and
`OnObjectDelete<CommentDto>` [lifecycle events](data-layer.md#lifecycle-events).

## API reference

### Types

| Type                | Description                                                                                   |
| ------------------- | --------------------------------------------------------------------------------------------- |
| `CommentService`    | The data service. See [Data layer](data-layer.md#using-the-service) for its methods.          |
| `CommentDto`        | `id`, `text`, `author` (`UserDto`), `createdAt`, `updatedAt`                                  |
| `CommentCreateDto`  | Request body with a single `text` field, annotated `@NotBlank`. Use it in your controllers.   |
| `CommentEntity`     | The JPA entity: `getText()`, `getAuthor()` (`UserEntity`), plus the `AbstractEntity` getters. |
| `CommentRepository` | An [`EntityRepository`](data-layer.md#building-blocks-reference) with no extra methods.       |

### Table `oe_spring_services.comments`

See [Database](database.md) for the schema as a whole.

| Column                           | Type                  | Rules                                                                          |
| -------------------------------- | --------------------- | ------------------------------------------------------------------------------ |
| `id`, `created_at`, `updated_at` |                       | From `AbstractEntity`; see [Data layer](data-layer.md#abstractentity-columns). |
| `text`                           | text, no length limit | Required                                                                       |
| `author_id`                      | UUID                  | Required. Foreign key `fk_comments_author` to `oe_spring_services.users (id)`. |

## Caveats

**Creating a comment needs a signed-in user**: Without a JWT (API-key requests, scheduled jobs, startup code), creating a comment throws `IllegalStateException`. A deactivated user gets `AccessDeniedException`, which becomes a `403`.
Updating and deleting comments don't look up the current user.

**There are no ownership checks**: `save` and `delete` accept any comment id from any caller. Enforce who may edit or delete which
comment in your own code, as the example above does.

**Comments aren't linked to anything by the library**: Keep the link in your own table, and delete comments together with the object they belong to.

**There's no length limit**: `text` is unlimited in the database and `CommentCreateDto` only checks that it isn't blank. Add
your own request record with `@Size(max = ...)` if you want to cap comment length.
