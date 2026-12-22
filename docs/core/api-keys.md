# API keys

API keys let **machine clients** read data from your application without signing in through an
identity provider. Typical clients are scripts, CI pipelines, monitoring tools and partner systems.

!!! tip "When to use API keys, and when not to"

    Use an API key when a **system** needs to **read** data and a full OAuth2 client would be overkill.
    If the caller is a person, or needs to create, change or delete data, use a JWT from your
    identity provider instead. See [Security](security.md).

## Quick start

Three steps get an API-key client reading data:

1. **Expose a read-only endpoint** under `/api/external/`.
1. **Add an admin endpoint** that creates keys through `ApiKeyDataService`.
1. **Call the endpoint** with the key in the `X-API-Key` header.

### 1. Expose a read-only endpoint

Any controller mapped under `/api/external/` is protected by API keys automatically. You don't need
any security annotations:

```java
@RestController
@RequestMapping("/api/external/books")
public class ExternalBookController {

    private final BookDataService bookDataService;

    public ExternalBookController(BookDataService bookDataService) {
        this.bookDataService = bookDataService;
    }

    @GetMapping
    public List<BookDto> list() {
        return bookDataService.getAll();
    }
}
```

### 2. Create a key

The library ships **no REST endpoints** for managing keys, so you decide who can create them and
where. Inject `ApiKeyDataService` into your own controller and protect that controller with a role:

```java
@RestController
@RequestMapping("/api/admin/api-keys")
@RequiresAppAdmin // (1)!
public class ApiKeyAdminController {

    private final ApiKeyDataService apiKeyDataService;

    public ApiKeyAdminController(ApiKeyDataService apiKeyDataService) {
        this.apiKeyDataService = apiKeyDataService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiKeyCreatedDto create(@Valid @RequestBody ApiKeyCreateDto request) {
        return apiKeyDataService.create(request); // (2)!
    }

    @GetMapping
    public Page<ApiKeyDto> list(Pageable pageable) {
        return apiKeyDataService.list(pageable);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        apiKeyDataService.delete(id);
    }
}
```

1. `ApiKeyDataService` checks no permissions itself. Without this annotation, any signed-in user
    could create keys.
1. The response contains the raw key in `key()`. Show it to the user **once**. It can't be
    retrieved again.

Creating a key returns the raw key together with its metadata:

```http
POST /api/admin/api-keys HTTP/1.1
Authorization: Bearer eyJhbGciOi...
Content-Type: application/json

{ "name": "CI Pipeline" }
```

```json
{
  "id": "6f1c2a9e-4b7d-4e0a-9c3f-2d8b5a1e7f40",
  "name": "CI Pipeline",
  "keyPrefix": "crm_Q3v9...x7Lk",
  "key": "crm_Q3v9TbW2nKp8RzXc4MdF6hJs1LyAeG5uVq0oNiBt3HwZx7Lk",
  "createdBy": "Jane Doe",
  "createdAt": "2026-12-20T10:15:30Z"
}
```

!!! warning "Protect the management endpoints yourself"

    Anyone who can reach your management controller can create keys, and every key can read
    everything under `/api/external/**`. Always guard the controller with a role, for example
    `@RequiresAppAdmin`.

### 3. Call the API with the key

=== "curl"

    ```bash
    curl -H "X-API-Key: $API_KEY" https://app.example.com/api/external/books
    ```

=== "http"

    ```http
    GET /api/external/books HTTP/1.1
    Host: app.example.com
    X-API-Key: crm_Q3v9TbW2nKp8RzXc4MdF6hJs1LyAeG5uVq0oNiBt3HwZx7Lk
    ```

## How it works

