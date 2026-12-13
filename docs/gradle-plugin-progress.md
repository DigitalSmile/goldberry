# Gradle plugin progress

The implementation lives in [native/gradle-plugin](../native/gradle-plugin/).
The [plugin plan](gradle-plugin-plan.md) sets the order of work.
[Verification](verification.md#native-distribution-acceptance) records
commands, results and remaining acceptance checks.
The [December 13 rehearsal](verification.md#december-13-ci-and-release-rehearsal)
covers the Linux static link, Windows cache isolation and local consumers.

## Native distributions

| Milestone | State | Next evidence |
|---|---|---|
| 1. Resolve prebuilt libraries | Release automation implemented | Run the hosted rehearsal and qualify the [seven release assets](releasing.md#native-release-archives) on their target runners. Check a published tag. |
| 2. Select linkage | Embedded, dynamic and static host builds | Verify static executables on Linux AArch64 and macOS AArch64. Qualify Windows static dependencies with MSVC. |
| 3. Place application resources | Embedded, external and hybrid host builds | Qualify the remaining desktop combinations and carry the layout into packaging. |
| 4. Stage, package and verify | Open | Exercise the runnable directory, host installers, signatures and hosted artifact collection. |
| [Build progress and logs](gradle-plugin-plan.md#build-progress-and-logs) | Resolution, resource staging and host compilation | Instrument other build steps, cache outcomes, cancellation and IDE replay. |

### 2026-12-13 · Application resource placement

- [x] Support `resources.mode` and `resources.external` in both Gradle DSLs.
  Filter the image JAR and metadata together. Keep the complete woven
  application for tracing. Reject multi-file resources in the current
  executable collector.
- [x] Resolve indexed resources beside the executable. Check module and
  loader ownership and reject paths that leave the resource directory.
  Read nested imports, images, fonts, KDL, SVG and application data.
- [x] Change an external stylesheet and verify that only the staged
  contents change. Check relocation, missing assets, symlinks and a
  return to the embedded default.
  [Guide](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live) ·
  [Verification](verification.md#native-distribution-acceptance)
- [ ] Use the tested layout for `nativeDistribution`, packaging and
  verification. Extend hosted collection to multi-file artifacts.

### 2026-12-13 · Static host executables

- [x] Generate private lookup tables from the five native export lists.
  Probe all 579 addresses, missing names and ABI calls on Linux x64.
- [x] Compile the selected bridges with GraalVM for JDK 25. Link core and
  the requested optional libraries. Retain layout checks and explicit
  overrides. Exclude the WebView shim from the application link.
- [x] Run the counter and a Media, Vector and HTML probe after moving
  each executable without its build directory. Record the host compiler
  outcome and executable size in the build logs.
  [Guide](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable) ·
  [Verification](verification.md#native-distribution-acceptance)
- [x] Check that WebView binds an explicitly supplied shared shim and
  ignores an unrequested library beside the executable.
- [ ] Verify the remaining targets, a live WebView page and the Showcase.
  Keep hosted collection on embedded builds.

### 2026-12-13 · Release production and host linkage

- [x] Build the four dynamic ZIPs from the classifier inputs. Merge
  static archives for Linux x64, Linux AArch64 and macOS AArch64. Require
  native link and ABI probes before the platform uploads.
- [x] Assemble seven ZIPs and their SHA-256 manifest, check each ZIP with
  the resolver and bundle the manifest in the plugin before signing.
  Attach the files to the tag draft. Keep the dispatch rehearsal private
  to the workflow run. [Release runbook](releasing.md#native-release-archives)
- [x] Support [dynamic host builds](snapshot/goldberry-gradle-plugin.md#ship-libraries-beside-the-executable)
  with libraries and layouts beside the executable. Keep embedded builds
  as the default. Reject multi-file builds in the single-file collector.
- [x] Run the Linux x64 counter after relocation with an unusable temp
  directory. Link the five static archives together, check 579 symbols
  and call all five ABI functions. Rehearse draft uploads offline.
- [ ] Verify the hosted matrix and a live tag, including the signed plugin
  and asset checksums. [Evidence and open checks](verification.md#native-distribution-acceptance)
- [x] Supply private static symbol tables to the Native Image build and
  exercise calls and data symbols after relocation on Linux x64.
- [ ] Supply MSVC-compatible Media and Vector archives for Windows.

### 2026-12-13 · GitHub Release downloads and offline builds

- [x] Resolve the exact numbered tag and asset for the chosen target and
  linkage. Require one separately trusted digest before any request.
- [x] Check downloads and cached ZIPs against the same SHA-256 pin before
  extraction. Reuse the archive across projects and report cache decisions
  and byte counts in the [task logs](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive).
- [x] Verify cold and cached transfers, offline hits and misses, corruption,
  interrupted downloads, cancellation and signed URL redaction using a
  [local HTTP fixture and TestKit](verification.md#native-distribution-acceptance).

### 2026-12-13 · Local archive rehearsal

- [x] Register `goldberryResolveNativeLibraries` for applications. Use
  the plugin version, one existing distribution target and an explicit
  archive variant. Leave `nativeCompile`, `nativeRun` and JVM tasks alone.
- [x] Check a separately supplied SHA-256 manifest before unpacking.
  Stage core, selected optional libraries, layout files and notices.
- [x] Record per-attempt module counts and outcomes in Gradle, `build.log`
  and `events.jsonl`.
- [x] Check both Gradle DSLs with synthetic ZIPs. Rehearse a dynamic
  archive with local Linux x64 classifiers and compare the extracted
  files before and after Gradle build-cache restoration.

### Local ZIP format

Use the [local archive command](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive).
For example, `goldberry-2026.4-SNAPSHOT-linux-x64-dynamic.zip` with core
and Media has the following `manifest.properties` at its root.

```properties
schema=1
version=2026.4-SNAPSHOT
target=linux-x64
linkage=dynamic
modules=core,media
core.abi=30
media.abi=3
toolchain=gcc
systemLibraries=libc
```

List each included module once. Use its directory and platform library
name from the table. Include `webview.abi=9` only when shipping the shim.
The ABI values describe the current bindings. The task checks declarations
and sidecars. Actual exported symbols and platform compatibility still need
target qualification.

| Directory | ABI key and value | Library base name | Required sidecar |
|---|---|---|---|
| `core/` | `core.abi=30` | `goldberry` | — |
| `core/` | `webview.abi=9` | `goldberry-webview` | — |
| `media/` | `media.abi=3` | `goldberry-media` | `media-layout.properties` |
| `vector/` | `vector.abi=1` | `goldberry-vector` | `vector.properties` |
| `html/` | `html.abi=1` | `goldberry_litehtml` | — |

Use `lib<base>.so` on Linux, `lib<base>.dylib` on macOS and `<base>.dll`
on Windows. Static archives use `lib<base>.a` or `<base>.lib` on Windows.
The example includes `core/libgoldberry.so`, `media/libgoldberry-media.so`,
`media/media-layout.properties` and `notices/NOTICE`. Include applicable
licences and notices under `notices/` as `LICENSE`, `THIRD-PARTY-NOTICES.md`,
`<name>-LICENSE.txt` or `<name>-NOTICE.txt`. Release ZIPs also include
the full set of `notices/licenses/<name>.txt` texts and list the payload
paths in the manifest's `files` field. The verifier allows up to
1,024 entries and 1 MiB per metadata file. The ZIP and the total expanded
contents each have a 512 MiB limit.

## Other plugin work

The [consumer guide](snapshot/goldberry-gradle-plugin.md) covers the existing
weaving, JVM, host executable and hosted build tasks. Both plugin markers
passed the [local rehearsal](verification.md#native-distribution-acceptance).
Desktop qualification,
live runners and marker publication remain [open](verification.md#gradle-application-and-ide-plugin-acceptance).
The [managed guest roadmap](gradle-plugin-building-plan.md#17-implementation-roadmap-and-work-packages)
is separate. Resolving an archive for another platform does not run a guest
or establish that the target can build or launch an application.
