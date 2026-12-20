# Database

The library stores its data in its own database schema, `oe_spring_services`, next to your
application's tables. It uses the same database connection and the same transactions as your code,
but it **does not create or migrate its tables**. You do that with your own Flyway or Liquibase setup,
using the SQL on this page and in the upgrade guides.

## What's in the schema

### Tables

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
[`AbstractEntity`](data-layer.md#abstractentity-columns). `audit_log.user_id` and `comments.author_id`
reference `users(id)`.

Your own entities stay in your own schema. Do not map them to `oe_spring_services`. A foreign key
from one of your tables to a library table (on its `id`) is fine; the library never references your
tables.


### Reserved rows

The library adds rows of its own to `users`. Don't delete them; audit entries point at them.

| Row | `id` | Created by |
| --- | --- | --- |
| System user | `00000000-0000-0000-0000-000000000000` | The application on startup, if missing. See [Users](users.md#system-user). |
| SCIM service user | `00000000-0000-0000-0000-0000000000cf` | The [SCIM module](../modules/scim.md) on startup, if missing, or the 1.4 migration |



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

### Your tables and the library's

- **Keep your own tables out of `oe_spring_services`.** Map your entities to your own schema (usually
  the default one).
- **Your tables may reference library tables**, for example a foreign key to
  `oe_spring_services.users(id)` or `oe_spring_services.tags(id)`. Always reference `id`.
- **The library never references your tables**, so you can change your schema freely.

Because everything shares one persistence unit, a transaction that writes both your rows and library
rows (an audit entry, say) commits or rolls back as a whole.



## Entity and repository scanning

You don't need any annotation for the library's entities and repositories to be found. On startup,
`SpringServicesCoreAutoConfiguration` adds the library's package `com.openelements.spring.base` to
the packages Spring Boot scans, next to your application's package. This happens whenever JPA is on
the classpath.

!!! warning "Your own `@EntityScan` or `@EnableJpaRepositories` turns this off"
    If your application declares `@EntityScan("com.example.myapp")`, Spring Boot scans **only** the
    listed packages, and the library's entities are no longer found. The same is true for an explicit
    `@EnableJpaRepositories`. List the library's package as well:
 
```java
@SpringBootApplication
@EntityScan({"com.example.myapp", "com.openelements.spring.base"})
@EnableJpaRepositories({"com.example.myapp", "com.openelements.spring.base"})
public class MyApplication { }
```

If either annotation only existed to pick up the library (common in apps upgraded from before 1.3), simply remove it.


### `FullSpringServiceConfig`

`FullSpringServiceConfig` imports all of the core's feature configurations: `SecurityConfig`,
`DataConfig`, `ApiKeyConfig`, `SettingsConfig`, `TagConfig`, `WebhookConfig`, `AuditConfig`,
`CommentConfig` and `TranslationConfig`. The autoconfiguration imports it for you.

- An explicit `@Import(FullSpringServiceConfig.class)` still works and does no harm, but you no longer
  need it.
- To pick individual features instead, exclude `SpringServicesCoreAutoConfiguration` and import the
  configurations you want. You then have to make sure the library's package is scanned yourself, as
  described above.


## Database health check

`DbHealthService` tells you whether the database can be reached **right now**. It borrows a
connection from the pool and runs `SELECT 1`. The library doesn't expose it as an endpoint, so you
decide the path, the response and who may call it:

```java
@RestController
public class DatabaseHealthController {
 
    private final DbHealthService dbHealthService;
 
    public DatabaseHealthController(DbHealthService dbHealthService) {
        this.dbHealthService = dbHealthService;
    }
 
    @GetMapping("/api/health/db") // (1)!
    public ResponseEntity<Map<String, String>> database() {
        boolean up = dbHealthService.isDatabaseReachable();
        return ResponseEntity.status(up ? 200 : 503)
                .body(Map.of("database", up ? "UP" : "DOWN"));
    }
}
```

1. Paths under `/api/health/` are open without a token (see [Security](security.md)), Any other path requires a JWT.

What to know before you use it:

- **It never throws.** Database errors and pool errors, such as a connection timeout, are logged at
  `WARN` and returned as `false`.
- **Every call goes to the database.** Nothing is cached, and each call holds one pooled connection
  while the query runs. If the pool is exhausted, the call waits up to the pool's connection
  timeout. Keep probe intervals reasonable, and don't put it behind an endpoint that anyone can call
  as often as they like.
- **It checks reachability only.** It doesn't validate the schema or check which migrations ran.
- **It isn't an Actuator health indicator.** If you use Actuator, wrap it in your own
  `HealthIndicator`.
