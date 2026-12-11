# Application Info

`ApplicationInfoService` answers "which build is running, and what is it made of?": the artifact
coordinates, the Git commit, and a parsed CycloneDX SBOM. It reads files your build produces and
exposes them as immutable records. The library adds no endpoint; you decide where and to whom the
information is shown.

## How it works

The service is contributed by its own auto-configuration, `ApplicationInfoAutoConfiguration`. It
does not depend on JPA and works in applications without a database. If you declare your own
`ApplicationInfoService` bean, the library's default backs off.

All inputs are read once at startup and cached:

| Field | Source | Notes |
| --- | --- | --- |
| `group`, `artifact`, `version`, `name` | `META-INF/build-info.properties`, via Spring Boot's `BuildProperties` | |
| `git` | `git.properties` on the classpath root, via Spring Boot's `GitProperties` | Takes precedence. |
| `git.commitId` (fallback) | `build.commit` in `build-info.properties` | Used only when `git.properties` has no commit, for example in container builds without `.git`. |
| `sbom` | A CycloneDX JSON file on the classpath | See [SBOM location](#sbom-location). |

Nothing ever fails startup. A build without any of these files yields an `ApplicationInfo` whose
fields are all `null`. An SBOM that cannot be parsed, or that is not CycloneDX, yields no SBOM and
one `WARN` log line.

There is deliberately no build timestamp. With reproducible builds it is a fixed value and says
nothing about your deployment; use `git().commitTime()` instead.

## Usage

```java
@RestController
@RequestMapping("/api/admin")
public class InfoController {

  private final ApplicationInfoService applicationInfoService;

  public InfoController(ApplicationInfoService applicationInfoService) {
    this.applicationInfoService = applicationInfoService;
  }

  @GetMapping("/info")
  public ApplicationInfo info() {
    return applicationInfoService.getApplicationInfo();
  }

  @GetMapping("/sbom")
  public ResponseEntity<SbomDocument> sbom() {
    return ResponseEntity.of(applicationInfoService.findSbom());
  }
}
```

| Method | Returns |
| --- | --- |
| `ApplicationInfo getApplicationInfo()` | Coordinates, `GitInfo` and an `SbomSummary`. Never `null`; missing fields are `null`. |
| `Optional<SbomDocument> findSbom()` | The summary plus the full component list. Empty if no SBOM was found, it could not be parsed, or SBOM reading is disabled. |

The model (package `com.openelements.spring.base.info`):

- **`ApplicationInfo`** — `group`, `artifact`, `version`, `name`, `git`, `sbom`.
- **`GitInfo`** — `commitId`, `shortCommitId` (7 characters unless `git.properties` provides one),
  `branch`, `tag`, `dirty` (`Boolean`, `null` if unknown), `commitTime`. `git` is `null` when no
  commit is known.
- **`SbomSummary`** — `bomFormat`, `specVersion`, `serialNumber`, `application` (the
  `metadata.component`), `componentCount`, `licenses` (sorted, distinct union of all component
  licenses).
- **`SbomDocument`** — `summary` and `components`.
- **`SbomComponent`** — `group`, `name`, `version`, `type`, `purl`, `licenses` (each license as SPDX
  id, else name, else expression).

The SBOM's dependency graph is not parsed, so components are not split into direct and transitive
dependencies.

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `openelements.info.sbom.enabled` | `true` | Set to `false` to never read an SBOM. Coordinates and Git info still work. |
| `openelements.info.sbom.location` | _(empty)_ | Explicit Spring resource location, for example `classpath:custom/bom.json` or `file:/etc/app/sbom.json`. Empty means autodetect. |

### SBOM location

When `location` is empty, the first existing resource of these wins (the same order as Spring
Boot's SBOM endpoint):

1. `classpath:META-INF/sbom/bom.json`
2. `classpath:META-INF/sbom/application.cdx.json`
3. `classpath:META-INF/native-image/sbom.json`

## Producing the inputs

A default Maven build produces none of these files. Add the following to your **application** POM
(not to a shared parent used by libraries):

```xml
<!-- build-info.properties, with the commit as fallback for builds without .git -->
<plugin>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-maven-plugin</artifactId>
    <executions>
        <execution>
            <id>build-info</id>
            <goals><goal>build-info</goal></goals>
            <configuration>
                <additionalProperties>
                    <commit>${env.GIT_COMMIT}</commit>
                </additionalProperties>
            </configuration>
        </execution>
    </executions>
</plugin>

<!-- git.properties, where .git exists -->
<plugin>
    <groupId>io.github.git-commit-id</groupId>
    <artifactId>git-commit-id-maven-plugin</artifactId>
    <configuration>
        <generateGitPropertiesFile>true</generateGitPropertiesFile>
    </configuration>
</plugin>

<!-- SBOM inside the jar -->
<plugin>
    <groupId>org.cyclonedx</groupId>
    <artifactId>cyclonedx-maven-plugin</artifactId>
    <configuration>
        <outputDirectory>${project.build.outputDirectory}/META-INF/sbom</outputDirectory>
        <outputName>application.cdx</outputName>
    </configuration>
</plugin>
```

The CycloneDX plugin also needs an execution of its `makeBom` goal; the Open Elements `java-parent`
runs it in its `full-build` profile. Spring Boot reads `git.properties` from the classpath root, not
from `META-INF`. In a Docker build without `.git`, pass the commit in, for example
`./mvnw -B package -Denv.GIT_COMMIT=$GIT_COMMIT`.

## Caveats

!!! warning "Do not expose the SBOM publicly"
    An SBOM lists every dependency with its exact version, which tells an attacker your patch
    level. Put any endpoint that returns `findSbom()` or `ApplicationInfo` behind the same
    authorization as your other administrative data. See [Security](security.md).

- The values describe the classpath at startup, not live state.
- `build-info.properties`, `git.properties` and `META-INF/sbom/*` are single-slot classpath
  resources: if several jars contain one, only the first is read. Generate them only in the
  application, never in libraries.
- The service returns the parsed view only, not the raw SBOM file.
