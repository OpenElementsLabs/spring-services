# DB backup

`spring-services-dbbackup` lets your application control database backups: start one, follow its
progress, list what exists and download a dump. The work itself is done by the
[db-backup-service](https://github.com/OpenElementsLabs/db-backup-service), a small container that runs
next to your application and backs up PostgreSQL. This module is the Java client for it.

!!! note "You may not need this module"

    The service creates backups on a schedule by itself. Add the module only if your **application**
    should trigger, show or download backups, for example on an admin page.

## Quick start

### 1. Run the backup service

Set it up as described in its
[README](https://github.com/OpenElementsLabs/db-backup-service#readme). You need two values from it: its
address and its `API_TOKEN`.

### 2. Add the module and connect it

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-dbbackup</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

=== "application.properties"

    ```properties
    openelements.db-backup.enabled=true
    openelements.db-backup.base-url=http://db-backup:8080
    openelements.db-backup.api-token=${DB_BACKUP_API_TOKEN}
    ```

=== "application.yaml"

    ```yaml
    openelements:
      db-backup:
         enabled: true
         base-url: http://db-backup:8080
         api-token: ${DB_BACKUP_API_TOKEN}
    ```

### 3. Let administrators manage backups

The module ships no REST endpoint. A backup contains your **whole database**, so restrict your
controller to administrators:

```java
@RestController
@RequestMapping("/api/admin/backups")
@RequiresAppAdmin
@ConditionalOnProperty("openelements.db-backup.enabled") // (1)!
public class BackupController {

    private final DbBackupClient backups;

    public BackupController(DbBackupClient backups) {
        this.backups = backups;
    }

    @GetMapping
    public List<BackupMetadata> list() {
        return backups.listBackups(); // newest first
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public BackupJob start() {
        return backups.triggerBackup().job(); // (2)!
    }

    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<BackupJob> status(@PathVariable String jobId) {
        return ResponseEntity.of(backups.getJob(jobId));
    }

    @GetMapping("/latest/download")
    public void download(HttpServletResponse response) throws IOException {
        try (BackupDownload dump = backups.downloadLatestBackup()) { // (3)!
            response.setContentType("application/gzip");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"backup.sql.gz\"");
            dump.stream().transferTo(response.getOutputStream());
        }
    }
}
```

1. While the module is turned off, there is no `DbBackupClient`. Put the same condition on beans that
    inject it, or the application won't start.
1. Returns immediately. The backup runs in the background; poll `/jobs/{jobId}` until its status is
    `succeeded` or `failed`.
1. Always close a download. It keeps the connection to the backup service open until you do.

## How it works

### One backup at a time

The service runs only one backup at once. If one is already running, `triggerBackup()` doesn't fail; it
returns the **running** job, and `alreadyRunning()` is `true`:

```java
BackupTriggerResult result = backups.triggerBackup();
String message = result.alreadyRunning()
        ? "A backup is already running: " + result.job().jobId()
        : "Backup started: " + result.job().jobId();
```

### Life of a job

A job goes from `QUEUED` to `RUNNING`, and then to `SUCCEEDED` or `FAILED`. The fields of `BackupJob`
are filled in along the way and are `null` until then: `backupId` once there is a backup,
`errorMessage` if the job failed.

### Token

The token is sent with every call except `isHealthy()` and `getInfo()`. A missing token isn't noticed at
startup; the first call that needs it throws `DbBackupException`.

## Configuration

| Property                                 | Default                         | Description                                                                                             |
| ---------------------------------------- | ------------------------------- | ------------------------------------------------------------------------------------------------------- |
| `openelements.db-backup.enabled`         | `false`                         | Turns the client on                                                                                     |
| `openelements.db-backup.base-url`        | none, **required** when enabled | Address of the backup service, without a path. If it's missing or blank, the application doesn't start. |
| `openelements.db-backup.api-token`       | none                            | The service's `API_TOKEN` *(secret)*                                                                    |
| `openelements.db-backup.request-timeout` | `30s`                           | **Not applied yet**; see [Caveats](#caveats)                                                            |

## API reference

Package: `com.openelements.spring.base.services.dbbackup`

### `DbBackupClient`

| Method                      | Returns                                                       |
| --------------------------- | ------------------------------------------------------------- |
| `triggerBackup()`           | `BackupTriggerResult`: `job()` and `alreadyRunning()`         |
| `getJob(String jobId)`      | `Optional<BackupJob>`, empty if the job is unknown            |
| `listBackups()`             | `List<BackupMetadata>`, newest first                          |
| `getLatestBackup()`         | `Optional<BackupMetadata>`, empty if there is no backup yet   |
| `downloadBackup(String id)` | `BackupDownload`                                              |
| `downloadLatestBackup()`    | `BackupDownload`                                              |
| `isHealthy()`               | `true` if the service answers its health check. Never throws. |
| `getInfo()`                 | `BackupServiceInfo`; see [Caveats](#caveats)                  |

### Records

| Type             | Components                                                                                            |
| ---------------- | ----------------------------------------------------------------------------------------------------- |
| `BackupJob`      | `jobId`, `status`, `triggeredBy`, `startedAt`, `finishedAt`, `durationMs`, `errorMessage`, `backupId` |
| `BackupMetadata` | `id`, `createdAt`, `sizeBytes`, `sha256`, `pgVersion`, `durationMs`, `triggeredBy`                    |
| `BackupDownload` | `id()`, `sizeBytes()` (`-1` if unknown), `stream()` with the gzipped SQL, `close()`                   |

`triggeredBy` is `API` or `SCHEDULER`. In JSON, these and the job states are lowercase.

### Exceptions

| Exception                      | When                                                                                                                     |
| ------------------------------ | ------------------------------------------------------------------------------------------------------------------------ |
| `DbBackupException`            | The token is missing or rejected, the backup to download doesn't exist, or the service answers with an unexpected status |
| Spring's `RestClientException` | The service can't be reached                                                                                             |

Both are unchecked, and neither is a subclass of the other. Catch both if you want to handle every
failure.

## Caveats

**A dump contains everything**: That includes personal data and password hashes, if you store any. Restrict
downloads to administrators, and treat downloaded files with the same care as the database.

**Most of `getInfo()` is empty**: The current backup service reports its information in a different structure
than `BackupServiceInfo` expects. Only `backup().lastSuccessfulBackupAgeSeconds()` is filled in (`null` if
there is no backup yet). `version()`, `pgDumpVersion()`, `retention()` and `backupInterval()` are `null`,
so `getInfo().retention().days()` throws a `NullPointerException`.

**`request-timeout` has no effect yet**: The property is read but not passed to the HTTP client, so the
client's default timeouts apply.

**The latest download has no real id**: `BackupDownload.id()` returns the text `latest` after
`downloadLatestBackup()`. To know which backup you get, call `getLatestBackup()` first and download it by
its id.

**You can't restore from here**: Restoring is done with the backup service's own script; see its README.
