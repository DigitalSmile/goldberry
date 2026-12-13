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

Run the [release checks](verification.md#release-checks) on the candidate
revision.

Keep the changelog section under `Unreleased` while preparing the release.
When cutting the release, promote the section to its version and date,
update the install coordinates and the preview announcement. The landing
page reads its version from the numbered changelog heading.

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
| `goldberry-gradle-plugin` and both plugin markers — `-SNAPSHOT` | Central snapshots, with the matching toolkit and weaver | the same Snapshot workflow |
| Released libraries, BOM, umbrella, `goldberry-gradle-plugin` and its marker publications | Maven Central | a `v*` tag (`release.yml`) |
| `goldberry-natives` classifiers `linux-x64`, `linux-aarch64`, `macos-aarch64`, `windows-x64` | beside `goldberry-natives` | with it |
| `goldberry-media` classifiers `natives-<target>` | beside `goldberry-media` | with it |
| `goldberry-vector` classifiers `natives-<target>` | beside `goldberry-vector` | with it |
| `goldberry-<version>-<target>-<linkage>.zip` and `SHA256SUMS` | GitHub Release draft and the `goldberry-native-release` workflow artifact | Tag pushes attach the files. Release dispatch rehearses the workflow without attaching them. |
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

### Gradle plugin publication

The `:native:gradle-plugin` project stages
`dev.goldberry:goldberry-gradle-plugin` with the `dev.goldberry.application`
and `dev.goldberry.weave` markers for the same version. The publication
rehearsal checks both marker POMs and the implementation's descriptors,
sources and Javadoc in the staged Maven repository. It also resolves the
markers through `pluginManagement` in clean Groovy and Kotlin consumers.
[Plugin acceptance](verification.md#gradle-application-and-ide-plugin-acceptance)

After the Snapshot workflow uploads the candidate, run the
[standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
with a fresh `GRADLE_USER_HOME` and set `goldberry.repository` to the Central
snapshots repository. Check both DSLs with `run --args=--smoke test` and
resolve the weave marker at the same version from an existing weave-only
build. Repeat after the numbered version is published using Maven Central
in both repository blocks. [Publication milestone](gradle-plugin-plan.md#publish-goldberry-gradle-plugin)

### Native release archives

The [Publish workflow](../.github/workflows/publish.yml) requests static
builds on release tags and release rehearsals. The native jobs use the
same objects as the shared libraries. They merge the static dependencies
and a private lookup table, link a probe, resolve each export including
data, check a missing name and call the ABI function through the table
before uploading each archive separately.
The existing classifier JARs continue to contain shared libraries.
When changing system dependencies, update the probe, ZIP manifest and
Native Image linker together. Run the Linux probe on glibc 2.28. A
newer host can resolve calls that still need `-lrt` on the release runner.

| Target | Dynamic | Static |
|---|---|---|
| `linux-x64` | Yes | Yes |
| `linux-aarch64` | Yes | Yes |
| `macos-aarch64` | Yes | Yes |
| `windows-x64` | Yes | Pending MSVC-compatible Media and Vector builds |

The Maven runner assembles all seven ZIPs and verifies them through the
application plugin before uploading to Central. The signed plugin JAR
carries the same `SHA256SUMS` as the workflow artifact. A tag run
attaches the ZIPs and manifest only after both the publication and draft
jobs succeed. Check the [release files](verification.md#native-distribution-acceptance)
before making the draft public. A draft upload failure blocks the bump.
If Central already has the deployment, rerun only the failed handoff.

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

1. **Complete the [release checks](verification.md#release-checks).**
2. **Write the release's section of `CHANGELOG.md`.** Rename `## Unreleased` to
   `## <version> — <date>`, or write the section if there is none. It is the body of
   the GitHub Release, through `.github/release-notes.md`, and
   `./gradlew -q :core:releaseNotes` shows what it will be. Move the coordinates
   in the README and in the guide's *Installing* and *Your first Java
   application* to the version in the same commit.
3. **Tag the commit that declares the version.** Put the release commit on the
   default branch before pushing its tag so the version-bump job sees the
   same release line.
   ```sh
   goldberry_line=$(sed -n 's/^goldberryVersion=//p' gradle.properties)
   git tag -a "v$goldberry_line" -m "Goldberry $goldberry_line"
   git push origin "v$goldberry_line"
   ```
   `release.yml` publishes to a Portal deployment and opens the tag's GitHub
   Release as a **draft** with the notes. Verify its seven
   [native archive ZIPs and checksums](#native-release-archives).
   `showcase.yml` builds the native images
   and attaches them on the tag push. A manually dispatched Showcase run
   provides its executables as workflow artifacts.
4. **Publish in the Portal** (Deployments → the deployment → *Publish*), unless
   `CENTRAL_AUTO_RELEASE` is on. Central takes a few minutes to an hour to sync.
   Then **publish the draft GitHub Release**, so the binaries and the artifacts
   appear together.
5. **Merge the bump.** After a successful release whose tag matches the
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

[Wrapper and release checks](verification.md#release-checks)

For a full packaging rehearsal, stage the real CI files under the four
target directories (`linux-x64`, `linux-aarch64`, `macos-aarch64`,
`windows-x64`). The desktop directory for each target holds the toolkit
library and the web-view shim. The Media and Vector directories each hold
their own library and layout stamp. Stage the litehtml adapter in its HTML
target directory.

To include the release ZIPs, download the separate static artifacts from
the same workflow run into `static-artifacts/<module>-static-<target>/`
for `core`, `webview`, `media`, `vector` and `html`. Pass
`-Pgoldberry.staticArtifactsDir=/path/to/static-artifacts` to each Gradle
invocation that packages the plugin. With all five input directories set,
run `:native:gradle-plugin:nativeReleaseArchives :native:gradle-plugin:test
--tests '*NativeReleaseArchivesTest'` before staging the Maven repository.
The [ZIPs and manifest](gradle-plugin-progress.md#local-zip-format) are
written to `native/gradle-plugin/build/native-release/`.

```sh
goldberry_rehearsal=$(mktemp -d)
./gradlew publishToMavenLocal -Dmaven.repo.local="$goldberry_rehearsal/maven" \
    -Pgoldberry.skipNative=true \
    -Pgoldberry.artifactsDir=/path/to/desktop-artifacts \
    -Pgoldberry.media.artifactsDir=/path/to/media-artifacts \
    -Pgoldberry.vector.artifactsDir=/path/to/vector-artifacts \
    -Pgoldberry.html.artifactsDir=/path/to/html-artifacts
./gradlew :native:gradle-plugin:test -Pgoldberry.skipNative=true \
    -Pgoldberry.consumer.repository="$goldberry_rehearsal/maven" \
    --tests '*PublishedPluginArtifactsTest' \
    --tests '*PublishedApplicationPluginTest.counterRunsFromPublishedArtifacts' \
    --tests '*PublishedApplicationPluginTest.publishedMarkersWeaveLibraries' \
    --tests '*PublishedApplicationPluginTest.legacyApplicationKeepsItsOwnArgumentsAndDependencies'
```

This checks local packaging after the platform suites have tested the real
libraries. The [Publish workflow](../.github/workflows/publish.yml) stages
the same files and runs these consumer checks on a dispatch rehearsal.
