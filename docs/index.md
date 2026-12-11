# Open Elements Spring Services

Reusable Spring Boot building blocks for backend applications. Add one dependency and your
application gets authentication (JWT and API keys), a local user mirror, RFC 9457 error responses,
a generic data layer with lifecycle events, tags, settings, comments, an audit log, outbound
webhooks and more. Optional modules add multi-tenancy, SCIM provisioning, full-text search, object
storage, bot protection and messaging.

Every feature is a Spring Boot auto-configuration. Pull in `spring-services-all` for everything, or
`spring-services-core` plus only the modules you need.

## Requirements

| spring-services | Spring Boot | Java |
| --- | --- | --- |
| 2.x | 4.1 | 25 |
| 1.x | 3.5 | 21 |

A relational database supported by Spring Data JPA is required. PostgreSQL is what CI and the
integration tests use.

## What is in the box

### Core

`spring-services-core` is always present and contains the features every application built on the
library shares.

| Feature | Summary |
| --- | --- |
| [Security](core/security.md) | JWT resource server with role mapping, `AuthService` for the current caller |
| [API keys](core/api-keys.md) | `X-API-Key` authentication for read-only external access |
| [Users](core/users.md) | Local user rows provisioned from the identity provider on first login |
| [Problem details](core/problem-details.md) | Every error response as `application/problem+json` with a trace ID |
| [Data layer](core/data-layer.md) | Base entity and data-service template with create/update/delete events |
| [Tags](core/tags.md), [Settings](core/settings.md), [Comments](core/comments.md) | Small ready-made domain services |
| [Audit log](core/audit-log.md) | Records data lifecycle events with the acting user |
| [Webhooks](core/webhooks.md) | Outbound HTTP notifications after a transaction commits |
| [Application info](core/application-info.md) | Build coordinates, Git commit and SBOM of the running application |
| [Database](core/database.md) | The library schema, migrations and a reachability check |

### Optional modules

| Module | Artifact | Activation |
| --- | --- | --- |
| [Slack](modules/slack.md) | `spring-services-slack` | On the classpath |
| [Email](modules/email.md) | `spring-services-email` | On the classpath |
| [MCP server](modules/mcp.md) | `spring-services-mcp` | `openelements.mcp.enabled=true` |
| [Search](modules/search.md) | `spring-services-search` | `openelements.meilisearch.enabled=true` |
| [DB backup](modules/db-backup.md) | `spring-services-dbbackup` | `openelements.db-backup.enabled=true` |
| [SCIM](modules/scim.md) | `spring-services-scim` | `openelements.scim.token` is set |
| [Multi-tenancy](modules/tenant.md) | `spring-services-tenant` | On the classpath |
| [Object storage](modules/storage.md) | `spring-services-storage` | `openelements.storage.type` is set |
| [Bot protection](modules/altcha.md) | `spring-services-altcha` | `openelements.altcha.enabled=true` |

## Next steps

1. [Install](getting-started/installation.md) the library.
2. Follow the [quick start](getting-started/quick-start.md) to run it in an application.
3. Look up properties in the [configuration overview](getting-started/configuration.md).

Upgrading from an earlier version? See the [upgrade guides](releases/index.md).