The library sets up two separate security filter chains (see [Security](security.md#how-it-works)):

- The **external chain** handles `/api/external/**` and accepts **only** API keys.
- The **default chain** handles every other path and accepts **only** JWTs.

The two chains never mix. A JWT sent to `/api/external/**` is ignored, and so is an `X-API-Key`
header sent to any other path. This means a request authenticated by API key can never reach a JWT
endpoint, and API keys can never write data.

### Request flow on the external chain

1. **No `X-API-Key` header:** the request continues as anonymous and is rejected with `401`.
1. **Header present:** the key is looked up in the database by its SHA-256 hash.
    - **Unknown, empty or blank key:** `401` with `WWW-Authenticate: ApiKey realm="external"`. The
        request stops here.
    - **Known key:** the request is authenticated. The principal is the matching `ApiKeyEntity`,
        and its only authority is `ROLE_API_KEY` (constant `Roles.ROLE_API_KEY`).
1. **Method check:** only `GET`, `HEAD` and `OPTIONS` are allowed. Any other method is denied.

The result for each combination:

| Request                     | `GET` / `HEAD` / `OPTIONS` | `POST` / `PUT` / `PATCH` / `DELETE` |
| --------------------------- | -------------------------- | ----------------------------------- |
| No header                   | `401`                      | `401`                               |
| Unknown, empty or blank key | `401`                      | `401`                               |
| Valid key                   | Passed to your controller  | `403`                               |

The bodies of the `401` and `403` responses are [problem details](problem-details.md) by default.
Setting `openelements.problem-details.enabled=false` switches them back to the older format.

### Key format

A key looks like this:

```text
crm_Q3v9TbW2nKp8RzXc4MdF6hJs1LyAeG5uVq0oNiBt3HwZx7Lk
└┬─┘└──────────────────────┬─────────────────────┘
 │                48 random characters
fixed prefix      (A–Z, a–z, 0–9, from SecureRandom)
```

That's 52 characters in total. The fixed `crm_` prefix makes keys easy to spot in secret scanners
and logs.

### What is stored

The raw key is **never stored**. Each key is a row in the `api_keys` table of the library schema
(see [Database](database.md)):

| Column                     | Content                                                                                                     |
| -------------------------- | ----------------------------------------------------------------------------------------------------------- |
| `key_hash`                 | SHA-256 hex digest of the full key (unique)                                                                 |
| `key_prefix`               | Display prefix for recognising a key in lists: first 8 and last 4 characters, for example `crm_Q3v9...x7Lk` |
| `name`                     | The name given at creation, for example `CI Pipeline`                                                       |
| `created_by`               | Display name of the user who created the key, copied at creation time                                       |
| `created_at`, `updated_at` | Timestamps                                                                                                  |

The raw key exists only in the response to `create`. If a key is lost, delete it and create a new
one.

### Revocation

Every request looks its key up in the database again, with no caching. Deleting a key therefore
takes effect **on the very next request**.

## Configuration

API keys have no properties of their own. The feature is active whenever `spring-services-core` is
on the classpath.

Two related properties live elsewhere:

| Property                                | Effect                                                                                                                                                                                                                           |
| --------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `openelements.problem-details.enabled`  | Controls the format of the `401` and `403` responses. See [Problem details](problem-details.md).                                                                                                                                 |
| `openelements.mcp.auth.api-key.enabled` | When the [MCP](../modules/mcp.md) module is enabled, the same keys are also accepted on `/mcp`, through a separate filter chain with its own rules. Default `true`; set it to `false` to accept them on `/api/external/**` only. |

## API reference

### `ApiKeyDataService`

Package: `com.openelements.spring.base.services.apikey`

| Method                                               | Description                                                                                                                          |
| ---------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| `ApiKeyCreatedDto create(ApiKeyCreateDto request)`   | Generates and stores a new key. The raw key is in `key()` of the result. Requires a JWT caller (see [Caveats](#caveats)).            |
| `Page<ApiKeyDto> list(Pageable pageable)`            | Lists keys page by page. The result never contains the raw key.                                                                      |
| `void delete(UUID id)`                               | Deletes (revokes) a key. Throws `ResponseStatusException` with status `404` if the id doesn't exist.                                 |
| `Optional<ApiKeyEntity> authenticate(String rawKey)` | Looks up a raw key by its hash. Returns empty for `null`, blank or unknown keys. Used by the filter, so you rarely call it yourself. |

### DTOs

| Type               | Components                                                        |
| ------------------ | ----------------------------------------------------------------- |
| `ApiKeyCreateDto`  | `name`: required (`@NotBlank`), at most 255 characters            |
| `ApiKeyDto`        | `id`, `name`, `keyPrefix`, `createdBy`, `createdAt`               |
| `ApiKeyCreatedDto` | Same as `ApiKeyDto`, plus `key` (the raw key, returned only here) |

### Inside an API-key request

| Call                               | Returns                                                              |
| ---------------------------------- | -------------------------------------------------------------------- |
| `AuthService.getUserInformation()` | An empty `Optional`, because there is no user                        |
| `AuthService.getPrincipalObject()` | The `ApiKeyEntity` that matched                                      |
| `UserService.getCurrentUser()`     | Throws `IllegalStateException`. Don't call it on external endpoints. |

To find out which key made the request, for example to log it:

```java
if (authService.getPrincipalObject() instanceof ApiKeyEntity apiKey) {
    log.info("Request made with API key '{}' ({})", apiKey.getName(), apiKey.getKeyPrefix());
}
```

## Caveats

Read these before you hand out a key.

**Keys are global**: A key isn't bound to a user, tenant, role or set of endpoints, and it never expires. Every
valid key can read **everything** under `/api/external/**`. Put only data there that every key
holder may see.

**Keys outlive their creator**: Deactivating or deleting the user who created a key does **not** revoke it. Delete keys
explicitly when someone leaves.

**Keys can't be changed**: There is no rename or rotate operation. To rotate a key, create a new one, switch the client
over, then delete the old one.

**`create` needs a signed-in user**: `create` records the creator through `UserService.getCurrentUser()`. Called without a JWT
(from a scheduled job, at startup or from an API-key request), it throws
`IllegalStateException`. Called by a deactivated user, it throws `AccessDeniedException`.

**There is no user identity**: An API-key request has no user, so any change made during one is attributed to the system
user in the [audit log](audit-log.md).
