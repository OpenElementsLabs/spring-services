# Release process

Releases go to Maven Central through JReleaser, run by GitHub Actions. You never deploy from your
own machine: no local GPG key or Maven Central credentials are needed to cut a release.

## Snapshots

Every push to `main` runs the `snapshot.yml` workflow. It builds the project, runs all tests and
publishes a `-SNAPSHOT` build to the Sonatype Central Portal snapshot repository at
`https://central.sonatype.com/repository/maven-snapshots/`.

Publishing only happens when the POM version ends in `-SNAPSHOT`. The short-lived release-version
commit that `release.sh` pushes to `main` is skipped cleanly rather than failed. Feature branches
only run the build workflow.

## Cutting a release

```bash
./release.sh <release-version> <next-snapshot-version>

# for example
./release.sh 2.1.0 2.2.0-SNAPSHOT
```

The script:

1. Sets the version of every module to the release version.
1. Runs `./mvnw -Pfull-build clean verify`, the same build the release workflow runs, so a broken
    Javadoc link, a missing sources jar or an SBOM failure stops the release before anything is
    pushed.
1. Validates every POM against the Maven Central rules with PomChecker.
1. Generates the upgrade guide for the release under `docs/releases/` with Claude Code. This step is
    best effort: without the `claude` CLI it logs a warning and continues.
1. Commits and pushes the release version, including the generated guide.
1. Creates and pushes the tag `v<release-version>`. **This triggers the `release.yml` workflow.**
1. Sets the next snapshot version, commits and pushes it.

The script stops at the first failing step. If something fails after the tag was pushed, re-run the
release workflow from the **Actions** tab.

The `release.yml` workflow checks that the POM version matches the tag, builds and signs the
artifacts, uploads them to Maven Central and creates a GitHub release with a changelog.

!!! note "After the release"

    Review the generated upgrade guide and add a row for it to
    [the upgrade guide index](../releases/index.md) (`docs/releases/index.md`), so it appears on
    the documentation site.

## One-time setup

The workflow reads its credentials from GitHub Actions secrets, configured under
**Settings → Secrets and variables → Actions**:

| Secret                   | Description                                                             |
| ------------------------ | ----------------------------------------------------------------------- |
| `MAVEN_CENTRAL_USERNAME` | Maven Central portal token user                                         |
| `MAVEN_CENTRAL_PASSWORD` | Maven Central portal token                                              |
| `GPG_PASSPHRASE`         | Passphrase of the signing key                                           |
| `GPG_PUBLIC_KEY`         | Public key, ASCII-armored (`gpg --armor --export <KEY_ID>`)             |
| `GPG_SECRET_KEY`         | Private key, ASCII-armored (`gpg --armor --export-secret-key <KEY_ID>`) |

`GITHUB_TOKEN` is provided by Actions automatically.
