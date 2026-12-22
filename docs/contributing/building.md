# Building

The library is a Maven multi-module build. The Maven Wrapper is checked in, so you only need a JDK.

## Prerequisites

- Java 25 (CI uses Eclipse Temurin)
- Docker, for the integration tests, which start PostgreSQL with Testcontainers

## Commands

```bash
./mvnw clean verify                # build all modules and run the tests
./mvnw spotless:apply              # format the code (Google Java Format)
./mvnw spotless:check              # check the formatting
./mvnw -Pfull-build clean verify   # release-equivalent build, see below
```

`-Pfull-build` is the build the release uses. Besides the tests, it produces the Javadoc jar, the
sources jar and the CycloneDX SBOM. CI runs it on every pull request with
`-Dmaven.javadoc.failOnWarnings=true`, so a Javadoc warning fails the build. Run it locally before
opening a pull request that touches public API or Javadoc.

## What CI checks on a pull request

The `build.yml` workflow runs on every pull request to `main`:

1. **POM check against the Maven Central rules.** The same PomChecker rules JReleaser applies during
    a release, so a POM that Maven Central would reject fails the pull request instead of the
    release:

    ```bash
    ./mvnw -B org.kordamp.maven:pomchecker-maven-plugin:check-maven-central \
        -Dchecker.release=false -Dchecker.fail.on.warning=true
    ```

1. **Full build and tests** with `-Pfull-build` and Javadoc warnings as errors.

The `docs.yml` workflow builds this documentation site on every pull request as well; see
[Documentation](documentation.md).

## Dependency rules

The build enforces a few rules through the Maven Enforcer plugin. One worth knowing: Jackson 2 is
banned at runtime. The library uses Jackson 3 (`tools.jackson.*`) only.

The parent POM, `com.open-elements:java-parent`, pins plugin versions and fixes
`project.build.outputTimestamp` so that builds are reproducible. Do not add plugin versions in this
repository's POMs when the parent already manages them.
