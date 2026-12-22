# Project layout

The build is a Maven reactor. `spring-services` (the parent, packaging `pom`) aggregates the
modules below. All classes live under `com.openelements.spring.base.*`, whichever module ships them.

```text
spring-services/                 reactor parent (packaging=pom)
├── spring-services-core         entities, the single persistence unit and the features every
│                                application gets:
│                                  data/      generic CRUD abstractions
│                                  events/    lifecycle events
│                                  security/  filter chains, JWT converter, AuthService, roles
│                                  problem/   RFC 9457 problem details
│                                  trace/     trace ID filter
│                                  info/      application build and SBOM info
│                                  services/  apikey, apitoken, audit, comment, settings, system,
│                                             tag, translation, user, webhook
├── spring-services-slack        Slack messaging (slack-api-client)
├── spring-services-email        SMTP email (spring-boot-starter-mail)
├── spring-services-mcp          MCP server (MCP SDK)
├── spring-services-search       Meilisearch full-text search (RestClient, no extra dependency)
├── spring-services-dbbackup     client for the db-backup sidecar (RestClient, no extra dependency)
├── spring-services-scim         SCIM 2.0 provider
├── spring-services-tenant       row-level multi-tenancy
├── spring-services-storage      object store: S3, file system, in memory
├── spring-services-altcha       ALTCHA bot protection
├── spring-services-all          everything bundle (depends on all modules, no code of its own)
└── spring-services-bom          bill of materials for lockstep versions
```

## Auto-configuration

Each module registers its configuration through
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

- Modules with a heavy third-party dependency are guarded by `@ConditionalOnClass`, so they activate
    when present and never drag their dependency into an application that leaves them out.
- Modules that talk to an external system or change the security setup additionally require a
    property (`enabled=true`, a token, or a type) before they register any bean.
- `spring-services-storage` cannot rely on the classpath: its three `ObjectStore` implementations
    are always present together. `openelements.storage.type` makes the choice explicit, and an
    application that declares its own `ObjectStore` bean overrides it.

## Other directories

| Path             | Contents                                                                                |
| ---------------- | --------------------------------------------------------------------------------------- |
| `docs/`          | This documentation site (published)                                                     |
| `docs/releases/` | Upgrade guides, one per release (published)                                             |
| `docs/specs/`    | Specifications, one folder per change, indexed in `docs/specs/INDEX.md` (not published) |
| `docs/TODO.md`   | Work deliberately deferred from a specification (not published)                         |
| `docs/ideas/`    | Early ideas (not published)                                                             |
| `release.sh`     | Release script, see [Release process](release-process.md)                               |
| `zensical.toml`  | Documentation site configuration, see [Documentation](documentation.md)                 |

## Development workflow

Changes are spec-driven: each change gets a folder under `docs/specs/` with a `design.md` and a
`behaviors.md` before it is implemented. Read `docs/specs/INDEX.md` to see which specifications
exist and their status.
