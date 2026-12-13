# Installation

Releases are published to Maven Central under the group `com.open-elements`. All modules share one
version number and are released together.

!!! note "Depend on a module, not on `spring-services`"
    `com.open-elements:spring-services` is the parent POM of the build and contains no classes.
    Adding it as a dependency gives you nothing. Depend on `spring-services-all` or on individual
    modules instead.
 

## Add everything at once

`spring-services-all` contains the core and every optional module:

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-all</artifactId>
    <version><!-- latest released version --></version>
</dependency>
```

Optional modules that need configuration (search, DB backup, SCIM, object storage, bot protection,
MCP) stay inactive until you configure them, so pulling everything in does not change your
application's behaviour on its own.

## Add only the modules you need

Import the bill of materials once, then declare `spring-services-core` and the modules you want
without versions:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.open-elements</groupId>
            <artifactId>spring-services-bom</artifactId>
            <version><!-- latest released version --></version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <!-- Always required -->
    <dependency>
        <groupId>com.open-elements</groupId>
        <artifactId>spring-services-core</artifactId>
    </dependency>

    <!-- Optional: add the modules you need -->
    <dependency>
        <groupId>com.open-elements</groupId>
        <artifactId>spring-services-slack</artifactId>
    </dependency>
</dependencies>
```

!!! info "The BOM covers spring-services modules only"
    Versions for Spring Boot and its dependencies still come from your Spring Boot parent or the
    Spring Boot BOM. The spring-services BOM doesn't override them.

### Available modules

| Module                          | Adds                                          |
|---------------------------------|-----------------------------------------------|
| `spring-services-slack`         | Slack messaging and Slack Events API          |
| `spring-services-matrix`        | Notifications to Matrix rooms                 |
| `spring-services-email`         | Sending email over SMTP                       |
| `spring-services-mcp`           | Model Context Protocol (MCP) server           |
| `spring-services-search`        | Full-text search backed by Meilisearch        |
| `spring-services-dbbackup`      | Database backups                              |
| `spring-services-scim`          | SCIM user provisioning                        |
| `spring-services-tenant`        | Row-level multi-tenancy                       |
| `spring-services-storage`       | Object storage (S3, file system, in-memory)   |
| `spring-services-altcha`        | Bot protection with ALTCHA                    |
| `spring-services-server-events` | Server-to-browser messaging over HTTP streams |

Each module brings in its own third-party libraries and `spring-services-core`, so you never
declare them yourself. If you leave a module out, its libraries stay out of your application too.

## Snapshot builds

Every push to `main` publishes a new `-SNAPSHOT` build to the Sonatype Central Portal snapshot
repository. Use one to try a fix or feature before it's released.

!!! warning
    Snapshot builds can change or break between pushes. Don't use them in production.

```xml
<repositories>
    <repository>
        <id>central-portal-snapshots</id>
        <name>Central Portal Snapshots</name>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <releases><enabled>false</enabled></releases>
        <snapshots><enabled>true</enabled></snapshots>
    </repository>
</repositories>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.open-elements</groupId>
            <artifactId>spring-services-bom</artifactId>
            <version><!-- snapshot version --></version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

Only snapshots are resolved from this repository. Released versions keep coming from Maven Central.

## Next step

Continue with the [quick start](quick-start.md).
