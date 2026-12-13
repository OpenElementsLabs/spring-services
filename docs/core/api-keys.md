# API keys

API keys give machine clients (scripts, CI pipelines, partner systems) read-only access to the
endpoints under `/api/external/**`, without an identity provider. The library stores only a hash of
each key and offers `ApiKeyDataService` to create, list and delete keys.

## How it works

A client sends the key in the `X-API-Key` header:

```http
GET /api/external/books HTTP/1.1
X-API-Key: crm_Q3v9...
```

The header is evaluated only on the external API chain, which matches `/api/external/**` (see
[Security](security.md#how-it-works)). On that chain:

1. If the header is absent, the request continues unauthenticated and is rejected with `401`.
2. If the header is present, even if empty, the key is hashed with SHA-256 and looked up in the
   database.
    - Unknown key: `401` with `WWW-Authenticate: ApiKey realm="external"`; the request stops.
    - Known key: the request is authenticated with the single authority `ROLE_API_KEY`
      (`Roles.ROLE_API_KEY`), and the matching `ApiKeyEntity` becomes the principal.
3. The chain then allows only `GET`, `HEAD` and `OPTIONS`. Any other method is rejected with `403`,
   even with a valid key.

On every other path the `X-API-Key` header is ignored, and a JWT sent to `/api/external/**` is
ignored as well. A request authenticated by API key can therefore never reach a JWT endpoint, and
API keys can never write data through the external chain.

The optional [MCP](../modules/mcp.md) module also accepts the same API keys on `/mcp`, through a
separate filter chain with its own rules. Set `openelements.mcp.auth.api-key.enabled=false` to turn
that off.

### Key format and storage

- Format: the literal prefix `crm_` followed by 48 random alphanumeric characters
  (`A-Z`, `a-z`, `0-9`) from `SecureRandom`, 52 characters in total.
- Stored: the SHA-256 hex digest of the full key, a display prefix of the form
  `crm_AbCd...wXyZ` (first 8 and last 4 characters), the key name, the name of the creating user,
  and the creation timestamp. The rows live in the `api_keys` table of the library schema; see
  [Database](database.md).
- The raw key is returned exactly once, when it is created. It cannot be recovered afterwards; a
  lost key must be deleted and replaced.

## Configuration

There are no API-key-specific properties. The feature is active whenever `spring-services-core` is
on the classpath. The shape of the `401` and `403` responses follows
`openelements.problem-details.enabled`; see [Problem details](problem-details.md).

## Usage

### Exposing read-only endpoints

Place endpoints meant for API-key clients under `/api/external/`:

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

Inside such a handler, `AuthService.getUserInformation()` returns an empty `Optional`, and
`AuthService.getPrincipalObject()` returns the `ApiKeyEntity` that matched.

### Managing keys

The library ships no REST endpoints for key management. Inject
`com.openelements.spring.base.services.apikey.ApiKeyDataService` into your own controller:

| Method | Description |
| --- | --- |
| `ApiKeyCreatedDto create(ApiKeyCreateDto request)` | Generates and stores a new key. The result contains the raw key in `key()`. |
| `Page<ApiKeyDto> list(Pageable pageable)` | Lists keys. `ApiKeyDto` contains `id`, `name`, `keyPrefix`, `createdBy`, `createdAt`, never the key itself. |
| `void delete(UUID id)` | Deletes (revokes) a key. Throws `ResponseStatusException` with `404` if the id is unknown. |
| `Optional<ApiKeyEntity> authenticate(String rawKey)` | Hashes and looks up a raw key; used by the filter. Returns empty for `null`, blank or unknown keys. |

`ApiKeyCreateDto` has a single component, `name`, validated with `@NotBlank` and `@Size(max = 255)`.

```java
@RestController
@RequestMapping("/api/admin/api-keys")
@RequiresAppAdmin
public class ApiKeyAdminController {

    private final ApiKeyDataService apiKeyDataService;

    public ApiKeyAdminController(ApiKeyDataService apiKeyDataService) {
        this.apiKeyDataService = apiKeyDataService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiKeyCreatedDto create(@Valid @RequestBody ApiKeyCreateDto request) {
        return apiKeyDataService.create(request); // show key() to the user once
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

Revocation takes effect on the next request: each request looks the key up again.

!!! warning "Protect the management endpoints yourself"
    `ApiKeyDataService` performs no authorization checks. Anyone who can call your management
    controller can mint keys. Guard it with a role, for example `@RequiresAppAdmin`.

## Caveats

- **`create` requires a JWT caller.** It records the creator via `UserService.getCurrentUser()`, so
  it throws `IllegalStateException` when called without a JWT (from a scheduled job, at startup, or
  from an API-key request), and `AccessDeniedException` when the calling user is deactivated.
- **Keys are global.** A key is not bound to a user, a tenant, a role or a set of endpoints, and has
  no expiry. Every valid key can read everything under `/api/external/**`. Deactivating the user who
  created a key does not revoke it.
- **Keys are immutable.** There is no rename or rotate operation; create a new key and delete the
  old one.
- **No user identity.** Because a key is not linked to a user, any data change made during an
  API-key request is attributed to the system user in the [audit log](audit-log.md), and
  `UserService.getCurrentUser()` cannot be used.
