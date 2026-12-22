# Audit Log

The audit log records **who created, changed or deleted what, and when**. It writes one entry for
every write made through a [data service](data-layer.md), your own included, without any code on your
side.

## Quick start

### 1. Give your DTOs a readable name

Every data service you write is audited automatically. To make entries readable, mark one method of
your DTO with `@NameSupplier`:

```java
public record BookDto(UUID id, String title, String author) implements WithId {

    @NameSupplier
    public String displayName() {
        return title + " (" + author + ")";
    }
}
```

Without it, the entry is still written, but its name is `UNKNOWN`.

### 2. Show the log to administrators

Inject `AuditLogDataService` into a controller and restrict it to administrators:

```java
@RestController
@RequestMapping("/api/admin/audit")
@RequiresAppAdmin
public class AuditController {

    private final AuditLogDataService auditLog;

    public AuditController(AuditLogDataService auditLog) {
        this.auditLog = auditLog;
    }

    @GetMapping
    public Page<AuditLogDto> list(
            @RequestParam(required = false) String type,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) { // (1)!
        return type == null
                ? auditLog.findAll(pageable)
                : auditLog.findByEntityType(type, pageable);
    }

    @GetMapping("/types")
    public List<String> types() {
        return auditLog.findAllEntityTypes(); // for a filter drop-down
    }
}
```

1. `findAll` doesn't sort by itself. This makes "newest first" the default.

An entry looks like this:

```json
{
  "id": "c4e8a2f1-9b3d-4e7a-8c1f-2d5b6a7e9f01",
  "entityType": "BookDto",
  "entityId": "6f1c2a9e-4b7d-4e0a-9c3f-2d8b5a1e7f40",
  "name": "Effective Java (Joshua Bloch)",
  "action": "UPDATE",
  "user": {
    "id": "3f2a9c1e-7b4d-4c8a-9e21-5d6f0a1b2c3d",
    "name": "Jane Doe",
    "email": "jane@example.com",
    "avatarUrl": null,
    "createdAt": "2026-11-02T08:14:00Z",
    "updatedAt": "2026-12-20T10:15:30Z"
  },
  "createdAt": "2026-12-20T10:15:31Z"
}
```

## How it works

### What creates an entry

