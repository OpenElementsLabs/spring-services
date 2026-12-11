# Installation

Releases are published to Maven Central under the group `com.open-elements`. All modules share one
version number and are released together.

!!! note "Depend on a module, not on `spring-services`"
    The bare `com.open-elements:spring-services` coordinate is the parent of the build: a `pom`
    without any classes. Depend on `spring-services-all` or on individual modules instead.

## Everything at once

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

## Only the modules you need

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
    <dependency>
        <groupId>com.open-elements</groupId>
        <artifactId>spring-services-core</artifactId>
    </dependency>
    <dependency>
        <groupId>com.open-elements</groupId>
        <artifactId>spring-services-slack</artifactId>
    </dependency>
</dependencies>
```

The BOM manages the spring-services modules only. Spring Boot's own dependency versions come from
your Spring Boot setup.

Available modules: `spring-services-slack`, `spring-services-email`, `spring-services-mcp`,
`spring-services-search`, `spring-services-dbbackup`, `spring-services-scim`,
`spring-services-tenant`, `spring-services-storage` and `spring-services-altcha`. Each one pulls in
only the third-party dependency it needs, so leaving a module out keeps that dependency out of your
application.

## Snapshot builds

Every push to `main` publishes a `-SNAPSHOT` build to the Sonatype Central Portal snapshot
repository. To use one, add the repository; releases keep coming from Maven Central:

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
```

## Next step

Continue with the [quick start](quick-start.md).
