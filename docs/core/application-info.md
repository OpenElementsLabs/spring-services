# Application info

`ApplicationInfoService` answers two questions about your running application: **which build is this**, and **what is it made
of?** It gives you the version, the Git commit and the list of all dependencies (the SBOM, a "software bill of materials"),
for example for an "About" page or for support requests.

## Quick start

### 1. Show the information

Inject the service and return what you need. The library ships no endpoint, so you decide who may see it:

```java
@RestController
@RequestMapping("/api/admin")
@RequiresAppAdmin
public class InfoController {

    private final ApplicationInfoService info;

    public InfoController(ApplicationInfoService info) {
        this.info = info;
    }

    @GetMapping("/info")
    public ApplicationInfo info() {
        return info.getApplicationInfo();
    }

    @GetMapping("/sbom")
    public ResponseEntity<SbomDocument> sbom() {
        return ResponseEntity.of(info.findSbom()); // 404 if there is none
    }
}
```

At this point every field is `null`, because a normal Maven build doesn't record the information. The next step changes that.

### 2. Record the information in your build

Add these plugins to the POM of your **application**. Each one is optional and fills in one part:

```xml
<build>
    <plugins>
        <!-- group, artifact, version, name -->
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
            <executions>
                <execution>
                    <goals><goal>build-info</goal></goals>
                </execution>
            </executions>
        </plugin>

        <!-- Git commit, branch, tag -->
        <plugin>
            <groupId>io.github.git-commit-id</groupId>
            <artifactId>git-commit-id-maven-plugin</artifactId>
            <executions>
                <execution>
                    <goals><goal>revision</goal></goals>
                </execution>
            </executions>
            <configuration>
                <generateGitPropertiesFile>true</generateGitPropertiesFile>
            </configuration>
        </plugin>

        <!-- SBOM -->
        <plugin>
            <groupId>org.cyclonedx</groupId>
            <artifactId>cyclonedx-maven-plugin</artifactId>
            <executions>
                <execution>
                    <phase>generate-resources</phase>
                    <goals><goal>makeBom</goal></goals>
                </execution>
            </executions>
            <configuration>
                <outputFormat>json</outputFormat>
                <outputDirectory>${project.build.outputDirectory}/META-INF/sbom</outputDirectory>
                <outputName>application.cdx</outputName>
            </configuration>
        </plugin>
    </plugins>
</build>
```

If your parent POM doesn't manage the versions of these plugins, add a `<version>` to each.

### 3. Building without Git

Container builds often have no `.git` folder. Pass the commit in yourself, and let the first plugin record it:

```xml
<configuration>
    <additionalProperties>
        <commit>${env.GIT_COMMIT}</commit>
    </additionalProperties>
</configuration>
```

This belongs inside the `<execution>` of the `spring-boot-maven-plugin`. Then build with the environment variable
`GIT_COMMIT` set.

If you also use the `git-commit-id-maven-plugin`, add `<failOnNoGitDirectory>false</failOnNoGitDirectory>` to its
configuration. Otherwise it stops a build that has no `.git` folder.

## How it works

The service reads the files your build created once, at startup:

| Information                    | Read from                                                                                                                         |
| ------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| Group, artifact, version, name | `META-INF/build-info.properties`                                                                                                  |
| Git information                | `git.properties`; if that has no commit, `build.commit` and `build.commit.time` in `build-info.properties`                        |
| SBOM                           | The first of these that exists: `META-INF/sbom/bom.json`, `META-INF/sbom/application.cdx.json`, `META-INF/native-image/sbom.json` |

Missing files never cause an error; the fields are `null`. An SBOM that can't be read, or that isn't in CycloneDX JSON format, is
ignored with a warning in the log.

The service needs no database. To replace it, declare your own `ApplicationInfoService` bean.

## Configuration

| Property                          | Default | Description                                                                                                                           |
| --------------------------------- | ------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| `openelements.info.sbom.enabled`  | `true`  | `false` skips the SBOM. Everything else still works.                                                                                  |
| `openelements.info.sbom.location` | empty   | Where the SBOM is, for example `classpath:custom/bom.json` or `file:/etc/app/sbom.json`. Empty means the three standard places above. |

## API reference

Package: `com.openelements.spring.base.info`

### `ApplicationInfoService`

| Method                 | Returns                                                |
| ---------------------- | ------------------------------------------------------ |
| `getApplicationInfo()` | `ApplicationInfo`; never `null`, but its fields can be |
| `findSbom()`           | `Optional<SbomDocument>` with every dependency         |

### Records

| Record            | Components                                                                                                    |
| ----------------- | ------------------------------------------------------------------------------------------------------------- |
| `ApplicationInfo` | `group`, `artifact`, `version`, `name`, `git`, `sbom` (a summary)                                             |
| `GitInfo`         | `commitId`, `shortCommitId`, `branch`, `tag`, `dirty`, `commitTime`                                           |
| `SbomSummary`     | `bomFormat`, `specVersion`, `serialNumber`, `application`, `componentCount`, `licenses` (all licenses in use) |
| `SbomDocument`    | `summary`, `components`                                                                                       |
| `SbomComponent`   | `group`, `name`, `version`, `type`, `purl`, `licenses`                                                        |

## Caveats

**Don't make the SBOM public**: It lists every library with its exact version, which tells an attacker what to look for.
`ApplicationInfo` contains your version and commit. Restrict both to administrators, as the example does.

**Only add the plugins to applications**: The files have fixed names. If a library contains them too, the service may read the
library's file instead of yours.

**There's no build time**: With reproducible builds, it's a fixed value that says nothing about your build. Use
`git().commitTime()` instead.

**Direct and indirect dependencies aren't told apart**: `components` is a flat list.