`AuditLogEventListener` listens for the [lifecycle events](data-layer.md#lifecycle-events) that data
services publish, and writes one entry per event:

| Event            | `action` |
| ---------------- | -------- |
| `OnObjectCreate` | `INSERT` |
| `OnObjectUpdate` | `UPDATE` |
| `OnObjectDelete` | `DELETE` |

Each entry records:

| Field        | Content                                                      |
| ------------ | ------------------------------------------------------------ |
| `entityType` | The simple class name of the DTO, for example `BookDto`      |
| `entityId`   | The id of the object that changed                            |
| `name`       | The result of the DTO's `@NameSupplier` method, or `UNKNOWN` |
| `user`       | The user who made the change (see below)                     |
| `createdAt`  | When it happened                                             |

Because entries come from events, anything that changes data **without** a data service isn't
audited. See [Caveats](#caveats).

### The `@NameSupplier` method

The method must be public, take no arguments and return `String`. It's called on every event, so keep
it fast and free of side effects. If it's missing, returns `null` or throws, the name is `UNKNOWN`.
Mark only one method per DTO; with several, which one is used is undefined.

Keep names under 255 characters, the size of the column. A longer name makes the audit write fail,
and that entry is lost (the failure is only logged).

### Who made the change

The listener runs on the same thread as the write, so it knows the current caller:

| Caller                                       | Recorded user                                                |
| -------------------------------------------- | ------------------------------------------------------------ |
| JWT request                                  | The caller's local user row, found by the token's `sub`      |
| API-key request, scheduled job, startup code | The **system user** (`00000000-0000-0000-0000-000000000000`) |
| JWT request without a local user row yet     | The system user                                              |
| JWT whose `sub` or `name` is blank           | The system user                                              |

A user's local row is created the first time your code calls `UserService` for them (see
[Users](users.md)). If a user's very first request writes data without ever calling `UserService`,
that one entry is attributed to the system user.

### Transactions

Each entry is written in **its own transaction**, separate from the change it describes:

- **If your change is rolled back after the event, the entry stays.** The log therefore records
    attempted changes as well as committed ones.
- **If writing the entry fails, your change goes ahead.** The error is logged at `WARN`.

While the entry is written, the thread briefly holds a second database connection. Keep that in mind
when sizing the connection pool for write-heavy workloads.

### What the library itself audits

| Feature                    | Audited                                               | Name in the entry |
| -------------------------- | ----------------------------------------------------- | ----------------- |
| [Tags](tags.md)            | Yes (`TagDto`)                                        | `UNKNOWN`         |
| [Comments](comments.md)    | Yes (`CommentDto`)                                    | `UNKNOWN`         |
| [Webhooks](webhooks.md)    | Yes (`WebhookDto`)                                    | `UNKNOWN`         |
| [Users](users.md)          | No: rows are created and refreshed without events     |                   |
| [API keys](api-keys.md)    | No: not a data service                                |                   |
| [Settings](settings.md)    | No: not a data service                                |                   |
| [SCIM](../modules/scim.md) | Yes (`ScimUser`), attributed to the SCIM service user | The `userName`    |

### Clean-up

`AuditCleanupJob` runs every day at 02:00 UTC and deletes entries older than `audit.retention-days`.
The library turns on Spring's scheduling for this (`@EnableScheduling`), which also activates any
`@Scheduled` methods in your application.

## Configuration

| Property               | Default          | Description                                                                                                                                              |
| ---------------------- | ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `audit.retention-days` | `1460` (4 years) | How many days entries are kept. Must not be negative; a negative value stops the application from starting. `0` deletes every entry at each nightly run. |

!!! note "No `openelements.` prefix"

    Unlike most of the library's properties, this one is `audit.retention-days`, without the
    `openelements.` prefix.

## API reference

### `AuditLogDataService`

All queries return the newest entries first, unless noted otherwise.

| Method                                                              | Returns                                                                                                   |
| ------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| `findAll(Pageable)`                                                 | One page of all entries, **sorted only as the `Pageable` says**                                           |
| `findByEntityType(String entityType, Pageable)`                     | One page of entries for one DTO type, for example `"BookDto"`                                             |
| `findByUser(UUID userId, Pageable)`                                 | One page of entries for one user. Pass `SystemUser.ID` for changes without a signed-in user.              |
| `findByEntityTypeAndUser(String entityType, UUID userId, Pageable)` | Both filters combined                                                                                     |
| `findLatest(int limit)`                                             | The `limit` newest entries. `limit` must be at least 1.                                                   |
| `findLatestByEntityType(String entityType, int limit)`              | The `limit` newest entries for one type                                                                   |
| `findByDay(LocalDate day)`                                          | All entries of one calendar day, **oldest first**. The day boundaries use the server's default time zone. |
| `findAllEntityTypes()`                                              | Every `entityType` that has at least one entry                                                            |

There's no query by object. To show the history of one book, filter by type and compare `entityId`,
or query the table directly.

### `AuditLogDto`

| Component    | Type                                          |
| ------------ | --------------------------------------------- |
| `id`         | `UUID`                                        |
| `entityType` | `String`                                      |
| `entityId`   | `UUID`                                        |
| `name`       | `String`                                      |
| `action`     | `AuditAction`: `INSERT`, `UPDATE` or `DELETE` |
| `user`       | `UserDto`                                     |
| `createdAt`  | `Instant`                                     |

### Table `oe_spring_services.audit_log`

See [Database](database.md) for the full SQL, including recommended indexes.

| Column                           | Type                       | Notes                                                                     |
| -------------------------------- | -------------------------- | ------------------------------------------------------------------------- |
| `id`, `created_at`, `updated_at` |                            | From `AbstractEntity`. `created_at` is when the change happened.          |
| `entity_type`                    | text, up to 255 characters | Simple class name of the DTO                                              |
| `entity_id`                      | UUID                       | Id of the changed object. Not a foreign key, so entries survive deletion. |
| `entity_name`                    | text, up to 255 characters | Name at the time of the change                                            |
| `action`                         | text, up to 20 characters  | `INSERT`, `UPDATE` or `DELETE`                                            |
| `user_id`                        | UUID                       | Foreign key to `oe_spring_services.users (id)`                            |

## Caveats

**Only data services are audited**: Writes that don't go through a data service produce no entry: repository calls, native SQL,
settings, users and API keys. Neither do updates that changed nothing, or services created with
`publishEvents = false`. If you change data another way, [publish the event
yourself](data-layer.md#publishing-events-yourself).

**Entries record that something changed, not what**: There is no field-by-field diff. If you need one, listen for `OnObjectUpdate` and compare `getPrevious()` with `getData()` yourself.

**Rolled-back changes still leave an entry**: Because entries are written in their own transaction, the log can show an `INSERT` for an
object that never existed. Treat entries as "this was attempted by this user" rather than proof
that the change is in the database.

**`entityType` is only the simple class name**: Two DTOs with the same simple name in different packages share one `entityType`. Give your DTOs distinct names.

**Names can contain personal data**: `entity_name` keeps the name as it was at the time of the change, even after the object is
renamed or deleted, until the clean-up job removes the entry. Choose what `@NameSupplier`
returns with that in mind, and set `audit.retention-days` to what your data-protection rules
allow.

**The log is only as protected as your endpoints**: The library ships no endpoint for the audit log. If you add one, restrict it to administrators, as the example above does: entries reveal who did what.
