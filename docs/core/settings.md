# Settings

`SettingsDataService` is a plain string-key / string-value store in the database. Use it for
configuration that administrators change at runtime and that should not live in
`application.yml`.

## What is stored

Table `oe_spring_services.settings` (see [Database](database.md)):

| Column | Type | Notes |
| --- | --- | --- |
| `id`, `created_at`, `updated_at` | | From `AbstractEntity`, see [Data layer](data-layer.md#abstractentity). |
| `key` | string(100) | Required, unique. |
| `value` | text | Required. |

`key` and `value` are reserved words in some databases; the entity quotes both column names.

## Usage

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
    settings.delete(KEY);
  }
}
```

| Method | Behaviour |
| --- | --- |
| `Optional<String> get(String key)` | Returns the value, or empty if the key is not set. Read-only transaction. |
| `void set(String key, String value)` | Inserts or updates the value and flushes immediately. |
| `void delete(String key)` | Removes the key. Deleting a key that does not exist is not an error. |

All arguments must be non-null; `null` raises a `NullPointerException`. Store anything other than a
string (numbers, booleans, JSON) as its string form and parse it on read.

## Caveats

- **No lifecycle events.** Unlike the other services, `SettingsDataService` does not extend
  `AbstractDbBackedDataService`. Changes publish no `OnObject*` events, so they appear neither in
  the [audit log](audit-log.md) nor in [webhooks](webhooks.md).
- **No caching.** Every `get` is a database query. Cache in your own code if you read a setting on
  every request.
- **No access control.** The service does not check who is calling. The library ships no REST
  endpoint for settings; if you add one, protect it (see [Security](security.md)).
- **Keys are global.** There is no namespacing per user or tenant; use a key prefix if you need it.
