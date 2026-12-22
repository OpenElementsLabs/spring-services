# Users

Your identity provider (Keycloak, Authentik, Entra ID, ...) owns your users and their passwords. The
library keeps a **local copy of each user** in its own table, so your domain data can point at a
stable local id, for example "this comment was written by user `3f2a…`".

There is no registration step: a user's row is created the first time they call your application with
a JWT, and refreshed from the token on every later call.

## Quick start

### Get the current user

Inject `UserService` and ask it for the caller. This creates the user's row on first use:

```java
@RestController
public class MeController {

    private final UserService userService;

    public MeController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/api/me")
    public UserDto me() {
        return userService.getCurrentUser();
    }
}
```

```json
{
  "id": "3f2a9c1e-7b4d-4c8a-9e21-5d6f0a1b2c3d",
  "name": "Jane Doe",
  "email": "jane@example.com",
  "avatarUrl": "https://idp.example.com/media/avatars/jane.png",
  "createdAt": "2026-11-02T08:14:00Z",
  "updatedAt": "2026-12-20T10:15:30Z"
}
```

### Link your data to users

Reference the local user id from your own tables. The library never references your tables, but your
tables may reference `oe_spring_services.users`:

```java
@Entity
@Table(name = "books")
public class BookEntity extends AbstractEntity {

    @ManyToOne(optional = false)
    @JoinColumn(name = "owner_id")
    private UserEntity owner;

    // ...
}
```

