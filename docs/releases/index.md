# Upgrade guides

Each release that changes something for applications using the library comes with an upgrade guide.
A guide lists every breaking change, the database migration SQL to apply (if any), and the steps
to move an application from the previous version.

!!! tip "Written to be handed to a coding agent"

    Each guide is written as a self-contained prompt: you can give it to a coding agent such as
    Claude Code, running inside your application's repository, and let it carry out the upgrade.
    They read just as well as a manual checklist.

## Picking the right guide

Upgrade one step at a time. To go from 1.2.0 to 2.0.0, apply the 1.3, 1.3.1, 1.4 and 2.0 guides in
that order.

| Guide                                                                                                          | From → to      | Highlights                                                                                                                                              |
| -------------------------------------------------------------------------------------------------------------- | -------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| [2.0](upgrade-to-2.0.md)                                                                                       | 1.4.0 → 2.0.0  | Spring Boot 4.1 and Java 25, Jackson 3, RFC 9457 problem details on by default, webhook `timestamp` as ISO-8601 string, previous state on update events |
| [1.4](upgrade-to-1.4.md)                                                                                       | 1.3.x → 1.4.0  | SCIM Users provider, tenancy moved to `spring-services-tenant`, `AuthService.getRoles()`, `ApplicationInfoService`, `DbHealthService`                   |
| [1.3.1](upgrade-to-1.3.1.md)                                                                                   | 1.3.0 → 1.3.1  | Version bump only (POM metadata fix)                                                                                                                    |
| [1.3](upgrade-to-1.3.md)                                                                                       | 1.2.0 → 1.3.0  | Split into modules; library tables move to the `oe_spring_services` schema                                                                              |
| [1.2](upgrade-to-1.2.md)                                                                                       | 1.1.2 → 1.2.0  | SCIM-ready user model, user deactivation                                                                                                                |
| [1.1.2](upgrade-to-1.1.2.md)                                                                                   | 1.1.1 → 1.1.2  | Version bump only                                                                                                                                       |
| [1.1.1](upgrade-to-1.1.1.md)                                                                                   | 1.1.0 → 1.1.1  | Version bump only                                                                                                                                       |
| [1.1](upgrade-to-1.1.md)                                                                                       | 1.0.x → 1.1.0  | Security configuration cleanup, `Optional<UserInformation>`                                                                                             |
| [1.0](upgrade-to-1.0.md)                                                                                       | 0.17.x → 1.0.0 | First stable release: DB-backup client, settings lookup fix                                                                                             |
| [0.17](upgrade-to-0.17.md), [0.16](upgrade-to-0.16.md), [0.15](upgrade-to-0.15.md), [0.14](upgrade-to-0.14.md) | 0.x            | Pre-1.0 releases                                                                                                                                        |

## Version support

| spring-services | Spring Boot | Java |
| --------------- | ----------- | ---- |
| 2.x             | 4.1         | 25   |
| 1.x             | 3.5         | 21   |
