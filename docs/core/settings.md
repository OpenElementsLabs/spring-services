# Settings

Settings are a simple **key/value store in the database**, for configuration that should change
while the application is running, without a redeploy. Typical examples are a maintenance-mode
switch, a support email address, or a feature flag that administrators toggle.

!!! tip "Settings or `application.yml`?"

    Use `application.yml` (or environment variables) for configuration that is fixed per
    environment and changes with a deployment: URLs, timeouts, credentials. Use settings for values
    that **administrators change at runtime** and that should apply to every instance at once.

## Quick start

Inject `SettingsDataService` and read and write values by key:

```java
@Service
public class MaintenanceMode {

    private static final String KEY = "maintenance.enabled";

    private final SettingsDataService settings;

    public MaintenanceMode(SettingsDataService settings) {
        this.settings = settings;
    }

    public boolean isEnabled() {
        return settings.get(KEY).map(Boolean::parseBoolean).orElse(false);
    }

    public void enable() {
        settings.set(KEY, "true");
    }

    public void reset() {
        settings.delete(KEY); // back to the default: disabled
    }
}
```

Every value is a `String`. Store numbers, booleans, durations or JSON as text, and convert them when
you read them. Give each setting a sensible default for when it isn't set, as `orElse(false)` does
above.

### Typed settings

Wrapping each setting in a small method keeps parsing and defaults in one place:

```java
@Service
public class AppSettings {

    private final SettingsDataService settings;

    public AppSettings(SettingsDataService settings) {
        this.settings = settings;
    }

    public String supportEmail() {
        return settings.get("support.email").orElse("support@example.com");
    }

    public int maxUploadsPerDay() {
        return settings.get("uploads.max-per-day").map(Integer::parseInt).orElse(50);
    }

    public Duration sessionWarning() {
        return settings.get("session.warning").map(Duration::parse).orElse(Duration.ofMinutes(5));
    }
}
```

### Letting administrators edit settings

The library ships no REST endpoint for settings, so you decide who can change them. Validate the
input and protect the controller with a role:

```java
public record SettingRequest(@NotNull String value) {}
```

```java
@RestController
@RequestMapping("/api/admin/settings")
@RequiresAppAdmin // (1)!
public class SettingsAdminController {

    private final SettingsDataService settings;
    private final SettingsRepository settingsRepository;

    public SettingsAdminController(SettingsDataService settings,
                                   SettingsRepository settingsRepository) {
        this.settings = settings;
        this.settingsRepository = settingsRepository;
    }

    @GetMapping
    public Map<String, String> list() { // (2)!
        return settingsRepository.findAll().stream()
                .sorted(Comparator.comparing(SettingsEntity::getKey))
                .collect(Collectors.toMap(SettingsEntity::getKey, SettingsEntity::getValue,
                        (a, b) -> a, LinkedHashMap::new));
    }

    @PutMapping("/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void set(@PathVariable @Size(max = 100) String key, // (3)!
                    @Valid @RequestBody SettingRequest request) {
        settings.set(key, request.value());
    }

    @DeleteMapping("/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String key) {
        settings.delete(key);
    }
}
```

1. `SettingsDataService` checks no permissions. Without a role check, any signed-in user could
    change your application's configuration.
1. `SettingsDataService` has no method that lists settings. Inject `SettingsRepository` for that.
1. Keys are limited to 100 characters in the database. Checking here answers with a `400` instead
    of a database error.

In a real application, consider allowing only known keys: an endpoint that accepts any key lets an
administrator create settings that nothing reads.

## API reference

### `SettingsDataService`

| Method                               | Behavior                                                                                  |
| ------------------------------------ | ----------------------------------------------------------------------------------------- |
| `Optional<String> get(String key)`   | Returns the value, or an empty `Optional` if the key isn't set.                           |
| `void set(String key, String value)` | Creates the setting, or updates it if the key exists. Writes to the database immediately. |
| `void delete(String key)`            | Removes the setting. Deleting a key that doesn't exist is not an error.                   |

All arguments must be non-null; `null` throws `NullPointerException`. To "clear" a setting, call
`delete` rather than setting an empty string.

### `SettingsRepository`

A Spring Data `JpaRepository<SettingsEntity, UUID>`. Inject it when you need more than single keys,
for example `findAll()` to list every setting, or `findByKey(String)` to read `createdAt` and
`updatedAt`.

### Table `oe_spring_services.settings`

See [Database](database.md) for the schema as a whole.

| Column                           | Type                       | Rules                                                                          |
| -------------------------------- | -------------------------- | ------------------------------------------------------------------------------ |
| `id`, `created_at`, `updated_at` |                            | From `AbstractEntity`; see [Data layer](data-layer.md#abstractentity-columns). |
| `key`                            | text, up to 100 characters | Required, unique, case-sensitive                                               |
| `value`                          | text, no length limit      | Required                                                                       |

`key` and `value` are reserved words in some databases, so the library quotes both column names.
Quote them too if you write native SQL against this table.

## Caveats

**Changes aren't audited**: `SettingsDataService` isn't a [data service](data-layer.md) and publishes no lifecycle events.
Changing a setting leaves no entry in the [audit log](audit-log.md) and triggers no
[webhook](webhooks.md). If you need a record of who changed what, log it in your own controller.

**Values are stored as plain text**: Anyone with database access, or a database backup, can read every value. Don't store passwords,
API keys or tokens here; use environment variables or a secret manager.

**Every `get` reads the database**: There is no caching. The upside is that a change applies to every instance immediately. If you
read a setting on every request, cache it in your own code, and keep the cache short-lived so
that other instances pick up changes in time.

**Setting a new key twice at the same moment can fail**: `set` first looks for the key, then inserts it if it's missing. If two requests create the same new key at the same time, one of them fails with a `DataIntegrityViolationException` from the
unique constraint. Updating an existing key doesn't have this problem.

**Keys are global**: There is one set of keys for the whole application, not per user or per tenant. Use a prefix
such as `tenant.<id>.` if you need separate values.
