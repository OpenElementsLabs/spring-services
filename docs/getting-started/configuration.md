# Configuration overview

All library properties in one place. Each feature page explains its properties in context; this
page is for looking one up quickly.

Durations use Spring Boot's format, for example `30s`, `5m` or `PT10M`. Data sizes use `4KB`.

!!! warning "Secrets"

    Never commit secrets. Set tokens, keys and passwords through environment variables or a secret
    manager, for example `openelements.scim.token=${SCIM_TOKEN}`.

!!! note "Check the prefix"

    Most properties start with `openelements.`. The Slack and Email modules are documented with `open-elements.`
    (with a hyphen). Spring Boot ignores dashes in property names, so `openelements.slack.token` and
    `open-elements.slack.token` set the same property.

## Required Spring Boot properties

Every application needs these standard Spring Boot properties, even with only
`spring-services-core`. Without them it fails at startup. See [Quick start](quick-start.md).

| Property                                      | Configures                                                |
| --------------------------------------------- | --------------------------------------------------------- |
| `spring.datasource.*`                         | The database the library stores its data in               |
| `spring.security.oauth2.resourceserver.jwt.*` | JWT validation, for example `issuer-uri` or `jwk-set-uri` |

## Core

### Problem details

See [Problem details](../core/problem-details.md).

| Property                                        | Default                                               | Description                                                                |
| ----------------------------------------------- | ----------------------------------------------------- | -------------------------------------------------------------------------- |
| `openelements.problem-details.enabled`          | `true`                                                | Return errors as RFC 9457 problem details                                  |
| `openelements.problem-details.type-base`        | `https://open-elements.com/problems/spring-services/` | Base URI for problem `type` values. Must be absolute and end with `/`      |
| `openelements.problem-details.include-instance` | `true`                                                | Include the request path as `instance`. The query string is never included |

### Application info

See [Application info](../core/application-info.md).

| Property                          | Default                       | Description                                                      |
| --------------------------------- | ----------------------------- | ---------------------------------------------------------------- |
| `openelements.info.sbom.enabled`  | `true`                        | Read the CycloneDX SBOM at startup                               |
| `openelements.info.sbom.location` | empty (three standard places) | Resource location of the SBOM, for example `classpath:sbom.json` |

### Audit log

See [Audit log](../core/audit-log.md).

| Property               | Default                | Description                              |
| ---------------------- | ---------------------- | ---------------------------------------- |
| `audit.retention-days` | `1460` (about 4 years) | How many days audit log entries are kept |

### Translation

See [Translation](../core/translation.md).

| Property                    | Default | Description                                                                    |
| --------------------------- | ------- | ------------------------------------------------------------------------------ |
| `spring.ai.openai.base-url` | OpenAI  | Address of the AI provider's API                                               |
| `spring.ai.openai.api-key`  | none    | API key of the AI provider *(secret)*                                          |
| `translation.model`         | none    | Model for translations, if it should differ from `spring.ai.openai.chat.model` |

Up to version 2.0, the connection was set with `translation.api-url` and `translation.api-key`. They are
ignored since 2.1.

## Modules

### Slack

See [Slack](../modules/slack.md).

| Property                                                      | Default              | Description                                                                     |
| ------------------------------------------------------------- | -------------------- | ------------------------------------------------------------------------------- |
| `open-elements.slack.token`                                   | none                 | Bot token for sending messages *(secret)*                                       |
| `open-elements.slack.events.enabled`                          | `false`              | Receive messages from Slack                                                     |
| `open-elements.slack.events.signing-secret`                   | none                 | Signing secret of the Slack app *(secret)*. Without it, every event is rejected |
| `open-elements.slack.events.path`                             | `/slack/events`      | Path of the events endpoint                                                     |
| `open-elements.slack.events.team-id`                          | none                 | Accept only this workspace                                                      |
| `open-elements.slack.events.app-id`                           | none                 | Accept only events for this Slack app                                           |
| `open-elements.slack.user-authorization.enabled`              | `false`              | Allow editing users' messages                                                   |
| `open-elements.slack.user-authorization.client-id`            | **required** to edit | Client id of the Slack app                                                      |
| `open-elements.slack.user-authorization.client-secret`        | **required** to edit | Client secret of the Slack app *(secret)*                                       |
| `open-elements.slack.user-authorization.public-base-url`      | **required** to edit | Address users reach the application at                                          |
| `open-elements.slack.user-authorization.token-encryption-key` | **required** to edit | Base64 of 32 bytes; encrypts stored user tokens *(secret)*                      |
| `open-elements.slack.user-authorization.path`                 | `/slack/oauth`       | Base path of the authorization endpoints                                        |

