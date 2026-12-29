# goldberry-gradle-plugin plan

Use the [standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
for the remaining platform, publication and IDE work. The
[consumer guide](snapshot/goldberry-gradle-plugin.md) defines the Gradle tasks
and settings for both DSLs. [Acceptance criteria](verification.md#gradle-application-and-ide-plugin-acceptance)

See [Gradle plugin progress](gradle-plugin-progress.md) for implementation
and verification of [native distributions](#native-distributions) and
[build progress and logs](#build-progress-and-logs).

## Qualify the remaining desktops

- Run the counter on Windows x64, macOS AArch64 and Linux AArch64. On each
  desktop, launch the same portable JVM ZIP built on Linux with stock JDK 25.
  Check that the macOS launcher starts on the first thread.
- On each of those hosts, build and run the counter with GraalVM for JDK 25
  and the host linker. Check the packaged stylesheet and bound action after
  editing the model and CSS. Add a Linux AArch64 application-image job to the
  [Showcase matrix](../.github/workflows/showcase.yml) and run the counter
  on ARM hardware before advertising that executable target.

## Collect executables from live runners

Use a pushed counter revision with the
[consumer workflow](../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml)
and a matching plugin and toolkit version that the runners can resolve.
From Linux, request Windows and macOS together.

```sh
./gradlew goldberryBuildTargets -Pgoldberry.targets=windows-x64,macos-aarch64
```

Check the revision, executable and smoke log under each target directory.
Verify the Windows suffix and Unix executable permissions. Repeat with
an unavailable runner and a failing matrix job. Successful jobs must still
return their artifacts, and a failed target must never report a stale file
as its result. [Hosted build settings](snapshot/goldberry-gradle-plugin.md#configure-hosted-builds)

## Publish goldberry-gradle-plugin

The [local Portal rehearsal](verification.md#gradle-plugin-portal-rehearsal)
checks a separate plugin repository with the exact Central JARs.

1. Run the hosted [publication rehearsal](releasing.md#rehearsing-locally)
   and verify the [single application marker](verification.md#single-gradle-plugin-marker)
   from Central snapshots.
2. At the authorized numbered release, promote the consumer guide and
   document the plugin coordinates and migration from `weaverVersion`.
   Follow the [release runbook](releasing.md#cutting-a-release).
3. For both snapshot and release, resolve `dev.goldberry.application`
   from fresh Gradle user homes in Groovy and Kotlin builds. Run the
   counter outside the checkout. Verify the [single plugin JAR](verification.md#single-plugin-jar)
   with Gradle 9.1.0 and JDK 25. Check that the toolkit and classifiers
   match the plugin release and that libraries can weave models without
   registering desktop tasks or resolving a separate weaver.
4. After Central and the GitHub Release are public, follow the
   [Plugin Portal procedure](releasing.md#gradle-plugin-portal) for
   `dev.goldberry.application`. Verify resolution after approval.

## Native distributions

**In progress.** Extend `dev.goldberry.application` for local and hosted builds.
`nativeCompile` embeds shared libraries by default. The optional
[dynamic host mode](snapshot/goldberry-gradle-plugin.md#ship-libraries-beside-the-executable)
loads them from the application directory. The
[static host mode](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable)
links the selected archives at build time. The [current tasks](snapshot/goldberry-gradle-plugin.md#native-build-commands)
stay available. Keep JVM launches, tracing and JVM distributions on their
existing Maven classifiers. [Proposed decision](snapshot/adr/0810-native-packaging-starts-from-a-staged-application.md)
· [Acceptance](verification.md#native-distribution-acceptance)

Build in the following order. Instrument each step with the
[progress and logging contract](#build-progress-and-logs) from the start.

### 1. Resolve prebuilt libraries

The plugin supports [local inputs](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive)
and [pinned release downloads](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive).
See the [ZIP format](gradle-plugin-progress.md#local-zip-format) and
[fixture checks](verification.md#native-distribution-acceptance).
The [release workflow](releasing.md#native-release-archives) packages four
dynamic and three static ZIPs. Hosted qualification and the Windows
static toolchain remain open.

Attach `goldberry-<version>-<target>-static.zip` and
`goldberry-<version>-<target>-dynamic.zip` to the matching GitHub Release.
Build for `linux-x64`, `linux-aarch64`, `macos-aarch64` and `windows-x64`.
Qualify each variant separately. Keep static archives out of the JVM jars.
Each ZIP lists its modules, relative paths, target ABI, toolchain requirements,
system libraries, layout data and notices. Select core plus the application's
optional modules, respecting explicit HTML selection.

Resolve only the requested target and mode at task execution. Pin the tag to
the plugin and toolkit version. Verify SHA-256 against a trusted release
manifest before unpacking, reject unsafe paths and mismatched ABIs, and cache
verified inputs for `--offline`. Support local artifacts for snapshots and
release rehearsals. Report missing inputs with the expected version and target.
Never substitute another release or silently switch linkage.

### 2. Select native linkage

Set `nativeLinkage` inside the optional `goldberry.compiler` block.
[Compiler settings checks](verification.md#gradle-compiler-settings)

| `nativeLinkage` | What the plugin ships | How Goldberry loads it |
|---|---|---|
| `embedded` | Current executable with classifier resources | Extract a shared library on first use. Keep this default during qualification. |
| `dynamic` | Executable and private shared libraries in the application directory | Resolve from the executable location, including after relocation. Keep explicit file overrides. |
| `static` | Executable linked with the selected Goldberry archives on Linux and macOS | Resolve addresses in the executable without unpacking native code. Keep WebView separate. |

The [Linux x64 checks](verification.md#native-distribution-acceptance)
cover a relocated counter and the optional libraries. Qualify Linux
AArch64 and macOS AArch64, then review the default. The Showcase still
uses its own embedded build.

Keep the user's `nativeCompile` and `nativeRun` commands. Build complete
archives from the shim and its dependencies in Goldberry CI. Generate a
private lookup table per module from its export list, including data symbols.
Use a GraalVM `@CFunction` entry per table to supply the existing FFM
`SymbolLookup`. Preserve ABI checks, call descriptors and layout metadata.
Validate Windows static archives against the MSVC linker, including codecs
currently built with MinGW. An import library for a DLL cannot replace its code.

Stage linker inputs as tracked Gradle inputs. Filter the image classpath and
reachability metadata together so linked or adjacent libraries are never
embedded a second time. Preserve media and vector layout files. Keep system
libraries and optional WebView engines separate. Qualify the WebView shim
without making GTK or WebKit mandatory at startup. Report any component that
prevents a requested single-file build. Apply the same rules to the Showcase.

### 3. Choose where application resources live

The [Groovy and Kotlin examples](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live)
show how to configure resource placement independently of linkage.
The host plugin supports embedded, external and hybrid assets.
[Checks and remaining targets](verification.md#native-distribution-acceptance)

This Groovy example combines static linkage and hybrid assets with the
`packaging` block. This example uses the host's development installer.
For signing, follow the [platform settings](snapshot/goldberry-gradle-plugin.md#configure-native-installers).

```groovy
goldberry {
    compiler {
        type = "graalvm"
        nativeLinkage = 'static'
        nativeResources = ['images/**', 'fonts/**']
        resources {
            mode = 'hybrid'
            external = ['images/**', 'themes/**']
        }
    }
    packaging {
        name = 'Counter'
        identifier = 'com.example.counter'
        version = '1.2.0'
        vendor = 'Example Software'
        windows { formats = ['msi'] }
        macos { formats = ['dmg'] }
        linux { formats = ['deb'] }
    }
}
```

- **Embedded** keeps the current CSS and KDL discovery and `nativeResources`
  globs for images, fonts, data and translations. This is the default.
- **External** stages the selected application resources under `resources/`
  beside a portable executable, preserving their paths.
- **Hybrid** moves only matching `external` globs there. Keep all other
  selected assets embedded. Exclude moved files from the image. Changes to
  external bytes alone should restage the files without relinking.

Use a common Goldberry resolver for markup, sheets, images, fonts and
application data. Map each logical path to its owner and location. Resolve
CSS imports, URLs and fonts relative to their source even across the two
locations. Confine packaged paths to the resource root. Report missing files
with their logical path and origin. Preserve explicit filesystem paths,
module ownership and ordinary Java resource reads. Code using
`Class.getResourceAsStream` directly needs embedded assets or migration.
Keep toolkit resources and Native Image metadata under their modules' control.

### 4. Stage, package and verify

**In progress.** The plugin stages runnable directories, builds and
verifies [host installers](snapshot/goldberry-gradle-plugin.md#configure-native-installers)
and [collects multi-file results](snapshot/goldberry-gradle-plugin.md#collect-native-packages).
Qualify MSI and DMG generation on the target runners, exercise protected
signing and repeat the [clean-system checks](verification.md#native-distribution-acceptance).
Remote Windows and macOS packages currently require unsigned settings.
The remaining formats below are planned.

`nativeDistribution` assembles the runnable directory. `nativePackage` builds
the chosen host formats, with individual tasks such as `nativePackageDeb`,
`nativePackageMsi` and `nativePackageDmg`. `nativeVerify` checks the final
artifacts. `goldberryPackageTargets` delegates to matching builders. Keep
the single-executable workflow available alongside package collection. Validate
revision, target, paths, hashes, executable permissions and smoke results
before accepting any output. Preserve successful targets on partial failure.

Derive installation paths, launchers, icons, shortcuts, file associations,
upgrade identity and uninstall behavior from application metadata. Use the
application version independently of the toolkit version. Keep editable
preferences and user themes outside signed or system-owned installation trees.

| Target | Packaging milestones | Release signing and verification |
|---|---|---|
| Windows | Start with MSI using WiX, then EXE installer and portable ZIP. Keep DLLs in the private application layout. | Authenticode-sign shipped code before packaging. Sign the installer, including the bootstrapper where applicable, with SHA-256 and a trusted timestamp. Verify with [SignTool](https://learn.microsoft.com/en-us/windows/win32/seccrypto/signtool). |
| macOS | Stage `.app` with `Contents/MacOS`, `Frameworks`, `Resources` and `Info.plist`. Start with DMG, then PKG. | Sign nested code first, then the app with Developer ID Application, Hardened Runtime and secure timestamps. Sign the DMG or use Developer ID Installer for PKG. [Notarize](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution) the outer deliverable, staple the ticket and verify Gatekeeper acceptance. Test Blend2D JIT entitlements and camera and microphone privacy descriptions. |
| Linux | Start with DEB via `dpkg-deb`, then RPM via `rpmbuild` and portable tar.gz. Install desktop entries, icons and data under the distribution's standard paths. Evaluate AppImage mounting and extraction requirements separately. | Publish detached OpenPGP signatures and checksums for direct downloads. Sign [APT repository metadata](https://manpages.debian.org/trixie/apt/apt-secure.8.en.html) for a repository. Sign RPMs with `rpmsign` and verify with a trusted key. |

Default to MSI, DMG and DEB on their respective targets. Allow unsigned
development builds. Make signing explicit per platform and
enable notarization for signed macOS releases. Use the application publisher's
credentials through protected CI or platform stores. Keep private keys out of
the project, caches and artifacts. Fail a requested signed build on missing
credentials, failed signing, notarization or verification. Keep publishing
separate from building a package.

## Build progress and logs

**In progress.** The [Gradle report and replay command](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs)
show per-target progress, measured outputs, transfer counts, installer
exits and hosted smoke checks. Rich output groups child steps under
their tasks. Check live cancellation and IDE connections next. Further
coverage includes tool versions beyond Native Image and application
test results beyond the worker's smoke evidence.
[Decision](snapshot/adr/0811-native-builds-share-a-log-per-target.md) ·
[Console checks](verification.md#native-build-console-and-tool-events) ·
[Acceptance](verification.md#native-distribution-acceptance)

Every Goldberry build step emits structured events, from toolchain discovery,
dependency selection, downloads and verification through weaving, compilation,
linking, resource staging, tests, packaging, signing, notarization and artifact
collection. Include hosted queueing, transfer, cancellation and cleanup.
Use the same events for Gradle, console output, log files and the
[IDE build view](ide-plugin-plan.md#native-packaging-and-live-build-progress).

Record a schema version, build ID, target, task, step and parent IDs, sequence,
timestamp, level and message. Emit start, progress and a terminal outcome for
each step. Include elapsed time, counts or bytes when known, cache decisions,
tool versions, safe arguments, diagnostics, exit status and output paths.
Distinguish success, skipped, up-to-date, cached, failed and cancelled work.
Show the cause, affected declaration and corrective action on failure.

An interactive build could show the current step and its completed siblings
in a compact view. Keep the full history in the log.

```text
Counter  1.2.0    linux-x64    static · hybrid resources · DEB
  ✓ Verify native archives     cached · SHA-256 verified
  ✓ Link executable            27.9 MiB
  ✓ Stage resources            16 files
  ▸ Build DEB                  ████████░░  8 of 10 files
  · Sign and verify            pending
```

| Destination | Presentation |
|---|---|
| Gradle and terminal | Show a compact tree grouped by target with status icons, color, elapsed times, transfer bars and a final artifact and size summary. Respect Gradle log levels and console mode. Use indeterminate progress for unknown totals. Expand details with `--info`. |
| Plain console and CI | Emit stable, readable lines with target and step names, text statuses and no cursor controls or color. Always give the failure and log location at normal verbosity. |
| Log files | Stream detailed timestamped tool output to `build.log` and versioned events to `events.jsonl` under `build/goldberry/logs/<build-id>/<target>/`. Keep separate attempts and preserve diagnostics on failure or cancellation. Exclude logs from application packages and cache keys. |
| IDEA and OpenIDE | Stream the structured steps live with drill-down, cancellation and links to source, logs and verified artifacts. Support replay from the event file and a plain console fallback. |

Redact credentials, tokens, signed URLs, passwords and signing material
**before** any output, including subprocess streams, exceptions and debug
logs. Keep parallel targets distinct. Throttle visual refreshes without losing
log detail. A disconnected IDE must leave Gradle and file reporting usable.
[Verification](verification.md#native-distribution-acceptance)

## Handoff and progress

Share the counter fixture, checked wrapper and task contract with the
[IDE wizard and run configurations](ide-plugin-plan.md#4-generate-a-runnable-project-and-launch-both-targets).
Track target availability and publication in
[Verification](verification.md#gradle-application-and-ide-plugin-acceptance).
