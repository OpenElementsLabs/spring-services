# Database

The library stores its data in its own database schema, `oe_spring_services`, next to your
application's tables. It uses the same database connection and the same transactions as your code,
but it **does not create or migrate its tables**. In production, you do that with your own Flyway or
Liquibase migrations, using the SQL on this page. In development, Hibernate can do it for you.

## What's in the schema

### Tables

The schema name is fixed (`DbSchema.NAME`) and cannot be configured. All tables are in a single JPA
persistence unit together with your entities: one `DataSource`, one `EntityManagerFactory`, one
transaction manager.

| Table                                  | Feature                                                        |
| -------------------------------------- | -------------------------------------------------------------- |
| `oe_spring_services.users`             | Local user mirror, see [Users](users.md)                       |
| `oe_spring_services.api_keys`          | [API keys](api-keys.md)                                        |
| `oe_spring_services.audit_log`         | [Audit log](audit-log.md)                                      |
| `oe_spring_services.comments`          | [Comments](comments.md)                                        |
| `oe_spring_services.settings`          | [Settings](settings.md)                                        |
| `oe_spring_services.tags`              | [Tags](tags.md)                                                |
| `oe_spring_services.webhooks`          | [Webhooks](webhooks.md)                                        |
| `oe_spring_services.slack_user_tokens` | [Slack](../modules/slack.md), only for editing users' messages |

Every table except `slack_user_tokens` has the columns `id` (UUID primary key), `created_at` and `updated_at` from
[`AbstractEntity`](data-layer.md#abstractentity-columns). `audit_log.user_id` and `comments.author_id`
reference `users(id)`.

Your own entities stay in your own schema. Do not map them to `oe_spring_services`. A foreign key
from one of your tables to a library table (on its `id`) is fine; the library never references your
tables.

### Reserved rows

The library adds rows of its own to `users`. Don't delete them; audit entries point at them.

| Row               | `id`                                   | Created by                                                                         |
| ----------------- | -------------------------------------- | ---------------------------------------------------------------------------------- |
| System user       | `00000000-0000-0000-0000-000000000000` | The application on startup, if missing. See [Users](users.md#system-user).         |
| SCIM service user | `00000000-0000-0000-0000-0000000000cf` | The [SCIM module](../modules/scim.md) on startup, if missing, or the 1.4 migration |

## Creating the tables

### For development and tests

Let Hibernate create the schema and the tables:

```properties
spring.jpa.hibernate.ddl-auto=update
spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true
```

[Quick start](../getting-started/quick-start.md#create-the-tables) explains both properties. For every database
you want to keep, use migrations instead, as described next.

### SQL for a new database

This script creates the schema and all tables of `spring-services-core` 2.1 on PostgreSQL. Use it as the first
migration of a **new** application, for example as `V1__spring_services.sql` with Flyway:

```sql
CREATE SCHEMA IF NOT EXISTS oe_spring_services;

CREATE TABLE oe_spring_services.users (
    id          UUID          PRIMARY KEY,
    sub         VARCHAR(255)  UNIQUE,
    external_id VARCHAR(255)  UNIQUE,
    user_name   VARCHAR(255)  NOT NULL UNIQUE,
    name        VARCHAR(255)  NOT NULL,
    email       VARCHAR(255),
    avatar_url  VARCHAR(2048),
    active      BOOLEAN       NOT NULL DEFAULT TRUE,
    deleted     BOOLEAN       NOT NULL DEFAULT FALSE,
    deleted_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ   NOT NULL,
    updated_at  TIMESTAMPTZ   NOT NULL
);

CREATE TABLE oe_spring_services.api_keys (
    id         UUID         PRIMARY KEY,
    name       VARCHAR(255) NOT NULL,
    key_hash   VARCHAR(64)  NOT NULL UNIQUE,
    key_prefix VARCHAR(20)  NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE oe_spring_services.audit_log (
    id          UUID         PRIMARY KEY,
    entity_type VARCHAR(255) NOT NULL,
    entity_id   UUID         NOT NULL,
    entity_name VARCHAR(255) NOT NULL,
    action      VARCHAR(20)  NOT NULL,
    user_id     UUID         NOT NULL REFERENCES oe_spring_services.users (id),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE oe_spring_services.comments (
    id         UUID        PRIMARY KEY,
    text       TEXT        NOT NULL,
    author_id  UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_comments_author FOREIGN KEY (author_id) REFERENCES oe_spring_services.users (id)
);

CREATE TABLE oe_spring_services.settings (
    id         UUID         PRIMARY KEY,
    "key"      VARCHAR(100) NOT NULL UNIQUE,
    "value"    TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE oe_spring_services.tags (
    id          UUID         PRIMARY KEY,
    name        VARCHAR(255) NOT NULL UNIQUE,
    description VARCHAR(255),
    color       VARCHAR(7)   NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE oe_spring_services.webhooks (
    id             UUID          PRIMARY KEY,
    url            VARCHAR(2048) NOT NULL,
    active         BOOLEAN       NOT NULL,
    last_status    INTEGER,
    last_called_at TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL
);
```

The audit log grows quickly. These indexes are recommended, but not required:

```sql
CREATE INDEX audit_log_created_at_idx ON oe_spring_services.audit_log (created_at);
CREATE INDEX audit_log_type_idx ON oe_spring_services.audit_log (entity_type, created_at);
CREATE INDEX audit_log_user_idx ON oe_spring_services.audit_log (user_id, created_at);
```

To let Hibernate compare the tables with the library at every start, set `spring.jpa.hibernate.ddl-auto=validate`. If a table
or column is missing, the application then doesn't start.

If you use the Slack module to edit users' messages, add its table as well; see
[Slack](../modules/slack.md#4-edit-users-messages-optional).

### Upgrading an existing database

Never run the script above against a database that already has the library's tables. Instead, add the SQL from each
upgrade guide as a new migration, in version order:

| Upgrade                                 | Database change                                                           |
| --------------------------------------- | ------------------------------------------------------------------------- |
| [To 1.3](../releases/upgrade-to-1.3.md) | Moves the tables from `public` to `oe_spring_services`                    |
| [To 1.4](../releases/upgrade-to-1.4.md) | Adds `deleted` and `deleted_at` to `users`, and the SCIM service user     |
| [To 2.0](../releases/upgrade-to-2.0.md) | None                                                                      |
| [To 2.1](../releases/upgrade-to-2.1.md) | None, except the table for editing Slack messages if you use that feature |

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
rows (a comment, say) commits or rolls back as a whole. [Audit entries](audit-log.md#transactions) are the
exception: they are written in their own transaction.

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
`DataConfig`, `ApiKeyConfig`, `SettingsConfig`, `TagConfig`, `WebhookConfig`, `AuditConfig` and
`CommentConfig`. The auto-configuration imports it for you.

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

1. Paths under `/api/health/` are open without a token (see [Security](security.md)). Any other path requires a JWT.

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
