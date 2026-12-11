# Audit Log

The audit log writes one row for every create, update and delete performed through an
`AbstractDbBackedDataService`, including your own data services. Each row records what changed,
which object it was, and which user did it. It is active as soon as `spring-services-core` is on the
classpath.

## How it works

`AuditLogEventListener` listens to the [lifecycle events](data-layer.md#lifecycle-events)
`OnObjectCreate`, `OnObjectUpdate` and `OnObjectDelete` and writes one entry per event:

| Event | `action` |
| --- | --- |
| `OnObjectCreate` | `INSERT` |
| `OnObjectUpdate` | `UPDATE` |
| `OnObjectDelete` | `DELETE` |

For each entry it records:

- **`entityType`** — the simple class name of the DTO, for example `BookDto`.
- **`entityId`** — the id of the changed object.
- **`name`** — a display name taken from the DTO method annotated with `@NameSupplier`, or
  `UNKNOWN` if there is none.
- **`user`** — the acting user (see below).
- **`createdAt`** — the time of the action.

To get readable names, annotate one no-argument method returning `String` on your DTO:

```java
public record BookDto(UUID id, String title, String author) implements WithId {

  @NameSupplier
  public String displayName() {
    return title + " (" + author + ")";
  }
}
```

The method is called on every event, so keep it free of side effects. A `null` return value, a
wrong signature or a missing annotation all result in `UNKNOWN`. Declare at most one such method per
DTO; with several, which one is used is undefined.

### Acting user

The listener runs synchronously on the thread that performed the write, so it sees the current
security context:

- A JWT-authenticated request is attributed to the local user row with the JWT's `sub`.
- Everything else is attributed to the **System User** (`SystemUser.ID`, the nil UUID
  `00000000-0000-0000-0000-000000000000`): API-key requests, scheduled jobs, startup code, and JWT
  requests whose user has no local row yet or has a blank `sub` or name.

The System User row is created at startup if it is missing. See [Users](users.md).

### Transactions

Each entry is written in its own transaction (`REQUIRES_NEW`):

- If your business transaction rolls back after the event, the audit row **stays**. The log
  records attempted writes as well as committed ones.
- If writing the audit row fails, the error is logged at `WARN` and your transaction continues.

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `audit.retention-days` | `1460` | Days an entry is kept. Must not be negative. |

`AuditCleanupJob` deletes all entries older than the retention window every day at 02:00 UTC.
`AuditConfig` enables Spring scheduling (`@EnableScheduling`) for this.

## Reading the log

`AuditLogDataService` provides queries; all ordered newest first unless noted:

| Method | Returns |
| --- | --- |
| `findByEntityType(String entityType, Pageable)` | `Page<AuditLogDto>` for one DTO type. |
| `findByUser(UUID userId, Pageable)` | `Page<AuditLogDto>` for one user. Pass `SystemUser.ID` for unauthenticated actions. |
| `findByEntityTypeAndUser(String, UUID, Pageable)` | Both filters combined. |
| `findLatest(int limit)` | The `limit` newest entries. `limit` must be positive. |
| `findLatestByEntityType(String, int limit)` | The `limit` newest entries for one type. |
| `findByDay(LocalDate day)` | All entries of one calendar day, oldest first. Day boundaries use the JVM's default time zone. |
| `findAllEntityTypes()` | Distinct `entityType` values that have at least one entry. |
| `findAll(Pageable)` | All entries, paged. |

```java
@GetMapping("/api/admin/audit")
public Page<AuditLogDto> audit(@RequestParam String type, Pageable pageable) {
  return auditLogDataService.findByEntityType(type, pageable);
}
```

`AuditLogDto` is a record `(UUID id, String entityType, UUID entityId, String name, AuditAction
action, UserDto user, Instant createdAt)`.

## What is stored

Table `oe_spring_services.audit_log` (see [Database](database.md)):

| Column | Type | Notes |
| --- | --- | --- |
| `id`, `created_at`, `updated_at` | | From `AbstractEntity`. `created_at` is the action timestamp. |
| `entity_type` | string(255) | Simple class name of the DTO. |
| `entity_id` | UUID | |
| `entity_name` | string | Value of the `@NameSupplier` method at the time of the action. |
| `action` | string(20) | `INSERT`, `UPDATE` or `DELETE`. |
| `user_id` | UUID | Foreign key to `oe_spring_services.users(id)`. |

## Caveats

- **Only data services are audited.** Writes that bypass `AbstractDbBackedDataService` (direct
  repository calls, native SQL, [settings](settings.md)) produce no entry. Neither do updates that
  changed nothing, or services constructed with `publishEvents = false`.
- **No field-level diff.** The log records that an object changed, not what changed. If you need
  that, listen to `OnObjectUpdate` yourself and compare `getPrevious()` with `getData()`.
- **`entityType` is the simple class name.** Two DTOs with the same simple name in different
  packages share one `entityType`.
- **Personal data.** `entity_name` keeps the display name as it was at the time of the action, also
  after the object is changed or deleted, until the retention job removes the row. Keep that in
  mind when choosing what `@NameSupplier` returns.
- The library ships no REST endpoint for the audit log. If you add one, restrict it to
  administrators (see [Security](security.md)).