### Email

See [Email](../modules/email.md). Also needs Spring Boot's `spring.mail.*` properties; without
`spring.mail.host`, sending fails.

| Property                        | Default | Description         |
| ------------------------------- | ------- | ------------------- |
| `open-elements.email.from`      | none    | Sender address      |
| `open-elements.email.from-name` | none    | Sender display name |

### MCP

See [MCP](../modules/mcp.md).

| Property                                | Default      | Description                                        |
| --------------------------------------- | ------------ | -------------------------------------------------- |
| `openelements.mcp.enabled`              | `false`      | Start the MCP server                               |
| `openelements.mcp.server-name`          | `MCP Server` | Name reported to MCP clients                       |
| `openelements.mcp.server-version`       | `0.0.0`      | Version reported to MCP clients                    |
| `openelements.mcp.default-page-size`    | `20`         | Page size of list tools when the client sends none |
| `openelements.mcp.max-page-size`        | `50`         | Largest page size a client may request             |
| `openelements.mcp.auth.api-key.enabled` | `true`       | Accept API keys on the MCP endpoint                |
| `openelements.mcp.auth.oidc.enabled`    | `false`      | Reserved; currently has no effect                  |

### Search

See [Search](../modules/search.md).

| Property                                   | Default                   | Description                            |
| ------------------------------------------ | ------------------------- | -------------------------------------- |
| `openelements.meilisearch.enabled`         | `false`                   | Turn on full-text search               |
| `openelements.meilisearch.host`            | **required** when enabled | Meilisearch URL                        |
| `openelements.meilisearch.master-key`      | none                      | Meilisearch master key *(secret)*      |
| `openelements.meilisearch.index-prefix`    | empty                     | Prefix added to every index name       |
| `openelements.meilisearch.request-timeout` | `5s`                      | Bound, but not yet applied to requests |

### DB backup

See [DB backup](../modules/db-backup.md).

| Property                                 | Default                   | Description                                                  |
| ---------------------------------------- | ------------------------- | ------------------------------------------------------------ |
| `openelements.db-backup.enabled`         | `false`                   | Turn on the DB backup client                                 |
| `openelements.db-backup.base-url`        | **required** when enabled | URL of the backup sidecar                                    |
| `openelements.db-backup.api-token`       | none                      | Sidecar API token *(secret)*. Needed for authenticated calls |
| `openelements.db-backup.request-timeout` | `30s`                     | Bound, but not yet applied to requests                       |

### SCIM

See [SCIM](../modules/scim.md).

| Property                  | Default | Description                                                        |
| ------------------------- | ------- | ------------------------------------------------------------------ |
| `openelements.scim.token` | none    | Bearer token for SCIM clients *(secret)*. Setting it turns SCIM on |

### Object storage

See [Object storage](../modules/storage.md).

| Property                             | Default                 | Description                                                    |
| ------------------------------------ | ----------------------- | -------------------------------------------------------------- |
| `openelements.storage.type`          | none                    | `s3`, `file` or `memory`. Setting it turns the object store on |
| `openelements.storage.s3.endpoint`   | **required** for `s3`   | S3 endpoint URL                                                |
| `openelements.storage.s3.region`     | `us-east-1`             | Region used to sign requests                                   |
| `openelements.storage.s3.bucket`     | **required** for `s3`   | Bucket that holds all objects                                  |
| `openelements.storage.s3.access-key` | **required** for `s3`   | Access key *(secret)*                                          |
| `openelements.storage.s3.secret-key` | **required** for `s3`   | Secret key *(secret)*                                          |
| `openelements.storage.file.root`     | **required** for `file` | Root directory; created if missing                             |

### Altcha (Bot protection)

See [Bot protection](../modules/altcha.md).

| Property                                | Default                   | Description                                          |
| --------------------------------------- | ------------------------- | ---------------------------------------------------- |
| `openelements.altcha.enabled`           | `false`                   | Turn on bot protection                               |
| `openelements.altcha.hmac-key`          | **required** when enabled | Signing key, at least 32 characters *(secret)*       |
| `openelements.altcha.challenge-path`    | `/api/altcha/challenge`   | Path that serves challenges                          |
| `openelements.altcha.expires`           | `PT10M`                   | How long a challenge stays valid                     |
| `openelements.altcha.cost`              | `5000`                    | PBKDF2 iterations per attempt                        |
| `openelements.altcha.key-prefix-length` | `2`                       | Length of the required key prefix, in hex characters |

### Tenant

No properties. See [Multi-tenancy](../modules/tenant.md).
