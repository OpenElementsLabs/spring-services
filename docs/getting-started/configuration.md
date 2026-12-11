# Configuration overview

All library properties in one place. Each feature page explains its properties in context; this
page is for looking one up quickly. Durations use Spring Boot's format (`PT10M`, `30s`).

!!! warning "Secrets"
    Never commit secrets. Set tokens, keys and passwords through environment variables or a secret
    manager, for example `openelements.scim.token=${SCIM_TOKEN}`.

!!! note "Two prefixes"
    Most properties use the prefix `openelements.`. The Slack and email modules use
    `open-elements.` (with a hyphen). Check the prefix if a property seems to have no effect.

## Core

| Property | Default | Description | Page |
| --- | --- | --- | --- |
| `openelements.problem-details.enabled` | `true` | Render errors as RFC 9457 problem details | [Problem details](../core/problem-details.md) |
| `openelements.problem-details.type-base` | `https://open-elements.com/problems/spring-services/` | Base URI for problem `type` values | [Problem details](../core/problem-details.md) |
| `openelements.problem-details.include-instance` | `true` | Include the request path as `instance` | [Problem details](../core/problem-details.md) |
| `openelements.info.sbom.enabled` | `true` | Read the CycloneDX SBOM at startup | [Application info](../core/application-info.md) |
| `openelements.info.sbom.location` | empty (autodetect) | Location of the SBOM | [Application info](../core/application-info.md) |
| `audit.retention-days` | `1460` | How long audit log entries are kept | [Audit log](../core/audit-log.md) |
| `translation.api-url` | empty | Endpoint of the translation API | [Translation](../core/translation.md) |
| `translation.api-key` | empty | API key for the translation API (secret) | [Translation](../core/translation.md) |
| `translation.model` | empty | Model used for translation | [Translation](../core/translation.md) |

The core also relies on standard Spring Boot properties, most importantly `spring.datasource.*`
and `spring.security.oauth2.resourceserver.jwt.*`. See [Security](../core/security.md).

## Modules

| Property | Default | Description | Page |
| --- | --- | --- | --- |
| `open-elements.slack.token` | none | Slack bot token (secret) | [Slack](../modules/slack.md) |
| `open-elements.email.from` | none | Sender address | [Email](../modules/email.md) |
| `open-elements.email.from-name` | none | Sender display name | [Email](../modules/email.md) |
| `openelements.mcp.enabled` | `false` | Start the MCP server | [MCP](../modules/mcp.md) |
| `openelements.mcp.server-name` | `MCP Server` | Name reported to MCP clients | [MCP](../modules/mcp.md) |
| `openelements.mcp.server-version` | `0.0.0` | Version reported to MCP clients | [MCP](../modules/mcp.md) |
| `openelements.mcp.default-page-size` | `20` | Default page size of list tools | [MCP](../modules/mcp.md) |
| `openelements.mcp.max-page-size` | `50` | Largest page size a client may request | [MCP](../modules/mcp.md) |
| `openelements.mcp.auth.api-key.enabled` | `true` | Accept API keys on the MCP endpoint | [MCP](../modules/mcp.md) |
| `openelements.mcp.auth.oidc.enabled` | `false` | Reserved; currently has no effect | [MCP](../modules/mcp.md) |
| `openelements.meilisearch.enabled` | `false` | Enable full-text search | [Search](../modules/search.md) |
| `openelements.meilisearch.host` | none | Meilisearch URL, required when enabled | [Search](../modules/search.md) |
| `openelements.meilisearch.master-key` | none | Meilisearch master key (secret) | [Search](../modules/search.md) |
| `openelements.meilisearch.index-prefix` | empty | Prefix for all index names | [Search](../modules/search.md) |
| `openelements.meilisearch.request-timeout` | `5s` | Bound but currently not applied to requests | [Search](../modules/search.md) |
| `openelements.db-backup.enabled` | `false` | Enable the DB-backup client | [DB backup](../modules/db-backup.md) |
| `openelements.db-backup.base-url` | none | Sidecar URL, required when enabled | [DB backup](../modules/db-backup.md) |
| `openelements.db-backup.api-token` | none | Sidecar API token (secret) | [DB backup](../modules/db-backup.md) |
| `openelements.db-backup.request-timeout` | `30s` | Bound but currently not applied to requests | [DB backup](../modules/db-backup.md) |
| `openelements.scim.token` | none | Bearer token for SCIM clients (secret); setting it enables SCIM | [SCIM](../modules/scim.md) |
| `openelements.storage.type` | none | `s3`, `file` or `memory`; setting it enables the object store | [Object storage](../modules/storage.md) |
| `openelements.storage.s3.endpoint` | none | S3 endpoint, required for `s3` | [Object storage](../modules/storage.md) |
| `openelements.storage.s3.region` | `us-east-1` | S3 region | [Object storage](../modules/storage.md) |
| `openelements.storage.s3.bucket` | none | Bucket, required for `s3` | [Object storage](../modules/storage.md) |
| `openelements.storage.s3.access-key` | none | Access key, required for `s3` (secret) | [Object storage](../modules/storage.md) |
| `openelements.storage.s3.secret-key` | none | Secret key, required for `s3` (secret) | [Object storage](../modules/storage.md) |
| `openelements.storage.file.root` | none | Root directory, required for `file` | [Object storage](../modules/storage.md) |
| `openelements.altcha.enabled` | `false` | Enable bot protection | [Bot protection](../modules/altcha.md) |
| `openelements.altcha.hmac-key` | none | Signing key, at least 32 characters, required when enabled (secret) | [Bot protection](../modules/altcha.md) |
| `openelements.altcha.challenge-path` | `/api/altcha/challenge` | Path that serves challenges | [Bot protection](../modules/altcha.md) |
| `openelements.altcha.expires` | `PT10M` | How long a challenge stays valid | [Bot protection](../modules/altcha.md) |
| `openelements.altcha.cost` | `5000` | PBKDF2 iterations per attempt | [Bot protection](../modules/altcha.md) |
| `openelements.altcha.key-prefix-length` | `2` | Key prefix length of the challenge | [Bot protection](../modules/altcha.md) |

The email module also needs Spring Boot's mail properties (`spring.mail.host` and so on).

The tenant module has no properties of its own.
