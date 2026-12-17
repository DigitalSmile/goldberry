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
| `goldberry-gradle-plugin` and the `dev.goldberry.application` marker — `-SNAPSHOT` | Central snapshots, with the matching toolkit and weaver | the same Snapshot workflow |
| Released libraries, BOM, umbrella, `goldberry-gradle-plugin` and its application marker | Maven Central | a `v*` tag (`release.yml`) |
| `dev.goldberry.application` and the released plugin JARs | Gradle Plugin Portal | Manual [tag dispatch](#gradle-plugin-portal) after Central and the GitHub Release are public |
| `goldberry-natives` classifiers `linux-x64`, `linux-aarch64`, `macos-aarch64`, `windows-x64` | beside `goldberry-natives` | with it |
| `goldberry-media` classifiers `natives-<target>` | beside `goldberry-media` | with it |
| `goldberry-vector` classifiers `natives-<target>` | beside `goldberry-vector` | with it |
| `goldberry-<version>-<target>-<linkage>.zip` and `SHA256SUMS` | GitHub Release draft and the `goldberry-native-release` workflow artifact | Tag pushes attach the files. Release dispatch rehearses the workflow without attaching them. |
| `goldberry-engine-<host>.tar.gz`, sources, manifest, checksums and plugin pins | Separate [guest engine draft](#guest-engine-releases) and `goldberry-guest-engine-release` artifact | Only the matching `guest-engine-*` tag can create the draft. |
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
`dev.goldberry:goldberry-gradle-plugin` with one `dev.goldberry.application`
marker. Rehearse in fresh repositories so artifacts from older local
builds cannot affect plugin resolution. Check the marker POM, the single
plugin descriptor, sources and Javadoc. In clean Groovy and Kotlin
consumers, verify that applications launch and libraries weave models.
The standalone weaving ID must fail to resolve at the new version.
[Plugin acceptance](verification.md#gradle-application-and-ide-plugin-acceptance)

After the Snapshot workflow uploads the candidate, run the
[standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
with a fresh `GRADLE_USER_HOME` and set `goldberry.repository` to the Central
snapshots repository. Check both DSLs with `run --args=--smoke test`.
Repeat after the numbered version is published using Maven Central
in both repository blocks. [Publication milestone](gradle-plugin-plan.md#publish-goldberry-gradle-plugin)

### Gradle Plugin Portal

The [Portal workflow](../.github/workflows/plugin-portal.yml) submits only
`dev.goldberry.application`. The [publisher](../native/gradle-plugin/portal/build.gradle)
uses the binary, sources and Javadoc JARs from Maven Central. The
[release rehearsal](#rehearsing-locally) tests a local copy of that handoff
without contacting the publication API.
[Decision](snapshot/adr/0812-the-plugin-portal-reuses-the-central-release.md) ·
[Checks](verification.md#gradle-plugin-portal-rehearsal)

**Set up once**

1. Create a [Plugin Portal account](https://plugins.gradle.org/user/login)
   using a project-controlled address. Review the Portal terms and generate
   a key in **My profile → API keys**. Be ready to demonstrate control of
   `goldberry.dev` with the DNS TXT record supplied by the reviewers.
   [Gradle's publication and approval rules](https://plugins.gradle.org/docs/publish-plugin)
2. Create a GitHub Actions environment named `gradle-plugin-portal`.
   Restrict deployments to protected release tags matching `v*` and set
   required reviewers. Store the key and secret as environment secrets
   `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`. They are separate
   from the Maven Central credentials and signing key.

**For each authorized release**

1. Finish [cutting the release](#cutting-a-release). Wait for public Maven
   Central resolution and the published GitHub Release with `SHA256SUMS`.
   Confirm that the release tag contains this workflow, and that the
   [plugin README](../native/gradle-plugin/README.md) and source links
   are public. The workflow must also be on the default branch.
2. Select the exact release tag. The following dispatch uses the checked
   out line as an example. Run from the release checkout, since the default
   branch may already be on the next line.

   ```sh
   tag="v$(sed -n 's/^goldberryVersion=//p' gradle.properties)"
   gh workflow run plugin-portal.yml --ref "$tag" -f publish=false
   ```

   Check the run. It compares the JAR's version, application descriptor
   and native pins with the release, runs the counter from Central and
   calls [Gradle's validation service](https://docs.gradle.org/current/userguide/publishing_gradle_plugins.html)
   with `publishPlugins --validate-only`. Validation requires Portal
   credentials and uploads no plugin.
3. After explicit upload authorization, dispatch the same workflow with
   `gh workflow run plugin-portal.yml --ref "$tag" -f publish=true`.
   This repeats validation and then submits the release. Portal versions
   are immutable. If the result is unclear, check the Portal before
   retrying. Reviewers may email the account owner about initial approval.
4. Once the listing is public, run both counter DSLs with fresh Gradle
   homes, `-Pgoldberry.version="${tag#v}"` and
   `-Pgoldberry.pluginRepository=https://plugins.gradle.org/m2/`.
   Leave `goldberry.repository` unset. Verify the application launches
   with `run --args=--smoke test`. Record the result in
   [Verification](verification.md#gradle-plugin-portal-rehearsal).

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

### Guest engine releases

These instructions apply only to the [engine workflow](../.github/workflows/guest-engine-release.yml).
Its three-part version and private ABI live in
[`release/engine.properties`](../native/guest-engine/release/engine.properties).
Use a new engine version for a new set of bytes. Leave `goldberryVersion`,
the application plugin's pins, Central, the Portal and the site unchanged
when cutting the engine. The two tag families share a release listing.

1. Commit the candidate engine and version. Dispatch **Guest engine release**
   on that revision. Dispatch produces **goldberry-guest-engine-release**
   without creating a tag or release. The workflow checks the locked
   Reims source tree, assembles the project and patched upstream sources,
   builds the workers on Linux x64, Linux ARM64 and Apple Silicon and
   runs the extracted workers with software emulation. A host identifies
   the machine running the build. The worker contains both CPU engines.
2. Download the workflow artifact into an empty directory. Run
   `sha256sum --check --strict SHA256SUMS` there. Check `manifest.json`
   against the commit, version, ABI and all three hosts. Inspect each
   archive's `engine.properties`, launcher, libraries, notices and
   [rehearse local installation](../native/guest-engine/README.md#verify-a-release-archive).
   Check `sources.tar.gz` against the locked inputs. Review the firmware,
   runtime and dependencies for missing notices and corresponding sources.
   Check Linux system dependencies on clean hosts. The Mac job uses ad hoc
   signing and TCG. Distribution signing, notarization and HVF validation
   remain open before a public Mac release.
3. With authorization for the tag and push, run these commands on the
   tested commit. The tag must match the engine file exactly.

   ```sh
   tag=$(native/guest-engine/release/tag.sh)
   git tag -a "$tag" -m "Goldberry Guest Engine ${tag#guest-engine-}"
   git push origin "refs/tags/$tag"
   ```

4. A tag builds fresh artifacts. Inspect that run's draft and repeat
   the checks against its assets. A duplicate release fails without
   replacing assets. Inspect any partial draft and preserve published
   releases. With approval to publish, run
   `gh release edit "$tag" --draft=false --latest=false` and confirm
   the toolkit release still has the Latest badge.
   [GitHub CLI release options](https://cli.github.com/manual/gh_release_edit)
5. In a separate plugin change, verify the published assets against the
   reviewed tag run. Copy its `guest-engine.properties` into
   [the plugin resource](../native/gradle-plugin/src/main/resources/dev/goldberry/gradle/guest-engine.properties).
   Confirm ABI compatibility before changing that pin. Rebuild the plugin,
   then run `goldberryResolveGuestEngine` from a clean consumer on each host.
   Repeat with `--offline`. An already published plugin retains its pins.

[Decision](snapshot/adr/0819-guest-engines-have-independent-release-tags.md) ·
[Verification](verification.md#guest-engine-releases)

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
    --tests '*PublishedApplicationPluginTest.applicationPluginWeavesLibraries' \
    --tests '*PublishedApplicationPluginTest.standaloneWeavePluginIsUnavailable'
```

This checks local packaging after the platform suites have tested the real
libraries. The [Publish workflow](../.github/workflows/publish.yml) stages
the same files and runs these consumer checks on a dispatch rehearsal.

For the Portal rehearsal, include the five archive inputs above when
staging the Maven repository. Use a second empty directory for the
application marker and the three plugin JARs.

```sh
./gradlew -p native/gradle-plugin/portal publishToMavenLocal \
    -Pgoldberry.portalRepository="$goldberry_rehearsal/maven" \
    -Pgoldberry.nativeChecksums="$PWD/native/gradle-plugin/build/native-release/SHA256SUMS" \
    -Dmaven.repo.local="$goldberry_rehearsal/portal"
./gradlew :native:gradle-plugin:test -Pgoldberry.skipNative=true \
    -Pgoldberry.consumer.repository="$goldberry_rehearsal/maven" \
    -Pgoldberry.consumer.portalRepository="$goldberry_rehearsal/portal" \
    --tests '*PublishedPluginArtifactsTest' \
    --tests '*PublishedApplicationPluginTest.counterRunsFromPortalArtifacts'
```

The Groovy and Kotlin consumers use the second repository exclusively for
the plugin. The library repository still has its own application marker.
An empty second repository must fail resolution. Neither command uploads
to a public repository.
