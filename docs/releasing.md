# Releasing

How Goldberry is versioned, published and released. The reasoning is in
[ADR-0333](../book/src/adr/0333-a-version-is-a-year-and-a-count.md) (versions),
[ADR-0334](../book/src/adr/0334-central-is-fed-once-per-run.md) (Maven Central),
[ADR-0510](../book/src/adr/0510-publish-under-dev-goldberry.md) (the `dev.goldberry` group) and
[ADR-0336](../book/src/adr/0336-one-dependency-to-start-from-and-a-bom-to-line-up-the-rest.md)
(the BOM and the umbrella) and
[ADR-0340](../book/src/adr/0340-the-showcase-is-a-release-artifact-not-a-package.md)
(the native showcase on the GitHub Release); this page is the checklist.

## Preparing a release

Use the [release checklist](../AGENTS.md#preparing-a-release) to compact the
decision log, promote staged guide text, write the changelog and migration
notes, update the landing page, and review source documentation.

Use JDK 25 for doclint and run the book, repository and site checks:

```sh
./gradlew :build-logic:test checkMarkdown javadoc
./gradlew :example:test
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
MDBOOK_OUTPUT__HTML__SITE_URL=/docs/ mdbook build book -d /tmp/goldberry-site/docs
```

The Showcase suite checks the promoted guide against the actual cards and
the shipped search index. Regenerate the index after adding or renaming
a card with `./gradlew :example:test --tests '*SearchIndexTest*' -Dgoldberry.golden.update=true`.

Keep the changelog section under `Unreleased` while preparing the release.
When cutting the release, promote the section to its version and date,
update the install coordinates and the preview announcement, and verify
the generated notes. The landing page reads its version from the numbered
changelog heading.

## Versions

Versions use `YEAR.RELEASE[.PATCH]`, for example `2026.1`, `2026.2` and
`2026.2.1`. The release count starts at 1 each year. The original release of
a line omits the patch component.

`gradle.properties` stores the development line without a suffix. Gradle
appends `-SNAPSHOT` for development builds and requires the matching tag
for release mode.

```sh
goldberry_line=$(sed -n 's/^goldberryVersion=//p' gradle.properties)
./gradlew -q :core:printVersion
./gradlew -q :core:printVersion \
    -Pgoldberry.release=true -Pgoldberry.releaseTag="v$goldberry_line"
```

## Where things go

| What | Where | When |
|---|---|---|
| `goldberry-{common,natives,core,widgets,html,emoji,gpu,media,vector,camera,mic,spell,weaver}`, `goldberry-bom`, `goldberry` — `-SNAPSHOT` | `https://central.sonatype.com/repository/maven-snapshots/` | qualifying pushes to `main` or `master`, and manual dispatch (`snapshot.yml`) |
| Released libraries, BOM, umbrella and Gradle plugin marker | Maven Central | a `v*` tag (`release.yml`) |
| `goldberry-natives` classifiers `linux-x64`, `linux-aarch64`, `macos-aarch64`, `windows-x64` | beside `goldberry-natives` | with it |
| `goldberry-media` classifiers `natives-<target>` | beside `goldberry-media` | with it |
| `goldberry-vector` classifiers `natives-<target>` | beside `goldberry-vector` | with it |
| `goldberry-showcase-native-{linux-x64,macos-aarch64}.tar.gz`, `goldberry-showcase-native-windows-x64.exe` — the showcase as a GraalVM native image | the tag's GitHub Release, created as a draft; also the run's artifacts | a `v*` tag (`showcase.yml`); a manual run builds them as artifacts only |

The BOM constrains all published library versions. The umbrella
`dev.goldberry:goldberry` depends on the base libraries. Consumer builds add
the native classifiers for their deployment platforms. At run time
`NativeLibrary` selects the classifier for the running OS and architecture.
[Gradle and Maven installation](../book/src/getting-started/installing.md)

Register a newly published optional library in `PublishedModules.ALL` with
its full Gradle project path and `Inclusion.OPTIONAL`. Apply
`goldberry.publish` in its build script. The registry feeds the BOM and the
umbrella POM.

## One-time setup

Done by a person, once. Nothing here can be checked from the repository.

1. **Central Portal namespace.** Sign in at <https://central.sonatype.com>, add the
   namespace `dev.goldberry` (Namespaces → *Add Namespace*), and publish the
   verification key it issues as a DNS **TXT** record on `goldberry.dev`. Central
   verifies a reverse-domain namespace from the domain, not from a GitHub account
   (ADR-0510). The old `io.github.digitalsmile` namespace keeps the snapshots
   uploaded before the rename. Nothing is published there any more.
2. **Enable snapshots for the namespace** (Namespaces → the namespace → *Enable
   SNAPSHOTs*). Off by default; without it every snapshot upload is refused.
3. **A user token** (Account → *Generate User Token*). Its two halves are the
   secrets `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD` — not the account
   password.
4. **A signing key.**
   ```sh
   gpg --quick-gen-key "Goldberry <maintainer@example.org>" rsa4096 sign 5y
   gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
   gpg --armor --export-secret-keys <KEY_ID>      # -> secret SIGNING_KEY
   ```
   The passphrase is `SIGNING_KEY_PASSWORD`. Central checks the public key against
   the keyservers, so step two of this item is not optional.
5. **Repository secrets** (Settings → Secrets and variables → Actions):
   `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `SIGNING_KEY`,
   `SIGNING_KEY_PASSWORD`.
6. **Optional variable** `CENTRAL_AUTO_RELEASE=true`, once a few releases have been
   pressed through the Portal by hand. Until then a release stops there as a
   validated deployment.
7. **Settings → Actions → General → "Allow GitHub Actions to create and approve
   pull requests"**, or the bump job pushes its branch and then fails to open the
   pull request on it (ADR-0421).

The GitHub Release needs no setup: the workflow's own `GITHUB_TOKEN` creates the
draft and uploads to it.

Until step 5, snapshot runs rehearse into `mavenLocal` and say so in the run's
summary instead of failing.

## Cutting a release

1. **Rehearse.** Actions → *Release* → *Run workflow* on master. It builds every
   platform and publishes to the runner's `mavenLocal`. Download the
   `goldberry-maven` workflow artifact and verify all four classifiers for the
   desktop, Media and Vector modules. Fix anything red before tagging.
2. **Check the licences**: `./gradlew checkLicenses -Pgoldberry.releaseCheck=true`
   must pass. The release run enforces it. A bumped upstream pin in
   `libs.versions.toml` means re-copying that component's file from the new
   checkout, since the copyright lines are the upstream's. Verify all matching
   native classifier jars and layout stamps.
3. **Write the release's section of `CHANGELOG.md`**: rename `## Unreleased` to
   `## <version> — <date>`, or write the section if there is none. It is the body of
   the GitHub Release, through `.github/release-notes.md`, and
   `./gradlew -q :core:releaseNotes` shows what it will be. Move the coordinates
   in the README and in the guide's *Installing* and *Your first Java
   application* to the version in the same commit; `ReleaseNotesRepositoryTest`
   holds them to the changelog's newest section.
4. **Tag the commit that declares the version.** Put the release commit on the
   default branch before pushing its tag so the version-bump job sees the
   same release line.
   ```sh
   goldberry_line=$(sed -n 's/^goldberryVersion=//p' gradle.properties)
   git tag -a "v$goldberry_line" -m "Goldberry $goldberry_line"
   git push origin "v$goldberry_line"
   ```
   `release.yml` publishes to a Portal deployment and opens the tag's GitHub
   Release as a **draft** with the notes. `showcase.yml` builds the native images
   and attaches them on the tag push. A manually dispatched Showcase run
   provides its executables as workflow artifacts for verification.
5. **Publish in the Portal** (Deployments → the deployment → *Publish*), unless
   `CENTRAL_AUTO_RELEASE` is on. Central takes a few minutes to an hour to sync.
   Then **publish the draft GitHub Release**, so the binaries and the artifacts
   appear together.
6. **Merge the bump.** After a successful release whose tag matches the
   default branch's version, `release.yml` opens a pull request on a
   `bump/<next-version>` branch. Until it merges, master continues
   publishing snapshots of the just-released version. The bump task is
   `./gradlew -q :core:bumpVersion`.
   [Release line decision](../book/src/adr/0421-the-release-line-moves-on-by-itself.md)

## A patch

```sh
git switch -c release/2026.1 v2026.1
# fix, then set goldberryVersion=2026.1.1 -- or `./gradlew -q :core:bumpVersion`,
# which moves a patch line to its next patch rather than to the next release
git tag -a v2026.1.1 -m "Goldberry 2026.1.1" && git push origin release/2026.1 v2026.1.1
```

The snapshot workflow only follows pushes to `main` and `master`.

## Rehearsing locally

After updating the Gradle wrapper, check `./gradlew --version` with a fresh
Gradle user home on JDK 25. Regenerate the wrapper with the published binary
distribution SHA-256 and compare the wrapper JAR with the checksum for the
same release. [Gradle release checksums](https://gradle.org/release-checksums/)

For a full packaging rehearsal, stage the real CI files under the four
target directories (`linux-x64`, `linux-aarch64`, `macos-aarch64`,
`windows-x64`). The desktop directory for each target holds the toolkit
library and the web-view shim. The Media and Vector directories each hold
their own library and layout stamp.

```sh
goldberry_rehearsal=$(mktemp -d)
./gradlew publishToMavenLocal -Dmaven.repo.local="$goldberry_rehearsal/maven" \
    -Pgoldberry.skipNative=true \
    -Pgoldberry.artifactsDir=/path/to/desktop-artifacts \
    -Pgoldberry.media.artifactsDir=/path/to/media-artifacts \
    -Pgoldberry.vector.artifactsDir=/path/to/vector-artifacts
```

This checks local packaging after the platform suites have tested the real
libraries. The [Publish workflow](../.github/workflows/publish.yml) assembles
the same files for a dispatch rehearsal or an upload.
