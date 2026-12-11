# DB backup

`spring-services-dbbackup` is a Java client for the
[db-backup-service](https://github.com/OpenElementsLabs/db-backup-service) sidecar, which runs next to
your application and makes PostgreSQL dumps on a schedule. `DbBackupClient` wraps the sidecar's REST
API so your application can trigger backups, check job status, list backups and stream downloads, for
example from an admin page.

## Installation

Add the module next to `spring-services-core`. The version is managed by the BOM (see
[Installation](../getting-started/installation.md)):

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-dbbackup</artifactId>
</dependency>
```

The module adds no third-party dependency. It talks to the sidecar over Spring's `RestClient`, which
`spring-services-core` already provides. If you depend on `spring-services-all`, the module is already
included.

## Activation

The auto-configuration `DbBackupAutoConfiguration` is registered when the module is on the classpath
and imports `DbBackupConfig`. `DbBackupConfig` is guarded by
`@ConditionalOnProperty(prefix = "openelements.db-backup", name = "enabled", havingValue = "true")`:

- **Not enabled (default):** no `DbBackupClient` bean exists, and no connection settings are needed.
  Code that injects `DbBackupClient` will fail to start, so guard such beans with the same condition or
  use `ObjectProvider`.
- **Enabled:** `openelements.db-backup.base-url` is required. A missing or blank value fails startup
  with a validation error; there is no `localhost` fallback.

The API token is not checked at startup. Without it, the application starts and the unauthenticated
calls (`isHealthy()`, `getInfo()`) work, but every authenticated call throws `DbBackupException`.

## Configuration

| Property                                | Default | Description                                                                                         |
|-----------------------------------------|---------|-----------------------------------------------------------------------------------------------------|
| `openelements.db-backup.enabled`        | `false` | Turns the feature on.                                                                               |
| `openelements.db-backup.base-url`       | none    | Root URL of the sidecar (scheme, host, port; no path). Required when enabled.                       |
| `openelements.db-backup.api-token`      | none    | Bearer token matching the sidecar's `API_TOKEN`. Required for all `/api/v1/backups` calls.          |
| `openelements.db-backup.request-timeout`| `30s`   | Bound, but currently not applied to the HTTP client (see [Caveats](#errors-and-caveats)).           |

```properties
openelements.db-backup.enabled=true
openelements.db-backup.base-url=http://db-backup:8081
openelements.db-backup.api-token=${DB_BACKUP_API_TOKEN}
```

The API token is a secret. Supply it through an environment variable or your secret manager and never
commit it. See [Configuration](../getting-started/configuration.md) for how properties are supplied in
general.

Note the prefix: this module uses `openelements.db-backup`, not `open-elements.…` like the Slack and
email modules.

## Usage

Inject `DbBackupClient`. Its methods map one-to-one to sidecar endpoints:

| Method                        | Endpoint                                    | Auth   | Returns                                         |
|-------------------------------|---------------------------------------------|--------|-------------------------------------------------|
| `isHealthy()`                 | `GET /health`                               | none   | `true` on `2xx`, `false` otherwise; never throws |
| `getInfo()`                   | `GET /info`                                 | none   | `BackupServiceInfo` (see known issue below)      |
| `triggerBackup()`             | `POST /api/v1/backups`                      | Bearer | `BackupTriggerResult`                           |
| `getJob(jobId)`               | `GET /api/v1/backups/jobs/{jobId}`          | Bearer | `Optional<BackupJob>`, empty on `404`           |
| `listBackups()`               | `GET /api/v1/backups`                       | Bearer | `List<BackupMetadata>`, newest first            |
| `getLatestBackup()`           | `GET /api/v1/backups/latest`                | Bearer | `Optional<BackupMetadata>`, empty on `404`      |
| `downloadBackup(id)`          | `GET /api/v1/backups/{id}/download`         | Bearer | `BackupDownload`                                |
| `downloadLatestBackup()`      | `GET /api/v1/backups/latest/download`       | Bearer | `BackupDownload`                                |

### Trigger a backup and follow the job

The sidecar runs at most one backup at a time. If one is already running, `triggerBackup()` does not
fail: it returns the running job with `alreadyRunning() == true`.

```java
import com.openelements.spring.base.services.dbbackup.BackupJob;
import com.openelements.spring.base.services.dbbackup.BackupJobStatus;
import com.openelements.spring.base.services.dbbackup.BackupTriggerResult;
import java.util.Optional;

final BackupTriggerResult result = client.triggerBackup();
final String jobId = result.job().jobId();
if (result.alreadyRunning()) {
    // An earlier backup is still in flight; jobId refers to that job.
}

// Later, for example when the UI polls:
final Optional<BackupJob> job = client.getJob(jobId);
if (job.isPresent() && job.get().status() == BackupJobStatus.SUCCEEDED) {
    final String backupId = job.get().backupId();
}
```

A `BackupJob` moves through `QUEUED`, `RUNNING`, then `SUCCEEDED` or `FAILED`. `startedAt`,
`finishedAt`, `durationMs`, `errorMessage` and `backupId` stay `null` until the corresponding step has
happened. `triggeredBy` is `BackupTrigger.API` or `BackupTrigger.SCHEDULER`.

### List backups

`BackupMetadata` carries `id`, `createdAt`, `sizeBytes`, `sha256`, `pgVersion`, `durationMs` and
`triggeredBy`.

```java
import com.openelements.spring.base.services.dbbackup.BackupMetadata;

for (final BackupMetadata backup : client.listBackups()) {
    System.out.printf("%s %s %d bytes%n", backup.id(), backup.createdAt(), backup.sizeBytes());
}
```

### Stream a download

The download methods return a `BackupDownload` that holds the HTTP connection open. Always close it,
ideally with try-with-resources. `stream()` is the gzipped SQL dump, `sizeBytes()` the advertised
content length or `-1` if unknown.

```java
import com.openelements.spring.base.services.dbbackup.BackupDownload;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

try (BackupDownload download = client.downloadLatestBackup()) {
    Files.copy(download.stream(), Path.of("latest.sql.gz"));
}
```

To pass a download through a Spring MVC controller, copy `stream()` to the response output stream
inside the `try` block. Do not return the stream from the method without closing the download.

### Service info

`getInfo()` returns `BackupServiceInfo` with `version`, `pgDumpVersion`, `retention().days()`,
`backupInterval().iso8601()` / `.seconds()` and `backup().lastSuccessfulBackupAgeSeconds()`.

!!! warning "Known issue"
    `getInfo()` currently reads the sidecar's Spring Boot Actuator `/info` endpoint, whose shape does
    not match `BackupServiceInfo`. Against the real sidecar most fields come back `null`, including the
    nested `retention`, `backupInterval` and `backup` records, so calls like `info.retention().days()`
    throw a `NullPointerException`. Null-check every field before use. In addition,
    `lastSuccessfulBackupAgeSeconds` is a primitive `long`, so "no successful backup yet" cannot be told
    apart from `0`. To find the latest backup reliably, use `getLatestBackup()`. See
    [issue #23](https://github.com/OpenElementsLabs/spring-services/issues/23).

## Errors and caveats

All failures are reported as `DbBackupException` (unchecked), except `isHealthy()`, which returns
`false` instead of throwing.

| Situation                                              | Behaviour                                                              |
|--------------------------------------------------------|------------------------------------------------------------------------|
| `api-token` missing or blank on an authenticated call  | `DbBackupException`, thrown before any request is sent                 |
| Sidecar answers `401`                                  | `DbBackupException` ("Sidecar rejected the API token")                 |
| `getJob` / `getLatestBackup` get `404`                 | `Optional.empty()`                                                     |
| Download gets `404`                                    | `DbBackupException` ("Backup not found: …")                            |
| `getInfo` gets a non-`2xx` status                      | `DbBackupException`                                                    |
| Any other unexpected status                            | `DbBackupException` with the endpoint and HTTP status in the message   |
| `jobId` or `id` is `null`                              | `NullPointerException`                                                 |

Further points to keep in mind:

- **Timeouts:** `request-timeout` is bound but not passed to the `RestClient`, so the HTTP client's
  default timeouts apply. Long downloads are not cut off by the library.
- **No retries.** Each method issues exactly one request.
- **Network errors** (connection refused, DNS) are not wrapped: they surface as Spring's
  `RestClientException`, except in `isHealthy()`.
- The client is a plain wrapper. Exposing backups through your own API is your responsibility; protect
  such endpoints with an admin-level guard, since a dump contains the whole database.