In your [data service](data-layer.md#4-write-the-service), set the owner from
`getCurrentUserEntity()`, which returns the managed entity:

```java
@Override
protected void updateEntity(BookEntity entity, BookDto data) {
    if (entity.getOwner() == null) {
        entity.setOwner(userService.getCurrentUserEntity());
    }
    entity.setTitle(data.title());
}
```

!!! tip "Use `id`, not `sub`, in foreign keys"

    `id` is the local primary key and never changes. `sub` can be empty for users created ahead of
    time by [SCIM](../modules/scim.md), and it is specific to one identity provider.

## What your identity provider must send

The user row is built from claims in the access token. Configure your identity provider to include
them:

| Claim                | Required             | Used for                                                                                                    |
| -------------------- | -------------------- | ----------------------------------------------------------------------------------------------------------- |
| `sub`                | **Yes**              | Recognising the user (`sub` and `externalId`). A token without it is rejected with `IllegalStateException`. |
| `name`               | **Yes**              | Display name. The column can't be empty, so a token without `name` fails; see [Caveats](#caveats).          |
| `preferred_username` | Strongly recommended | `userName`. Without it, `email` is used, which can collide; see [Caveats](#caveats).                        |
| `email`              | Optional             | `email`, and the fallback for `userName`.                                                                   |
| `picture`            | Optional             | `avatarUrl`. A blank value is stored as empty.                                                              |

## How it works

### First login: finding or creating the row

When your code calls `getCurrentUserEntity()` or `getCurrentUser()` during a JWT request, the service
looks for the caller's row. It tries three lookups in order and stops at the first match:

1. **`sub` = the token's `sub`.** The normal case for anyone who has logged in before.
1. **`external_id` = the token's `sub`.** A row created ahead of time, for example by
    [SCIM](../modules/scim.md), for someone who has never logged in.
1. **`user_name` = the resolved user name** (`preferred_username`, else `email`, else `sub`). This
    covers identity providers that use different identifiers for login and for SCIM.

Then:

- **Row found:** the service checks that it really belongs to this caller (see
    [Caveats](#caveats)), checks that the user is active, then updates the row from the token.
- **No row found:** a new row is inserted with `active = true`.

### Every call: keeping the row up to date

| Fields                          | Behavior                                                                                                                                                     |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `name`, `email`, `avatarUrl`    | Overwritten whenever the token's value differs (`name`, `email`, `picture` claims). If `email` or `picture` disappears from the token, the field is cleared. |
| `sub`, `externalId`, `userName` | Filled in only while empty. Once set, later tokens never change them.                                                                                        |

The row is written only when something actually changed, so a normal request costs one lookup and no
write. The avatar URL is stored as given and points at the identity provider; the library never
downloads or proxies the image.

### Identifier fields

| Field        | Column        | Set from on first login                        | Notes                                                                                  |
| ------------ | ------------- | ---------------------------------------------- | -------------------------------------------------------------------------------------- |
| `id`         | `id`          | generated UUID                                 | Local primary key. Use it for foreign keys.                                            |
| `sub`        | `sub`         | `sub` claim                                    | Unique. Empty for rows created by SCIM until the user first logs in.                   |
| `externalId` | `external_id` | `sub` claim                                    | Unique. The user's id at the identity provider, used by SCIM and `PrincipalDirectory`. |
| `userName`   | `user_name`   | `preferred_username`, else `email`, else `sub` | Unique, never empty.                                                                   |

Other columns: `name` (required), `email`, `avatar_url` (up to 2048 characters), `active`, `deleted`,
`deleted_at`, `created_at`, `updated_at`. See [Database](database.md) for the schema.

## Deactivating users

`active` is the switch that locks a user out. When it is `false`, `getCurrentUserEntity()` and
`getCurrentUser()` throw `AccessDeniedException`, which reaches the client as a
`403` [problem](problem-details.md).

- The check runs **before** the row is updated from the token, so a deactivated row created by SCIM
    is never linked to a login.
- Reactivating a user takes effect on their next request. They don't need a new token.

The [SCIM module](../modules/scim.md) sets the flag when your identity provider deprovisions a user.
Without SCIM, change it through `UserRepository`:

```java
@Service
@Transactional
public class UserAdministration {

    private final UserRepository userRepository;

    public UserAdministration(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public void deactivate(String userName) {
        userRepository.findByUserName(userName).ifPresent(user -> {
            user.setActive(false);
            userRepository.save(user);
        });
    }
}
```

!!! warning "Deactivation only applies where `UserService` is called"

    The JWT filter chain doesn't check the database. A deactivated user whose token is still valid
    is rejected only by requests that call `getCurrentUserEntity()` or `getCurrentUser()`, either
    directly or through a library feature that does ([comments](comments.md) and
    [API key](api-keys.md) creation). Every other endpoint keeps serving that user until the token
    expires.

    To lock users out everywhere, call `getCurrentUserEntity()` early in every request that must
    respect deactivation, and also end the user's sessions in your identity provider.

## Many first logins at once

Front ends often send several requests in parallel right after login. When requests for a new user
arrive at the same moment, exactly one row is created: the unique index on `sub` lets one insert win,
and the other requests read the winner's row.

So that a lost race doesn't break the caller's transaction, the insert runs in its own transaction
(`REQUIRES_NEW`). While that happens, the thread holds **two** connections from the pool. If many
users log in for the first time at once, for example when you onboard a whole company, size the pool
for it:

```text
maximum-pool-size >= (peak simultaneous first logins × 2) + normal demand
```

=== "application.properties"

    ```properties
    spring.datasource.hikari.maximum-pool-size=30
    ```

=== "application.yaml"

    ```yaml
    spring:
        datasource:
            hikari:
                maximum-pool-size: 30
    ```

Returning users never need the second connection.

## System user

Some changes have no human behind them: API-key requests, scheduled jobs, startup code. The library
attributes these to a reserved **system user**, for example in the [audit log](audit-log.md).

The row is created when the application starts, only if it's missing. Several instances starting at
the same time is safe. The values are constants in `SystemUser`:

| Constant          | Value                                  |
| ----------------- | -------------------------------------- |
| `SystemUser.ID`   | `00000000-0000-0000-0000-000000000000` |
| `SystemUser.SUB`  | `system` (also used as the `userName`) |
| `SystemUser.NAME` | `System`                               |

!!! warning "Keep the subject `system` free"

    The system user occupies `sub = "system"`. A token with that subject is treated as the system
    user: the request runs as it, and the row's name and email are overwritten from the token.
    Make sure your identity provider never issues `system` as a real user's subject.

## API reference

### `UserService`

| Method                   | Returns      | Description                                                                                                             |
| ------------------------ | ------------ | ----------------------------------------------------------------------------------------------------------------------- |
| `getCurrentUserEntity()` | `UserEntity` | The caller's managed entity. Creates and updates the row and checks `active`. Use it to set relations on your entities. |
| `getCurrentUser()`       | `UserDto`    | The same user as a DTO: `id`, `name`, `email`, `avatarUrl`, `createdAt`, `updatedAt`. Good for a "who am I" endpoint.   |

Both methods:

- throw `IllegalStateException` if the request isn't authenticated with a JWT (API-key requests,
    scheduled jobs, startup code);
- throw `AccessDeniedException`, which becomes a `403`, if the user is deactivated;
- run in a transaction of their own if none is open, so calling them from a controller is fine.

`UserService` is a [data service](data-layer.md#using-the-service), so it also offers `findById`,
`getAll`, `findAll(Pageable)`, `existsById` and `delete`. **`save(...)` always throws
`IllegalStateException`**: user data comes from the identity provider and is not edited through this
service.

### `UserRepository`

| Method                     | Description                                                  |
| -------------------------- | ------------------------------------------------------------ |
| `findBySub(String)`        | Finds a user by the identity provider's subject.             |
| `findByExternalId(String)` | Finds a user by their identity-provider id, as SCIM sets it. |
| `findByUserName(String)`   | Finds a user by `userName`.                                  |

## `PrincipalDirectory` (preview)

`com.openelements.spring.base.services.apitoken.PrincipalDirectory` looks up a user's current
authorization state from an identifier stored in a token:

```java
Optional<PrincipalDirectory.ResolvedPrincipal> resolveUser(String subjectRef);
```

`ResolvedPrincipal` carries `subjectRef`, `active`, `roles`, `groups` and `displayName`. The built-in
implementation, `UserEntityPrincipalDirectory`, finds the user by `externalId` and returns the live
`active` flag and the display name. It returns inactive users too; the caller decides what to do with
them. `roles` and `groups` are always empty in this version.

!!! warning "Preview API"

    `PrincipalDirectory` is groundwork for a planned opaque-token feature. Nothing in the current
    release calls it, and the interface is expected to move to another package when that feature
    lands. The built-in implementation is always registered, so if you add your own
    `PrincipalDirectory` bean, mark it `@Primary` to have it injected by type.

## Caveats

**Every token must carry `name`**: The `name` column can't be empty and there is no fallback. A first login without a `name` claim
fails, and so does any later request whose token leaves it out. Both end as a `500`. Configure
your identity provider to always send `name`.

**Send `preferred_username`**: Without it, `userName` falls back to `email`. If two people share an email address (a team
mailbox, say), the second person's first login finds the first person's row through the
`userName` lookup. The service notices the different `sub` and throws `IllegalStateException`
instead of merging the two identities, so the second person can't log in.

**Creating and updating users publishes no events**: Rows are created and refreshed directly through the
repository, not through `save`. No `OnObjectCreate` or `OnObjectUpdate` is published, so new users and changed
names don't appear in the [audit log](audit-log.md) and don't trigger [webhooks](webhooks.md). The exception is
the [SCIM module](../modules/scim.md#audit-log), which writes its own audit entries.

**Don't `delete` users. Deactivate them**: `UserService.delete(...)` removes the row for good. That fails if other rows still reference the user (audit log entries, comments, your own tables), and if it succeeds, the user simply
gets a new row on their next login. Set `active = false` instead.

**Deleted users stay in the table**: SCIM deletion sets both `deleted` and `active = false`, so deleted users are rejected like
deactivated ones. The rows stay for referential integrity and are still returned by `getAll`
and `findAll`, as is the system user. Filter them out yourself when you list users.
