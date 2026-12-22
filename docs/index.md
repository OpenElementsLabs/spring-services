# Open Elements Spring Services

Reusable Spring Boot building blocks for backend applications. The core brings what most backends need: login, users, error
responses, a data layer, an audit log and webhooks. Optional modules add more, such as search, file storage and messaging.

Every feature configures itself. Add `spring-services-all` for everything, or `spring-services-core` plus only the modules
you need.

[Quick start](getting-started/quick-start.md){ .md-button .md-button--primary }
[Installation](getting-started/installation.md){ .md-button }
{ style="margin: 2rem 0" }

## Core features

Included in every application through `spring-services-core`.

<div class="grid cards" markdown>

- :lucide-shield-check:{ .md .middle } __Security and access__

    ______________________________________________________________________

    Login through your identity provider, roles, read-only API keys and a local copy of each user

    - [Security and roles](core/security.md)
    - [API keys for other systems](core/api-keys.md)
    - [User accounts](core/users.md)

- :lucide-database:{ .md .middle } __Data and content__

    ______________________________________________________________________

    CRUD services with change events, plus ready-made tags, comments and settings

    - [CRUD services and events](core/data-layer.md)
    - [Tags](core/tags.md), [Comments](core/comments.md) and [Settings](core/settings.md)
    - [Database setup](core/database.md)

- :lucide-activity:{ .md .middle } __Monitoring and integration__

    ______________________________________________________________________

    Audit log, webhooks, one format for all errors and details about the running build

    - [Audit log](core/audit-log.md)
    - [Webhooks for every change](core/webhooks.md)
    - [Error responses](core/problem-details.md) and [Build info](core/application-info.md)

</div>

## Optional modules

Add only the ones you need, or get all of them with `spring-services-all`.

<div class="grid cards" markdown>

- __Slack__

    ______________________________________________________________________

    Send, receive and edit messages on slack

    [`spring-services-slack`](modules/slack.md)

- __Email__

    ______________________________________________________________________

    Plain-text email over SMTP

    [`spring-services-email`](modules/email.md)

- __MCP server__

    ______________________________________________________________________

    Let AI assistants use your application

    [`spring-services-mcp`](modules/mcp.md)

- __Search__

    ______________________________________________________________________

    Full-text search with Meilisearch

    [`spring-services-search`](modules/search.md)

- __Object storage__

    ______________________________________________________________________

    Files in S3 or a directory

    [`spring-services-storage`](modules/storage.md)

- __DB backup__

    ______________________________________________________________________

    Start and download database backups

    [`spring-services-dbbackup`](modules/db-backup.md)

- __SCIM__

    ______________________________________________________________________

    Let your identity provider manage users

    [`spring-services-scim`](modules/scim.md)

- __Multi-tenancy__

    ______________________________________________________________________

    Keep the data of each tenant apart

    [`spring-services-tenant`](modules/tenant.md)

- __Altcha__

    ______________________________________________________________________

    Bot protection for forms

    [`spring-services-altcha`](modules/altcha.md)

</div>

## Requirements

| Version           | Java | Spring Boot |
| ----------------- | ---- | ----------- |
| **2.x** (current) | 25   | 4.1         |
| 1.x               | 21   | 3.5         |

You also need:

- **A database:** the library is tested with PostgreSQL.
- **An identity provider** that issues JWTs, such as Keycloak or Authentik.

!!! tip "Already using an older version?"

    The [upgrade guides](releases/index.md) take you to the next version step by step.
