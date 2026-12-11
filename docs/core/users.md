# Users

The library does not manage credentials; your identity provider does. `UserService` keeps a local
database row (`UserEntity`) for every user who calls the application with a JWT, so your domain data
can reference a stable local id. The row is created on first use and refreshed from the token on
every call.

## How it works

### Just-in-time provisioning

There is no separate registration step. When your code calls `UserService.getCurrentUser()` or
`getCurrentUserEntity()` during a JWT-authenticated request, the service looks for a matching
`UserEntity` and creates one if none exists.

The lookup runs in this order and stops at the first hit:

1. `sub` column equals the JWT `sub` claim (the normal case for returning users).
2. `external_id` column equals the JWT `sub` claim (a row created ahead of time, for example by
   [SCIM](../modules/scim.md), that has never logged in).
3. `user_name` column equals the resolved user name (`preferred_username`, falling back to `email`,
   then `sub`). This covers identity providers that use different identifiers for OIDC and SCIM.

If no row matches, a new one is inserted with `active = true`.

### Claim synchronisation

On every call for an existing row:

- `name`, `email` and `avatarUrl` are overwritten whenever the JWT value differs from the stored one
  (`name`, `email`, `picture` claims). If `email` or `picture` disappears from the token, the
  column is cleared.
- `sub`, `externalId` and `userName` are only filled in when they are currently empty. Once set,
  later tokens never change them.

The row is written only when something changed. The avatar URL is stored as-is and points at the
identity provider; the library never downloads or proxies the image.

### Identifier fields

| Field | Column | Source on JIT login | Notes |
| --- | --- | --- | --- |
| `id` | `id` | generated UUID | Local primary key. Use it for foreign keys. |
| `sub` | `sub` | JWT `sub` | Unique. Null for rows pre-provisioned via SCIM that have not logged in yet. |
| `externalId` | `external_id` | JWT `sub` | Unique. The stable identifier on the identity-provider side, used by SCIM and `PrincipalDirectory`. |
| `userName` | `user_name` | `preferred_username`, else `email`, else `sub` | Unique, never null. |

Further columns: `name` (required), `email`, `avatarUrl`, `active`, `deleted`, `deletedAt`,
`createdAt`, `updatedAt`. The table is `users` in the library schema; see [Database](database.md).

## Usage

```java
@Service
public class CommentAuthorService {

    private final UserService userService;

    public CommentAuthorService(UserService userService) {
        this.userService = userService;
    }

    public UUID currentUserId() {
        return userService.getCurrentUserEntity().getId();
    }
}
```

| Method | Returns | Description |
| --- | --- | --- |
| `getCurrentUserEntity()` | `UserEntity` | Managed entity for the current caller. Provisions, synchronises and checks the active flag. Use it to set entity relations. |
| `getCurrentUser()` | `UserDto` | Same, mapped to `UserDto` (`id`, `name`, `email`, `avatarUrl`, `createdAt`, `updatedAt`). Suitable for a "who am I" endpoint. |

Both methods:

- throw `IllegalStateException` if the request is not JWT-authenticated (API-key requests, scheduled
  jobs, startup code);
- throw `AccessDeniedException` (HTTP `403`) if the user is deactivated;
- must run in a transaction; `UserService` is `@Transactional`, so calling it from a controller or
  another service is enough.

`UserService` extends the generic data service (see [Data layer](data-layer.md)) and therefore also
exposes `findById`, `getAll`, `findAll(Pageable)`, `existsById` and `delete`. `save(...)` always
throws `IllegalStateException`: user data is owned by the identity provider and is not edited
through this service.

## Deactivation

`UserEntity.active` is the deactivation flag. When it is `false`, `getCurrentUserEntity()` and
`getCurrentUser()` throw `AccessDeniedException`, which the security layer turns into a `403`
problem (see [Problem details](problem-details.md)). The check runs before claim synchronisation, so
a deactivated pre-provisioned row is never linked to a `sub`. Reactivating the user takes effect on
the next request; no token reissue is needed.

The [SCIM module](../modules/scim.md) sets the flag when the identity provider deprovisions a user.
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

!!! warning "Deactivation is enforced only where `UserService` is called"
    The JWT filter chain does not consult the database. A deactivated user with a still-valid token
    is rejected only by requests that call `getCurrentUserEntity()` or `getCurrentUser()`, directly
    or through library features that do (for example comments and API-key creation). Endpoints that
    never touch `UserService` keep serving that user until the token expires. Call
    `getCurrentUserEntity()` early in every request that must honour deactivation, or revoke the
    user's sessions in the identity provider as well.

## Concurrent first logins

Frontends often fire several requests in parallel right after login. When multiple requests for an
unknown user arrive at the same time, exactly one row is created: the unique index on `sub` lets
one insert win, and the others re-read the winner's row.

To keep the calling transaction usable after a lost race, the insert runs in its own
`REQUIRES_NEW` transaction. While that happens a thread holds **two** pooled connections. Size the
connection pool for bulk-onboarding peaks:

```text
maximum-pool-size >= peak concurrent first logins * 2 + steady-state demand
```

The library's own integration tests use `spring.datasource.hikari.maximum-pool-size=30`. Repeat
logins do not take the extra connection.

## System user

On startup the library makes sure a reserved user row exists (`SystemUser` constants in
`com.openelements.spring.base.services.user`):

| Constant | Value |
| --- | --- |
| `SystemUser.ID` | `00000000-0000-0000-0000-000000000000` |
| `SystemUser.SUB` | `system` (also used as `userName`) |
| `SystemUser.NAME` | `System` |

The [audit log](audit-log.md) attributes actions without a JWT user (API-key requests, scheduled
tasks, startup code) to this row. The row is created only if it is missing, and creation is safe
when several instances start at once.

Because the row occupies `sub = "system"`, an identity provider that issues a token with that
subject is resolved to the system user rather than to a new account. Make sure no real user has
this subject.

## `PrincipalDirectory`

`com.openelements.spring.base.services.apitoken.PrincipalDirectory` is an interface for looking up
the current authorization state of a user by an identifier stored in a token:

```java
Optional<PrincipalDirectory.ResolvedPrincipal> resolveUser(String subjectRef);
```

`ResolvedPrincipal` carries `subjectRef`, `active`, `roles`, `groups` and `displayName`. The default
implementation, `UserEntityPrincipalDirectory`, looks the user up by `externalId` and returns the
live `active` flag and the display name. It does not filter out inactive users; the caller decides.
`roles` and `groups` are always empty in this version.

!!! warning "Preview API"
    `PrincipalDirectory` is groundwork for a planned opaque-token feature. No component of the
    current release calls it, and the interface is expected to move to a different package when that
    feature lands. The default implementation is registered unconditionally, so a second
    `PrincipalDirectory` bean of your own needs `@Primary` to be injected by type.

## Caveats

- **The `name` claim is required.** The `name` column is mandatory, and the service copies the
  claim without a fallback. A token without a `name` claim fails on first login, and a later token
  that omits it fails the synchronisation. Configure your identity provider to always send `name`.
- **Assert `preferred_username`.** Without it, `userName` falls back to `email`. If two users share
  an email address, the second login matches the first user's row through the `userName` lookup;
  the service detects the differing `sub` and throws `IllegalStateException` instead of merging the
  identities.
- **Soft-deleted users.** SCIM deletion sets both `deleted` and `active = false`, so deleted users are
  rejected as deactivated users. The rows remain for referential integrity and are still returned
  by the generic `getAll` / `findAll` methods, as is the system user.
