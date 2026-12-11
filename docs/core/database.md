# Database

The library's entities live in a dedicated PostgreSQL schema, `oe_spring_services`, next to your
application's own tables. The library ships no migrations: you create and evolve its tables with your
own Flyway or Liquibase setup, using the SQL from the upgrade guides.

## Schema and tables

The schema name is fixed (`DbSchema.NAME`) and cannot be configured. All tables are in a single JPA
persistence unit together with your entities: one `DataSource`, one `EntityManagerFactory`, one
transaction manager. Library writes and your writes therefore commit atomically.

| Table | Feature |
| --- | --- |
| `oe_spring_services.users` | Local user mirror, see [Users](users.md) |
| `oe_spring_services.api_keys` | [API keys](api-keys.md) |
| `oe_spring_services.audit_log` | [Audit log](audit-log.md) |
| `oe_spring_services.comments` | [Comments](comments.md) |
| `oe_spring_services.settings` | [Settings](settings.md) |
| `oe_spring_services.tags` | [Tags](tags.md) |
| `oe_spring_services.webhooks` | [Webhooks](webhooks.md) |

Every table has the columns `id` (UUID primary key), `created_at` and `updated_at` from
[`AbstractEntity`](data-layer.md#abstractentity). `audit_log.user_id` and `comments.author_id`
reference `users(id)`.

Your own entities stay in your own schema. Do not map them to `oe_spring_services`. A foreign key
from one of your tables to a library table (on its `id`) is fine; the library never references your
tables.

## Migrations

The library does not run Flyway or Liquibase and does not create tables. Add the library's SQL to
your own migration timeline:

1. For a new database, create the schema and the tables. Start with
   `CREATE SCHEMA IF NOT EXISTS oe_spring_services;`.
2. For each library upgrade, add the SQL from the matching upgrade guide as a new versioned
   migration, in version order:
    - [Upgrade to 1.3](../releases/upgrade-to-1.3.md) — moves the tables from `public` into
      `oe_spring_services`.
    - [Upgrade to 1.4](../releases/upgrade-to-1.4.md) — adds the `deleted` / `deleted_at` columns
      to `users` and the SCIM service user.
    - [Upgrade to 2.0](../releases/upgrade-to-2.0.md) — no database migration.

The upgrade guides contain only the changes per release, not a complete `CREATE TABLE` script. For
a new application, generate the initial DDL from the entities, for example by letting Hibernate
create the tables once against an empty development database
(`spring.jpa.hibernate.ddl-auto=create` together with
`spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true`), then copy the result into your
first migration and review it.

!!! warning "Never use `ddl-auto=update` or `create` in production"
    If Hibernate cannot find the schema-qualified tables, it creates new, empty ones and your
    existing data is no longer used. Run production with `spring.jpa.hibernate.ddl-auto=validate`
    or `none` and apply schema changes through migrations only.

### Database privileges

- The role that runs migrations needs `CREATE` on the database (for `CREATE SCHEMA`) and ownership
  of the library tables.
- The application's runtime role needs `USAGE` on `oe_spring_services` plus the usual table
  privileges. Add the schema to its `search_path` only if you run your own native SQL against
  library tables without the schema prefix.

## Entity and repository scanning

`SpringServicesCoreAutoConfiguration` adds the library's root package
`com.openelements.spring.base` to Spring Boot's auto-configuration packages. Boot's entity scan and
Spring Data's repository scan then cover your application's package and the library's, without any
annotation on your side. The auto-configuration is only active when JPA is on the classpath.

!!! warning "Your own `@EntityScan` disables this"
    If your application declares `@EntityScan("com.example...")`, Spring Boot only scans the listed
    packages and the library entities are not found. Add the library package:
    `@EntityScan({"com.example.myapp", "com.openelements.spring.base"})`. The same applies to an
    explicit `@EnableJpaRepositories`: list `com.openelements.spring.base` in it as well.

Remove `@EntityScan` or `@EnableJpaRepositories` annotations that only existed to pick up the
library.

### `FullSpringServiceConfig`

`FullSpringServiceConfig` imports all core feature configurations (`SecurityConfig`, `DataConfig`,
`ApiKeyConfig`, `SettingsConfig`, `TagConfig`, `WebhookConfig`, `AuditConfig`, `CommentConfig`,
`TranslationConfig`). The auto-configuration imports it for you. An explicit
`@Import(FullSpringServiceConfig.class)` still works and is harmless, but is no longer needed. You
can also exclude `SpringServicesCoreAutoConfiguration` and import individual configurations
instead; you are then responsible for entity and repository scanning of the library package.

## Database health check

`DbHealthService` reports whether the configured `DataSource` is reachable right now. It borrows a
connection from the pool and executes `SELECT 1`.

```java
@RestController
public class HealthController {

  private final DbHealthService dbHealthService;

  public HealthController(DbHealthService dbHealthService) {
    this.dbHealthService = dbHealthService;
  }

  @GetMapping("/health")
  public ResponseEntity<Map<String, String>> health() {
    boolean up = dbHealthService.isDatabaseReachable();
    return ResponseEntity.status(up ? 200 : 503).body(Map.of("database", up ? "UP" : "DOWN"));
  }
}
```

- `isDatabaseReachable()` never throws. SQL errors and pool errors (for example a connection
  timeout) are logged at `WARN` and returned as `false`.
- Nothing is cached; every call is a new round-trip that holds one pooled connection for the
  duration of the query. Against an exhausted pool the call blocks for up to the pool's connection
  timeout. Keep probe intervals and pool size in mind, and do not expose an unauthenticated,
  unthrottled endpoint that calls it.
- It checks reachability only: no schema validation, no migration state.
- It is not an Actuator `HealthIndicator`, and the library ships no health endpoint.
