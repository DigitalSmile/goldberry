# Cross-compiling Goldberry applications

**Plan.** A developer selects one or more targets. The Gradle plugin
resolves one catalog, matches the installed GraalVM Community Edition
(CE) release and fetches missing JDK archives for the requested targets.
A GraalVM update can qualify through CI without a plugin release if the
existing compiler adapter and catalog format still work.

**Today.** Linux x64 has produced a [working Apple Silicon Counter](#macos-arm64)
with a private Native Image builder and LLVM. It has also produced a
[Linux ARM64 Counter](#linux-arm64) that passed offscreen under QEMU.
The [reverse build](#linux-x64) used an emulated Linux ARM64 compiler
and ran the resulting x64 application on a physical Linux x64 host.
The plugin can [prepare pinned inputs](snapshot/goldberry-gradle-plugin.md#prepare-cross-compilation-inputs),
verify a [signed catalog](#sign-a-reviewed-catalog), follow
[signed updates](#moving-catalog) with a trusted key and build the
[Linux x64 native control](snapshot/goldberry-gradle-plugin.md#build-the-linux-x64-control).
The experimental Linux builds target
[ARM64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64)
and [x64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64).
Apple Silicon can build [Linux ARM64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64-on-apple-silicon)
and [Linux x64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64-on-apple-silicon)
applications together with [Windows x64](verification.md#apple-silicon-to-windows-x64).
The [Gradle application builds](verification.md#gradle-windows-and-macos-cross-builds)
also cover [Windows x64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
and [macOS ARM64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
from Linux x64. The standalone [Windows build without Docker](../native/windows-cross/README.md#build-on-linux-without-docker)
uses Linux LLD. The probe and Counter passed under Wine. A user
[confirmed a Windows run](verification.md#windows-link-without-docker).
The [Windows x64 host](#windows-x64-host) built Counters that
[passed on Linux x64, Linux ARM64 and macOS ARM64](verification.md#apple-silicon-e2e-allocation)
after the [TCP fix](verification.md#windows-host-tcp-hooks).
The [Linux ARM64 host](#linux-arm64-host) can select all three foreign
targets. [Configured hosted runners](snapshot/goldberry-gradle-plugin.md#configure-hosted-builds)
remain available for compiling directly on a destination.

- [Host and target matrix](#host-and-target-matrix)
- [Nightly candidates](#nightly-candidates)
- [One toolchain catalog](#one-toolchain-catalog)
- [Gradle build flow](#gradle-build-flow)
- [Mandatory tool check and installation hints](#mandatory-tool-check-and-installation-hints)
- [Automatic updates](#automatic-updates) · [Implementation order](#implementation-order)
- [Linux x64](#linux-x64) · [Linux ARM64](#linux-arm64) · [Windows x64](#windows-x64) · [macOS ARM64](#macos-arm64)
- [Measured drift](#what-can-drift) · [Licensing review](#what-licensing-review-is-needed)

## Host and target matrix

Rows identify the machine running Native Image. Columns identify where
the resulting application runs. A successful build in one direction
does not qualify the reverse direction.

| Host | Linux x64 | Linux ARM64 | Windows x64 | macOS ARM64 |
|---|---|---|---|---|
| Linux x64 | Native control | Hosted Linux smoke passed | Hosted Windows smoke passed | Hosted Mac smoke passed |
| Linux ARM64 | Hosted Linux smoke passed | Native control | Hosted Windows smoke passed | Hosted Mac smoke passed |
| Windows x64 | Hosted Linux smoke passed | Hosted Linux smoke passed | Native control | Hosted Mac smoke passed |
| macOS ARM64 | Hosted Linux smoke passed | Hosted Linux smoke passed | Hosted Windows smoke passed | Native control |

**Native control** means build with the target platform's own tools to
establish expected behavior. All twelve **Hosted** routes passed in
the [fourth matrix run](verification.md#apple-silicon-e2e-allocation).
The [manual E2E workflow](../.github/workflows/cross-e2e.yml)
keeps both steps on the selected host and runs the resulting application
on the target alongside a native control. This matrix records the
independent Counter profile. The [batch and Showcase profiles](verification.md#cross-compilation-qualification)
have separate acceptance checks. A Counter pass cannot establish desktop
or GPU behavior.
[Packaging a JVM distribution](verification.md#single-host-build-matrix)
already worked for all four targets from Linux x64. A JVM ZIP can carry
a target library without compiling a native executable. A configured
hosted runner runs the compiler inside the target OS.

Use the existing [application target IDs](snapshot/goldberry-gradle-plugin.md#packaging-settings)
in the catalog. Translate them at tool boundaries.

| Application ID | Native Image target | Object → executable | Core Goldberry library |
|---|---|---|---|
| `linux-x64` | `linux-amd64` | ELF x86-64 → ELF | `libgoldberry.so` |
| `linux-aarch64` | `linux-aarch64` | ELF AArch64 → ELF | `libgoldberry.so` |
| `windows-x64` | `windows-amd64` | COFF AMD64 → PE32+ | `goldberry.dll` |
| `macos-aarch64` | `darwin-aarch64` | Mach-O arm64 → Mach-O | `libgoldberry.dylib` |

### Adding another host

Start each host with one direction that changes either the OS or the CPU.
Then test routes that change both. In each case run the host's own CE
compiler and use the destination JDK as data.

| New host | First destination | What the test isolates |
|---|---|---|
| Linux ARM64 | Linux x64 | Reverse code generation and the x86-64 sysroot while keeping Linux filesystem and process behavior |
| Windows x64 | Linux x64 | Linux JDK providers and ELF output while the builder still uses Windows paths, processes and DLLs. Test drive letters, spaces and command length. |
| macOS ARM64 | Linux ARM64 | Replace Darwin providers, Mach-O output and Apple calling conventions with Linux equivalents on the same CPU. Check that no Mac SDK paths reach the ELF link. |

On an M1 Pro, the [C link check](verification.md#mac-to-linux-arm64-link-check)
and [Native Image builds](verification.md#apple-silicon-to-linux-arm64)
passed with Apple Clang, LLVM LLD and an Ubuntu 24.04 ARM64 sysroot.
The private Mac builder retains the host filesystem and kqueue while
the image selects Linux file flags, epoll, the Linux AArch64 FFM ABI
and ELF. Compare with a native Linux ARM64 control before qualification.
[Setup](../native/linux-cross/README.md#build-for-linux-arm64-on-apple-silicon)

The [second Mac direction](verification.md#apple-silicon-to-linux-x64)
changes both the operating system and processor. It uses the Linux
x64 measurements, inlined file flags and System V x86-64 FFM ABI.
Both Linux targets share the Mac JDK installation and LLVM tools.
Each has a separate [sysroot](../native/linux-cross/README.md#build-for-linux-x64-on-apple-silicon)
and a private copy of the builder.

For [Mac to Windows x64](verification.md#apple-silicon-to-windows-x64),
the builder selects the Win64 ABI and AMD64 COFF writer. The local
link uses LLVM LLD with the same Microsoft archives as on Linux x64.
[Setup](../native/windows-cross/README.md#build-on-apple-silicon)

### Linux ARM64 host

Select [Linux x64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64),
[Windows x64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
or [macOS ARM64](snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
with Linux ARM64 CE 25i6. The AMD64 COFF writer and Win64 FFM linker
must change both CPU and OS. For macOS the CPU stays ARM64, but the
Linux AArch64 calling convention, epoll and Linux filesystem must stay
out of the image. UTF-8 file names must work even with a C-locale host.

Run the [Counter workflow](../native/cross/e2e/README.md) for the
full host row. Compare the reports to [local checks](verification.md#linux-arm64-host-and-end-to-end-ci).
The [decision](snapshot/adr/0838-cross-builds-run-on-their-destination.md)
separates these smoke tests from signed catalog qualification.

### Windows x64 host

Use the [Windows tool setup](snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64)
and [Linux sysroot helper](../native/linux-cross/README.md#build-for-linux-on-windows-x64).
The Windows CE driver reads each task's argument file directly. The
compiler keeps its Windows filesystem, process environment and network
selector while the output selects Unix providers and calling conventions.
The private JVM reads the Unix provider order before service discovery.
The [provider checks](verification.md#windows-host-provider-discovery)
reject Windows-only JNI dependencies before image analysis.
For Darwin, [the image retains Apple's provider metadata](verification.md#ci-on-e74b30b8)
without opening a Keychain on the build host.
The [TCP hooks](verification.md#windows-host-tcp-hooks) initialize on
the destination so that socket bind and connect use the Unix provider.

Start with Linux x64, then change CPU with Linux ARM64. Compare both ELF
images with native builds, including the loader, glibc, page alignment,
file operations, foreign calls and virtual thread I/O. For macOS ARM64
check the Windows-produced Mach-O and signature on Apple Silicon. Run
each Counter after relocation, exercise the visible buttons and record
the executable hashes. Reuse the same three inputs in a single build
and check configuration-cache replay before qualifying any route.
[Decision](snapshot/adr/0837-the-windows-builder-retains-its-host-runtime.md) ·
[Verification](verification.md#windows-x64-host)

## Nightly candidates

[Nightly toolchain manifests](../.github/workflows/toolchains.yml) runs
at 02:17 UTC. The `crossReleases` task reads the paginated
[GraalVM CE releases](https://github.com/graalvm/graalvm-ce-builds/releases)
and writes `native/gradle-plugin/build/toolchains/releases.json`. It
selects published numeric `jdk-*` and `graal-*` tags from 25 onwards.
Drafts and prereleases are excluded. Each release needs exactly one CE
archive with a GitHub SHA-256 for each of the four Goldberry platforms.

CI measures every release on every platform. Standard releases use the
exact JDK version, including `25.0.0`. Innovation releases use their full
GraalVM version. The installed compiler must match the requested release.
Each cache key includes the release tag, platform, upstream archive digest,
OS version, runner image and installed JDK release metadata. The Mac
key also includes a hash of the [target file list](../native/macos-cross/target-files.txt).
Changing that list invalidates only the Mac measurements. Only a cache
miss runs the local compiler probes and Native Image C annotation processor.
Changing one archive invalidates its own measurement. A new runner image
invalidates every release measured on that image.

On macOS ARM64, CE 25.0.0 through 25.0.2 put Darwin measurements in
`PosixDirectives`. Later releases also require `DarwinDirectives`.
Both layouts require `MAP_JIT`, the Darwin machine context layout and a
matching measurement for every generated query.

CI schedules [one Mac measurement at a time](verification.md#ci-on-e74b30b8)
while Linux and Windows run in parallel. Before publishing, CI compares
the complete catalog with the release list captured at the start of
the run. A missing release, incomplete set
of targets or stale archive prevents replacement of the previous nightly
catalog. [Verification](verification.md#nightly-ce-manifests)

To measure one machine, run Gradle with GraalVM CE 25 or newer and the
local build tools on the path. The producer uses GitHub's CE release
metadata for the upstream archive URL and SHA-256. A missing digest stops
the job. The archive is separate from the measurements. For example,
on Linux x64 run

```sh
./gradlew :native:gradle-plugin:crossReleases -Pgoldberry.skipNative=true
./gradlew :native:gradle-plugin:crossManifest -Pgoldberry.skipNative=true -Pgoldberry.targets=linux-x64
```

Collect `manifest.json` and `abi.zip` under
`native/gradle-plugin/build/toolchains/<tag>-<target>/`, for example
`jdk-25.0.2-linux-x64/` or `graal-25.6.5.1-linux-x64/`. A local
catalog can cover a subset of releases. Collect all four platforms for
each included release, then run
`./gradlew :native:gradle-plugin:crossCatalog -Pgoldberry.skipNative=true`.
The schema 2 ZIP contains `manifests/<target>/<tag>.json` and one ABI
payload per distinct measurement digest. The plugin also reads previously
pinned schema 1 ZIPs. Some earlier releases omit symbol lists for static
libraries. The Mac probe fingerprints the lists supplied by the JDK and
always requires the libraries. Java and Gradle perform all preparation and checks.
The historical Mac experiment is separate.

### Publish and retrieve a candidate

Only the default branch of `DigitalSmile/goldberry` runs the publishing
job. It passes the assembled ZIP unchanged to
`:native:gradle-plugin:publishCrossCatalog`. The job uses its own
`packages: write` permission and GitHub Actions token. Java uploads
one OCI manifest with one ZIP layer to
`ghcr.io/digitalsmile/goldberry-toolchains:sha256-<ZIP SHA-256>`.
The publisher then uses the plugin's anonymous reader to check the
layer and catalog contents before updating `:nightly`. A repeated
publication with the same bytes verifies the public artifact and skips
the writes. A conflicting digest tag stops publication.

On first publication, the package may be private. A package administrator
can [set package visibility to public](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility)
after checking the contents. Rerun the failed publishing job to repeat
the public check. The Actions ZIP remains available if the check fails.

Use the ZIP digest printed by a trusted run to [select the candidate](snapshot/goldberry-gradle-plugin.md#prepare-cross-compilation-inputs).
This path keeps the digest explicit until signed qualification is in place.
[ADR-0828](snapshot/adr/0828-nightly-ce-measurements-are-candidates.md) ·
[Verification](verification.md#nightly-ce-manifests)

## One toolchain catalog

### Sign a reviewed catalog

For a foreign route, [assemble the reviewed reports](catalog-qualification.md#collect-evidence)
before signing. The offline `qualifyCrossCatalog` task matches the
two applications, native controls and supplemental checks with the
candidate and tested commit. Preserve its output for review.

The offline producer takes the complete schema 2 candidate at
`native/gradle-plugin/build/toolchains/goldberry-toolchains.zip` and
writes a separate schema 3 ZIP under `signed/` in the same directory.
The producer verifies its output before replacing the previous signed
file. If there is a previous signed ZIP, the producer verifies its
signature and checks its revision and withdrawals before replacement.
Seed a fresh signing directory with the last approved ZIP for that key
when updating an existing catalog. The task never updates a registry tag.

Set these environment variables to file or directory paths in a trusted
signing environment. Keep private material outside the repository.

| Variable | Input |
|---|---|
| `GOLDBERRY_CATALOG_POLICY` | JSON with a positive integer `revision`, ISO instants `issuedAt` and `expiresAt`, an array of `withdrawals` and either an array of `routes` or `"routes": "qualified"` |
| `GOLDBERRY_CATALOG_EVIDENCE` | Directory containing one reviewed `<id>.json` per active route |
| `GOLDBERRY_CATALOG_PRIVATE_KEY` | Ed25519 PKCS#8 DER private key |
| `GOLDBERRY_CATALOG_PUBLIC_KEY` | Corresponding X.509 DER public key |

Both route lists use IDs of the form `<host>--<target>--<tag>`. For example,
the Linux x64 control for CE 25i6 uses `linux-x64--linux-x64--graal-25.6.5.1`.
The evidence file records `host`, `target`, `tag`, `hostOs`, `targetOs`,
`sourceRevision` (full Git hash), `adapter` (`native-image-v1`),
`link` (`local` or `split`), `tests` (nonempty list of check names),
`result` (`passed`) and `executableSha256`. Bind the report to the
exact candidate manifest bytes with `hostManifestSha256` and
`targetManifestSha256`. The signer is responsible for reviewing the
[target runs](#automatic-updates) and test coverage before approval.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:signCrossCatalog
```

The signed index covers the candidate manifests, deduplicated ABI files
and `verification/<id>.json` evidence by hash. The plugin accepts only
an exact local direction for the installed release. It checks the
[trusted public key](snapshot/goldberry-gradle-plugin.md#verify-a-signed-catalog)
on every signed build. A revision cannot change in place or move backwards.
Carry every known withdrawal into subsequent revisions. A withdrawal-only
update may have an empty `routes` array. The history is local to each
Gradle user home and signer. [ADR-0829](snapshot/adr/0829-signed-catalogs-qualify-individual-build-directions.md)
· [Verification](verification.md#signed-catalogs-and-linux-control)

### Moving catalog

Use the [staging and promotion procedure](catalog-qualification.md#rehearse-and-promote)
to rehearse a signed digest anonymously and verify it again in the
protected publishing job. [Local checks](verification.md#cross-compilation-qualification)
cover staging, readback and promotion on a loopback registry.

The publisher and [plugin](snapshot/goldberry-gradle-plugin.md#follow-signed-catalog-updates)
support `ghcr.io/digitalsmile/goldberry-toolchains:stable`. Production
key distribution and the first live promotion are still open.
[ADR-0833](snapshot/adr/0833-stable-catalogs-require-qualified-routes.md) ·
[Local rehearsal](verification.md#signed-catalog-updates)

Set `"routes": "qualified"` to merge trusted reports at signing time.
Use a dedicated evidence directory under the control of the qualification
job. Only files named `<host>--<target>--<tag>.json` are considered.
The report must bind the exact two manifests, have `"result": "passed"`
and include all these test names in `tests`.

```json
["minimal-main", "counter", "native-library", "native-control",
 "binary-inspection", "relocation", "minimum-os", "current-os",
 "file-operations", "non-ascii-paths", "network", "ffm", "offscreen",
 "visible-click", "reset"]
```

The signer consumes results from the [target runs](#automatic-updates).
It preserves earlier approvals when a report is missing, incomplete or
failed. Changed manifest bytes require fresh passing evidence for every
affected route or explicit withdrawal. Otherwise the previous signed
ZIP stays in place. Carry forward all withdrawals, even during recovery.

After offline signing, transfer only `signed/goldberry-toolchains.zip`
to the corresponding directory under `native/gradle-plugin/build/toolchains/`
on a separate publisher. Supply `GOLDBERRY_CATALOG_PUBLIC_KEY` independently.
Run a single publisher with GraalVM CE, `GITHUB_ACTOR` and a
`GITHUB_TOKEN` with `packages:write` when authorized to publish.

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:promoteCrossCatalog
```

The publisher checks the previous signed decision, including expired
history, and requires complete evidence even for manually listed routes.
It uploads by digest, fetches the ZIP anonymously and checks it again
before advancing `stable`. A concurrent tag change detected during
readback stops promotion. Serialize writers because the final registry
write is unconditional. The nightly workflow cannot advance `stable`.
Recovery uses a higher signed revision with the last good eligible
reports. Never move the tag back to an older revision.

One snapshot covers all qualified hosts, targets and supported GraalVM
releases. It also lists withdrawn combinations so an older entry cannot
win selection by accident. It contains no JDK binaries, executable
patches, SDKs, sysroots, application code or signing keys.

| ZIP member | Purpose |
|---|---|
| `catalog.json` | Schema, increasing revision, issue and expiry times, active routes, withdrawals and SHA-256 for every payload member |
| `catalog.sig` | Signature over the exact bytes of `catalog.json`. The project supplies the trusted verification key. |
| `manifests/<target>/<tag>.json` | Platform measurements and CE archive identity. The signed route list determines eligibility. |
| `abi/<sha256>.zip` | Target application binary interface (ABI) measurements, including constants and structure layouts, generated C fingerprints and input checksums. Identical payloads share one copy. |
| `verification/<id>.json` | Source revision, actual host and target OS versions, link route, test scope, executable digest and results |

The original Mac export was 12,074 bytes compressed. A fixture with the
additional fingerprints was 13,880 bytes. Track the size of real catalogs
as coverage grows. Download the catalog once per refresh, regardless of
the number of requested targets. Keep the large tool downloads separate.

### What each manifest describes

| Part | Fields used for selection and verification |
|---|---|
| Host | OS, architecture, CE JDK family and source revisions, required builder features and the ID of a compiler adapter implemented by the plugin |
| Target | Application ID, target triple, CPU baseline, OS or libc floor, ABI, page requirements, object format and supported linkage modes |
| Inputs | Verified upstream JDK URLs and archive digests, required target file hashes, linker capabilities, SDK or sysroot identity and local provisioning requirements |
| Required tools | Tool IDs, execution machine, applicable build stages, required capabilities and installation guide references for each supported host |
| Measurements | Native Image C annotation processor (CAP) query fingerprints, measured values digest, export reference and build flags affecting the ABI |
| Qualification | Compatible plugin and adapter versions, tested host and target, local or split link, test scope and verification record |

For example, Linux x64 and macOS ARM64 builders could share an identical
Linux ARM64 measurement archive after independent checks. Each still needs
its own compiler and linker qualification. A new combination that needs
different patch logic requires a plugin update. The catalog selects
existing code by ID and cannot supply commands to execute.

## Gradle build flow

On Linux x64, `goldberryCrossCompile` builds any combination of the
Linux x64 control and the Linux ARM64, Windows x64 and macOS ARM64
experiments. On Linux ARM64, macOS ARM64 and Windows x64, select
any combination of the other three targets. Use `nativeCompile` for
the native control on those hosts.
[Instructions](snapshot/goldberry-gradle-plugin.md#build-several-targets-together) ·
[Verification](verification.md#multi-target-cross-compilation) ·
[ADR-0834](snapshot/adr/0834-cross-compilation-shares-inputs-and-isolates-targets.md)

For three foreign executables, set the catalog pin and Microsoft
archive paths and run the following on Linux x64.

```sh
./gradlew goldberryCrossCompile --continue \
    -Pgoldberry.targets=linux-aarch64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

The current tasks share preparation and weaving. Gradle schedules
separate metadata, compiler and distribution tasks for each selected
target. To exercise this graph on every host, dispatch
[`counter-batch`](../native/cross/e2e/README.md) with both selectors
set to `all`. Compare the three per-target input manifests from each
builder with their single-target controls. The private builder selects
the [destination linker for direct upcalls](snapshot/adr/0839-direct-upcalls-use-the-destination-linker.md)
alongside the entry point ABI. The remaining design includes automatic compiler selection
and support for application-native dependencies on foreign targets.

1. **Resolve one snapshot at task execution.** Check for updates at most
   once every 24 hours by default. Resolve the moving tag to a digest
   once for the whole build. Verify the signature, revision, schema,
   expiry and member hashes before replacing the local copy atomically.
   Reject duplicate or unsafe paths and oversized contents. Keep network
   access out of Gradle configuration.
2. **Select each route.** Respect an explicit toolchain choice. Otherwise
   prefer a compatible installed CE JDK 25 with a qualified manifest,
   then the catalog's recommended pair. If no entry matches, explain
   which requirement failed. Offer a native or hosted build only
   as an explicit alternative. Never upload the project automatically.
3. **Check every required tool (mandatory).** Run the [tool check](#mandatory-tool-check-and-installation-hints)
   for every selected route before staging the application or starting
   compilation. Report all missing or incompatible tools together with
   installation instructions. A failing route cannot proceed.
4. **Prepare only the requested targets.** Reuse verified local inputs or
   fetch missing inputs from approved sources. Run host tools only. Read
   target JMODs, libraries and symbol lists as data. Resolve each target's
   Goldberry classifier and the application's own native libraries,
   including their transitive dependencies.
5. **Check compatibility before analysis.** Weave the application, stage
   its resources and reachability metadata, then prepare a private builder.
   Check the compiler patches, target files, generated C, keys and row
   counts against the selected export. A new C query requires a matching
   measurement on the target. Permit a project-approved local export for
   private dependencies. Never fill missing values from the host.
6. **Check for host behavior locally (mandatory).** Compare the actual
   compiler inputs with the target JDK, compile the object and run the
   [local drift checks](#local-runtime-drift-checks) on the generated
   code. Reject known host behavior or missing mandatory evidence before
   linking or handing off the object. Repeat the checks on cached inputs.
7. **Link and inspect.** Link the verified object with the selected tools
   and inspect the executable for the target. A split
   build stops at the object unless the developer configured a target
   linker. An unlinked object must never be reported as a runnable app.
8. **Return per-target results.** Record the catalog digest, manifest ID,
   actual tool versions, file hashes and checks under
   `build/goldberry/cross/<target>/`. Distinguish a linked image awaiting
   a target run from an executable tested on the target. Preserve other
   targets' successful outputs when one fails. A catalog test of Counter
   cannot certify a new application's runtime behavior.

**Offline and failure behavior.** With `--offline`, require an unexpired
verified cache and report all missing inputs before compilation. A network failure
can reuse an unexpired verified snapshot with a warning. Reject invalid
signatures and attempts to roll back the catalog. Never restore a known
withdrawn pair. Allow an optional recorded catalog digest and manifest ID
for repeatable builds. An unavailable explicit choice fails visibly.

**Cache scope.** Store tools and ABI exports by content digest. Key an
application build by the selected manifest and adapter, actual inputs,
woven classes, resources, reachability metadata, linkage mode and build
options. Updating only the Windows entries should not rebuild Linux.
Keep signing credentials and signed release products out of shared caches.

For example, if a new CE release passes Linux ARM64 tests but fails the
Windows DLL check, the next catalog can recommend it for Linux ARM64
while keeping the previous Windows pair. The same Gradle invocation can
use two private builders. If the developer explicitly requested the new
release for both, report Windows as unavailable for that release.

### Mandatory tool check and installation hints

Every `goldberryCrossCompile` invocation runs this check automatically,
including CI, offline builds and builds with a warm cache. Derive the
requirements from the selected manifest, link route and requested stages.
Include tools required by application-native dependencies. Check each tool
on the machine that will run it. An object-only build needs no target
linker. For a configured split build, check the linker's runner before
sending it any application files.

1. Look in explicitly configured locations first, then managed tools,
   platform installations and `PATH`. Report a broken explicit selection
   instead of silently switching installations. Provision missing
   plugin-managed tools from approved sources when online and recheck
   them. Never run a system package manager or installer automatically.
2. Check that each program runs, supports the required architecture and
   options, and can find its SDK, headers, libraries or sysroot. Where
   needed, compile and link a tiny probe and inspect its output format.
   Never execute a foreign binary on the host.
3. Group failures by machine and affected targets. For each failure show
   the tool, why it is needed, the expected capability, the path and
   version found or locations searched, and how to fix it. Give an
   installation command for the detected OS and distribution, or an
   official installer link with the components to select. For installed
   tools, explain how to correct the path or configuration. End with the
   original Gradle command to retry. Offline misses must also name the
   missing cache entries and how to populate them.

| Where the tool runs | What to verify | Example hint when missing |
|---|---|---|
| Every compiler host | `java`, `javac` and `native-image` from the selected CE JDK, plus the adapter's helper tools | Install the catalog's [GraalVM CE build](https://github.com/graalvm/graalvm-ce-builds/releases) for the host and point `GRAALVM_HOME` at its JDK home. |
| Ubuntu 24.04 x64 → Linux ARM64 | AArch64 compiler, linker and matching target sysroot | For a [GNU cross-compiler](https://packages.ubuntu.com/noble/gcc-aarch64-linux-gnu) profile, run `sudo apt install gcc-aarch64-linux-gnu libc6-dev-arm64-cross`. Check the selected sysroot against the deployment floor. |
| Linux ARM64 → Linux x64 | GNU x86-64 compiler, linker, glibc and zlib | Put `x86_64-linux-gnu-gcc` on `PATH` and verify the x64 startup objects, loader and `-lz` link. |
| Linux x64 or ARM64 → Windows x64 | LLVM COFF linker and Microsoft imports | Put the host's `lld-link` on `PATH` and [select both archives](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64). |
| macOS ARM64 → Linux ARM64 or x64 | Apple Clang, LLVM LLD, ELF reader and per-target sysroots | Put `ld.lld` and `llvm-readelf` on `PATH` and [select the Linux sysroots](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64-on-apple-silicon). |
| macOS ARM64 → Windows x64 | Apple Clang, LLVM COFF linker, x64 CRT and SDK imports | Install Command Line Tools, put `lld-link` on `PATH` and [select both archives](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64). |
| Linux → macOS with local linking | LLVM's Darwin driver and required Mach-O options | Install [LLVM LLD](https://github.com/llvm/llvm-project/releases) for the Linux host and add the directory containing `ld64.lld` to `PATH`. The ELF driver `ld.lld` cannot perform this link. |
| Windows x64 link runner | MSVC linker, Windows SDK and target libraries | Use [Visual Studio Build Tools](https://www.graalvm.org/jdk25/reference-manual/native-image/#prerequisites) to install the MSVC x64 tools and Windows 11 SDK on the runner. |
| Mac performing an Apple link or ABI export | `xcrun`, Apple Clang and the selected macOS SDK | Install [Command Line Tools](https://developer.apple.com/documentation/xcode/installing-the-command-line-tools/) with `xcode-select --install` on the Mac. |

These are examples. Generate hints for the actual machine and selected
profile. A Linux-only link using a catalog export must never ask the
developer to install Xcode on Linux.

## Automatic updates

1. **Discover.** Periodically look for matching CE JDK 25 builds for each
   host and target. Also trigger qualification when the target SDK,
   sysroot, compiler adapter, linker or Goldberry native inputs change.
   Record exact input digests per job. No patch-release allowlist is
   required in the plugin.
2. **Measure.** Run the probe on the target OS and CPU. Compare source
   revisions, generated C, measured values, changed JDK classes, selected
   method bodies and imports with the previous result. Follow the
   [automatic drift checks](#how-to-check-drift-between-systems-automatically)
   even when all tool versions are unchanged.
3. **Qualify each direction.** Build a minimal main, Counter and a second
   app that loads a custom native library with a supporting dependency.
   Compare each to a native target build. Inspect the binary, then run a
   relocated copy on the minimum supported and a current OS. Record file
   operations, non-ASCII paths, network and FFM calls, offscreen rendering,
   visible click and Reset. Attach the exact tested executable digest.
   Test each distinct linker route independently.
4. **Promote passing entries.** Merge results into the latest catalog in
   a single publishing job. Preserve existing supported entries for other
   routes. A failed candidate leaves that route's previous qualified
   default in place. A withdrawal removes eligibility immediately in the
   new snapshot. Sign the index, publish the complete ZIP, read it back
   by digest and verify it before advancing `stable`.
5. **Recover.** Keep earlier snapshots addressable by digest. To reverse
   a bad update, issue a higher revision restoring the last good eligible
   entries and preserving withdrawals. Report failed qualifications with
   the changed inputs and the first failing stage.

## Implementation order

| Step | Deliverable | Acceptance check |
|---|---|---|
| 1 | Reproduce the [Mac prototype](verification.md#macos-toolchain-drift) with the current exporter | A real Mac export matches the Linux queries. Repeat with a second matched CE pair and record target behavior. |
| 2 | [Signed catalogs](#sign-a-reviewed-catalog) | [Pinned checks](verification.md#signed-catalogs-and-linux-control) and [moving-tag rehearsal](verification.md#signed-catalog-updates) cover promotion, withdrawal, expiry, offline misses and recovery. Live promotion remains open. |
| 3a | [Mandatory tool check](#mandatory-tool-check-and-installation-hints) | Remove two tools, supply a wrong linker and test an offline cache miss. Verify all relevant fixes appear before application compilation. Restore the tools and rerun successfully. Check that unrelated targets require no setup. |
| 3b | [Gradle task and Linux x64 control](verification.md#signed-catalogs-and-linux-control) | Build a consumer project with its own entry point, woven classes, resources and native dependency. No network during configuration and no implicit remote execution. |
| 3c | [Local runtime drift checks](#local-runtime-drift-checks) | Inject a host flag, a wrong provider and an inherited host policy. Reject each on the build machine before linking or transfer. Reject stale inspection evidence. |
| 4 | [Linux x64 → Linux ARM64](verification.md#linux-arm64-cross-build) and [Linux ARM64 → Linux x64](verification.md#linux-x64-cross-build) | Both directions pass their own ELF and runtime checks on target hardware. A change to one profile leaves the other cache valid. |
| 5 | [Linux x64 → Windows x64](verification.md#windows-link-without-docker) | Repeat the MSVC comparison on Windows. Qualify both linkers independently on clean target systems. |
| 6 | Additional Windows, macOS and Linux ARM64 hosts | All twelve foreign routes have adapters. Run the [E2E workflow](../native/cross/e2e/README.md) and qualify each direction separately against a native control. |

## Linux x64

**Experimental.** The [x64 control](verification.md#single-host-build-matrix)
and [ARM64 builder](verification.md#linux-x64-cross-build) both target
the `linux-x64` classifier. The reverse adapter selects the x64 JDK
method bodies for file flags, the SysV FFM linker and the x64 loader.
The ARM64 JVM keeps its own runtime behavior during compilation.
The relocated Counter passed on x64 after compilation by an ARM64
JVM under QEMU and linking by the machine's x64 GCC. A physical ARM64
builder with an ARM64-hosted cross compiler still needs qualification.

On [Apple Silicon](verification.md#apple-silicon-to-linux-x64), the Mac
driver selects Clang's `x86_64-linux-gnu` target and links through LLD
using the x64 sysroot. Compare the result to a Linux x64 control
independently of the Linux ARM64 compiler route.

1. On a Linux x64 runner, export the CAP data and fingerprint the CE
   JMODs, runtime archives, glibc headers, startup objects, loader and
   libraries. Record the minimum CPU and runtime versions. Start with
   dynamically linked glibc and the x64 Goldberry classifier.
2. On the foreign host, select x86-64 code generation, the System V
   x86-64 calling convention and the Linux filesystem, epoll and FFM
   providers. Verify the compiler can still access its own host files.
   Emit an ELF64 object with x86-64 relocations.
3. Link through a host-runnable compiler driver targeting
   `x86_64-linux-gnu` with an explicit [target sysroot](https://clang.llvm.org/docs/CrossCompilation.html).
   Keep target headers, startup objects and libraries separate from the
   host search paths. Fail if a host library enters the link.
4. Check the ELF machine, interpreter, needed libraries, symbol versions
   and runtime paths. Repeat the ELF inspection
   on every packaged library. Move the distribution to a clean x64
   machine and run the common tests plus an x64 FFM callback.

**Drift to watch.** A newer build machine can introduce a newer glibc
symbol or CPU instruction. The [published library floor](status.md#native-artifacts)
of glibc 2.28 applies to Goldberry's Linux libraries. Establish the
application's actual minimum from the full executable and dependency set,
then test that baseline. Keep musl and fully static builds separate.

## Linux ARM64

**Experimental.** The [stock compiler](verification.md#single-host-build-matrix)
failed the architecture check. The Linux x64 builder now uses the ARM64
measurements from the nightly catalog, a matching CE 25i6 target JDK
and an AArch64 GNU compiler with its glibc sysroot. The application
and a separate probe passed [emulated checks](verification.md#linux-arm64-cross-build).
The physical ARM64 comparison below remains open.

The [Mac builder](verification.md#apple-silicon-to-linux-arm64) uses the
same measured target JDK with Clang and LLVM LLD. It switches from
kqueue to epoll for the application.

The two Linux platforms both use epoll, but their JDKs inline different
values for `O_NOFOLLOW` and `O_DIRECT`. The private builder selects the
ARM64 bodies of five Unix file methods in the image and preserves the
x64 bodies for HotSpot. The image also selects the Linux AArch64 FFM
linker. All eight generated C files must match the measured fingerprints
and ordered rows before analysis. [ADR-0830](snapshot/adr/0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)

1. On an ARM64 Linux runner, generate the target CAP export and record
   the AArch64 CE inputs, CPU baseline, glibc sysroot, page size and
   deployment environment. Compare against a native ARM64 Counter.
2. On x64, prove the AArch64 backend, Linux AArch64 FFM calling convention
   and target CPU features with a minimal executable. Retain Linux
   providers where they agree. Inspect architecture-dependent constants,
   structure offsets and code initialized in the image heap.
3. Emit AArch64 ELF and link for `aarch64-linux-gnu` with the matching
   sysroot, GraalVM runtime and `linux-aarch64` libraries. Check for
   accidentally selected x64 archives, AArch64 relocations, interpreter,
   segment alignment, symbol versions and the complete library graph.
4. Run the moved executable on real Linux ARM64. Exercise callbacks,
   atomics, virtual thread I/O and memory mapping. Test each advertised
   page-size configuration and record which machines passed.

**Drift to watch.** A matching CPU name cannot establish compatible
memory layouts, page sizes or compiler features. Never copy the Mac's
16 KiB setting into this profile by analogy. Reuse the Linux x64 ELF
checks with target-specific limits and negative fixtures for wrong
architecture, loader and libc version.

## Windows x64

**Experimental.** Follow [Build on Linux without Docker](../native/windows-cross/README.md#build-on-linux-without-docker)
to produce `probe.exe` and `counter.exe` with Linux `lld-link`, the
Windows CE static libraries and the Microsoft CRT and SDK import
libraries. Use [Run on Windows](../native/windows-cross/README.md#run-on-windows)
to check the executables. Wine is optional for local testing.

The [stock compiler](verification.md#single-host-build-matrix)
failed while loading `WinNTFileSystem`. The [private CE 25i6 builder](../native/windows-cross/README.md)
now generates [AMD64 COFF objects](verification.md#windows-x64-objects)
for a provider probe and the woven Counter. It compares seven C queries
to the measured Windows export and checks the generated JNI references
against the Windows JDK. The [Gradle task](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
uses the application's woven JAR and the host's `lld-link` on Linux x64,
[Linux ARM64](#linux-arm64-host)
or [Apple Silicon](verification.md#apple-silicon-to-windows-x64).
The Mac probe links a small PE before compiling the application.
[ADR-0836](snapshot/adr/0836-the-windows-object-writer-uses-the-target-cpu.md)
explains the COFF machine selection and import aliases.
The standalone [Docker check](../native/windows-cross/README.md#local-docker-check)
uses a private Linux image containing MSVC, the Windows SDK and Wine.
[ADR-0831](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)

The [Windows handoff](../native/windows-cross/README.md#windows-handoff)
packages the control inputs and both objects. The Windows JVM ran both
programs under Wine. The [reference comparison](verification.md#windows-link-and-control-kit)
exposed missing Windows security and Winsock symbols. The
[updated builder](verification.md#windows-provider-and-call-state) checks
for SunMSCAPI and Windows error capture before handing off either object.
The [MSVC link and offscreen checks](verification.md#windows-msvc-link-under-wine)
passed under Wine. Repeat the following on Windows before qualification.

1. On a Windows x64 runner, use the [GraalVM Windows prerequisites](https://www.graalvm.org/jdk25/reference-manual/native-image/#prerequisites)
   to build a native control. Export CAP data and fingerprint the Windows
   JDK, MSVC toolset, Windows SDK, runtime and import libraries. Record
   the target subsystem and runtime requirements.
2. On Linux or macOS, supply the image with Windows classes, path handling,
   networking, file and asynchronous I/O providers. Keep host providers
   in the compiler process. Check the [Windows x64 calling convention](https://learn.microsoft.com/en-us/cpp/build/x64-calling-convention?view=msvc-170),
   including FFM argument passing, callbacks and structure layouts.
   Emit AMD64 COFF and inspect relocations, symbols and unwind records.
3. Use an explicitly selected Windows runner to link the object with the
   target JDK libraries, MSVC and Windows SDK. Inspect the [PE32+ image](https://learn.microsoft.com/en-us/windows/win32/debug/pe-format)
   for the machine, subsystem, entry point, imports, delay imports and
   exception tables. Start with [embedded or dynamic linkage](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable)
   for `goldberry.dll` and resolve supporting DLLs recursively.
4. Move the app to a clean Windows x64 machine without developer tools.
   Check DLL discovery, paths containing spaces and non-ASCII characters,
   file sharing, rename and delete behavior, sockets, callbacks and the
   common UI checks. Compare results with the MSVC control.

**Local link milestone.** [LLVM's COFF driver](https://lld.llvm.org/windows_support.html)
also linked the objects on Linux using the Microsoft runtime and SDK
libraries. Both programs passed under Wine. Keep SDK and MSVC files out
of the catalog. Test both linker outputs on Windows before promotion.
Authenticode signing and MSI packaging remain separate release steps.

**Drift to watch.** The host and target can both be x64 while disagreeing
on C type sizes, calling convention, path syntax and system APIs. A
changed SDK or C runtime can also introduce imports absent on an older
Windows installation.

## macOS ARM64

The [Gradle task](snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
uses the app's entry point and target metadata with the same runtime
and link checks. [Verification](verification.md#gradle-windows-and-macos-cross-builds)

Linux x64 can compile, link and ad hoc sign the [Goldberry counter](../native/macos-cross/README.md)
for Apple Silicon using GraalVM Community Edition (CE) and LLVM, without
an Apple SDK on Linux. The resulting ARM64 executable ran on Apple
Silicon with its original Linux signature. The user confirmed that the
visible counter responded to a click. The prototype still uses a
Mac-generated ABI export and the matching macOS JDK as build inputs.

Two linkers have processed the same application object. Keep their
results separate.

| Build | Evidence | Remaining check |
|---|---|---|
| [Linux compile and LLVM link](verification.md#linux-link-without-an-apple-sdk) | The Mac reports match the Linux binary's SHA-256. File operations, offscreen rendering, simulated click and a manual UI click passed. | Record Reset behavior and test on the oldest supported and a current macOS release. |
| [Linux compile and Apple Clang link](verification.md#apple-silicon-link-and-runtime-check) | A relocated copy passed file operations, native library loading, a styled pixel check and an offscreen click. The interactive process exited successfully. | Its report contains no UI assertions. Confirm visible **Press me** and **Reset** behavior manually. |

Both executables passed the same automated checks despite different
direct library dependencies. macOS 14 is the minimum version encoded
in the images. The reports omit the test Mac's OS version. Both reports
precede the [poller correction](verification.md#local-runtime-drift-inspection).
The [new kit](verification.md#apple-silicon-socket-and-reset-checks)
records the OS version and tests socket I/O and Reset.

### Build routes for Apple Silicon

From Linux x64 or ARM64, use [`goldberryCrossCompile`](snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
for the local LLVM link or the [prototype scripts](../native/macos-cross/README.md#generate-the-object)
to compare both linkers. The Gradle command
`./gradlew goldberryBuildTargets -Pgoldberry.targets=macos-aarch64`
selects a configured hosted build from Linux.

| Route | Where Native Image runs | Where linking and testing happen |
|---|---|---|
| Local native build on Apple Silicon | Developer's Mac with `nativeCompile` | Same Mac |
| Hosted build from Linux | Configured Mac runner checks out the requested commit and compiles the app | Same runner |
| Local cross-build with LLVM | Private Linux x64 or ARM64 builder uses the matching Mac JDK as data | Linux links and ad hoc signs. A Mac verifies and tests a copy. |
| Alternative split build | Same Linux builder | An explicitly selected Mac receives the object, links with Apple Clang and tests it. |

The cross-build can reduce work on the Mac by moving analysis, code
generation and heap construction to Linux. Measure time and transfer
cost before promising savings.

### Prepare once for a supported toolchain

Goldberry CI would run `bash native-build.sh --export-abi` on Apple
Silicon with the selected GraalVM CE and Xcode
Command Line Tools. Native Image's C annotation processor (CAP)
measures the target's C constants and memory layouts. The counter used
eight cache files containing 1,625 query rows, including repeated keys.
The current exporter also fingerprints the generated C and selected
Mac JDK files. The original Counter ran with the earlier export format.

Add the Mac manifest and approved export to the [shared catalog](#one-toolchain-catalog)
after reviewing the measurements and redistribution terms. Record the
Xcode and SDK versions, deployment floor, page size and linker route.
A project can supply its own trusted Mac export for additional queries.

### Generate the Counter object

The prototype uses the woven Counter fixture directly. The proposed
plugin would apply the [common build flow](#gradle-build-flow) to the
consumer project. Use the matching macOS CE archive as data. Extract
the selected JMODs, static libraries and symbol manifests. Stage the
`macos-aarch64` classifier and the target's native dependencies.

Patch a private copy of the Linux builder. Generate the application's
C queries, compare them with the Mac export and disable host C fallback.
Compile for `darwin-aarch64` with the target providers, 16 KiB pages and
an executable entry point. Stop at the relocatable ARM64 Mach-O object.
Check its public `_main`, heap, relocations, deployment command and
static JNI imports. Discard the private builder and record the input and
object digests before selecting one of the two link routes.

### Link on Linux without an Apple SDK

The prototype performed the [Linux link](../native/macos-cross/README.md#link-on-linux)
in the extracted development kit with the same CE archive.

The [link driver](../native/macos-cross/linux_link.py) reads ten static
archives from the measured Mac JDK. Seven supply Java runtime libraries
(`java`, `nio`, `net`, `extnet`, `zip`, `prefs`, `management_ext`). Three supply Native Image
support (`jvm`, `libchelper`, `darwin`). The system libraries themselves
are provided by macOS when the app runs.

For each external symbol the linker needs the name of its provider.
The driver reads the two-level Mach-O symbol tables of seven clients in
that JDK, without executing them. They are `native-image`, `libnio`,
`libnet`, `libjava`, `libjvm`, `libmanagement_ext` and `libnative-image-agent`. An undefined symbol's
library ordinal identifies a dependency in that client's load commands.
The driver excludes weak and unattributed imports, rejects conflicting
providers and checks networking imports against the target's `libnet.dylib`.
It writes temporary TAPI v4 text stubs describing those names for
`libSystem`, `libobjc`, CoreFoundation, Foundation and CFNetwork.

LLVM `ld64.lld` 21.1.8 runs with `-Z` and `-ignore_auto_link` to disable
default searches and implicit dependencies. An unknown required name
fails the link. The driver uses `-dead_strip`, `-dead_strip_dylibs` and
`-S` to remove unused code, unused library references and the debug
map containing temporary paths. It requests chained fixups and
`-adhoc_codesign`. The temporary stubs are discarded after the link.

For the original Counter, the [executable checks](../native/macos-cross/linked.py) matched 193
imported names to their recorded providers and checked the chained
imports. They also checked the 16 KiB-aligned heap and the hashes of
11,606 signature blocks. This is a limited set of observed imports.
It gives no assurance that other applications will link or that every
symbol exists on the oldest target OS.

Copy the complete `linux-linked/` directory to an Apple Silicon Mac.
Inside it, run `bash smoke-object.sh --ui`. Xcode Command Line Tools
are needed only to verify the file. The Mac needs no installed GraalVM
and performs no relink. Keep the original checksum and signature intact
so the test covers the exact Linux output. The script rechecks one
[relocated copy](verification.md#apple-silicon-launch-retry) across
retries and starts the interactive run only after the offscreen checks
pass. Each process gets fresh working, home and temporary directories.

### Alternative link on a Mac

Copy the [object kit](../native/macos-cross/README.md#link-and-test-on-apple-silicon)
in `darwin-object/` to a Mac with the matching installed CE JDK and
Xcode Command Line Tools. Apple Clang resolves the ten archives
against the Mac's own SDK. Run the following on the Mac.

```sh
bash link-object.sh
bash smoke-object.sh --ui
```

The Apple-linked control lists eight direct system libraries. The LLVM
executable lists four. Both loaded Goldberry's embedded dylib successfully.
Neither executable requires a JVM at runtime.

## What can drift?

The Mac experiment provides concrete examples for the other ports.
The highest risk is a build that links successfully with host behavior
compiled into it. An earlier ARM64 object used Linux's append flag
(`0x400`), which requests truncation on Darwin. The matching C measurements
were already correct. The wrong value came from Java bytecode in which
`javac` had inlined a constant. The [builder](../native/macos-cross/DarwinBuilder.java)
now selects Mac method bodies in the affected Unix filesystem and socket
classes while keeping the compiler's own filesystem usable on Linux.

### Local runtime drift checks

**Every build must check its own output on the developer's machine.**
A successful CI run for the same GraalVM release cannot detect a change
to this application's reachable methods or build-time initialization.
Run the checks without launching target code or contacting a target runner.

The [Linux → macOS Counter prototype](../native/macos-cross/README.md#inspect-runtime-drift-on-linux)
implements three checks. [Local verification](verification.md#local-runtime-drift-inspection)
records results from the original and corrected objects.

1. **Before analysis**, read the final patched class files and compiled
   substitutions as data. Compare each selected Darwin method body to
   the target JMOD and the compiler branch to the Linux JDK. Resolve
   overloads by descriptor and compare instructions, constants, branch
   targets and handlers with fresh constant-pool indexes. Verify the OS,
   architecture, filesystem, selector, async I/O and FFM substitutions.
   The standalone `--check-only` command stops before code generation.
2. **After analysis**, inspect the same build's call tree and initial
   heap histogram. Require target filesystem, kqueue and FFM methods
   and an Apple Silicon linker in the heap. Reject reachable Linux NIO
   or x64 FFM implementations and instances of those types in the heap.
   Record the evidence under `runtime_analysis`. The histogram reports
   types and counts. It cannot expose the value of every field.
3. **Before publishing the object**, inspect ARM64 instructions in
   the actual `counter.o`. Bind the append and truncate tests to the
   values they apply and compare them with the target JDK's
   `UnixConstants`. Check the kqueue poller and the default counts
   passed to both poller setup calls. Record `runtime_inputs` and
   `runtime_code` alongside the object digest in `inspection.json`.
   The Linux linker checks the machine code again when importing an object.

This found a second real leak in the original Mac-tested Counter.
The code used kqueue but retained Linux's CPU-based read poller count.
The Mac provider inherits a default of one reader and one writer.
The builder now selects the target poller policy for the image while
retaining the Linux behavior for the compiler. The original successful
UI click did not exercise this distinction.

**Each port needs its own checks.** Use the target JDK and measured ABI
as references. For Linux verify epoll, the correct x64 or AArch64 native
calling convention and target page assumptions. For Windows verify Windows
paths, the x64 ABI and Windows I/O providers. For Darwin verify kqueue,
file flags and the Apple Silicon ABI. Bind checks to reachable operations.
Do not infer behavior from a literal found anywhere in a binary. For
example, `0x400` is valid for one Darwin branch and destructive in another.

Report a mismatch with its method, expected target value and observed
value. If a required instruction pattern is unrecognizable, report
**unverified** and stop before handoff. Distinguish this from evidence
of a wrong value. Other unexamined methods remain a coverage limitation.
These checks do not prove every runtime path, native call or heap value.

### How to check drift between systems automatically

Compare a new host and target pair with the last passing pair for the
same build direction. Then compare the cross-built application with a
native build **on the same target machine**. The first comparison tells
us what changed. The second tells us whether the application behaves
correctly on its destination.

**On each developer build**, run the [mandatory tool check](#mandatory-tool-check-and-installation-hints)
and [local runtime drift checks](#local-runtime-drift-checks). A developer
with matching cached inputs can build offline without a target runner.

**In CI**, run the comparison whenever the toolchain, SDK, runner image,
adapter or native dependencies change. Repeat on a schedule to catch
changes behind unchanged version labels. Use the same fixture revision,
application options and target libraries for the native and cross builds.

| Comparison | What CI compares | Decision |
|---|---|---|
| Host JDK vs target JDK | For both the last passing and candidate pairs, record target-only, host-only and differing classes. Compare methods by module, class, name and descriptor. | Run the local gates in CI too. Test newly divergent reachable methods and changed substitutions. Stop if a required patch no longer applies or target code retains a known host-only value. |
| Generated C vs target measurements | Compare normalized C per directive, then compare fresh target values by key, repetition count, size, signedness and offset where applicable. | Changed source or SDK inputs invalidate reuse. Measure again on the target. Missing or conflicting measurements block compilation. A complete new export can qualify automatically. |
| Candidate binary vs target requirements | Check architecture, CPU baseline, entry point, alignment, imports and library providers. Check ELF loader and symbol versions, PE imports and unwind data, or Mach-O deployment target and signature. | Fail on an invalid image, unresolved dependency or unsupported API. Different file hashes or valid linker-specific dependencies alone do not fail the comparison. |
| Cross-built vs native-built behavior | Run both executables in separate clean directories on the same target OS and CPU. Compare structured results and assert the expected outcome of each test independently. | A cross-only failure blocks that route. If the native control fails too, investigate the fixture or target environment before promotion. |

For Java methods, use the JDK Class-File API to compare instructions,
resolved constants, field and method references, and branch targets.
Ignore debug tables and constant-pool numbering. Compare the actual
method bodies even when the list of differing classes stays unchanged.
Check the image's selected implementations after substitutions. When
reachability is uncertain, retain the finding for a focused target test.

For example, seed a temporary file with `A`, append `B` using the
application's Java file API and read back the bytes. Require `AB` from
both executables. A result of `B` exposes truncation even if the ABI
export and binary inspection both passed. Apply the same pattern to
selector and FFM provider selection, virtual-thread socket I/O, native
callbacks, library loading and Counter's increment and Reset actions.
Normalize temporary paths, ports and process IDs. Preserve returned
bytes, error codes, provider names and UI values.

Where two linkers are available, link the **same cross-built object**
both ways. On Apple Silicon, if only the Linux-linked executable fails,
inspect the LLVM link, import map and signature first. If both links
fail the same test while a native Mac build passes, inspect the shared
object, Java substitutions and initial heap first.

Save a per-route `drift.json` with the baseline and candidate IDs, input
digests, changed fields, expected and observed values, tested executable
digests and links to the job logs. Record the verdict in the catalog's
verification entry. Missing, skipped or stale required tests leave the
candidate unqualified. Keep the last passing eligible entry available
while CI investigates. A new direction without a baseline must pass the
full native comparison before becoming a default.

### What changed in four installed compilers?

We used the same Counter, Mac 25.6.5.1 JDK and Apple Silicon measurements
for all four [Linux preflights](verification.md#macos-toolchain-drift).
In the original comparison every compiler selected **the same 19 Java
methods** for replacement. The later poller fix adds two more.
Looking only at those methods would have missed a real change.

| Linux GraalVM CE | C rows requested | Shared `java.base` classes with different bytes | Result against Mac 25.6.5.1 |
|---|---:|---:|---|
| 25.2.4 | 1,601 | 211 | Source revisions differ. Export has 24 extra rows. |
| 25.3.4.1 | 1,601 | 209 | Same two differences |
| 25.4.4.1.1 | 1,601 | 209 | Same two differences |
| 25.6.5.1 | 1,625 | 35 | Ready to build the object |

The extra rows describe seven constants (`EACCES`, `EISDIR`, `ENOENT`,
`ERANGE`, `O_CLOEXEC`, `S_IFMT`, `S_IFREG`) and the `st_ctime` field of
`struct stat`. Each needs three properties. Surplus values alone do
not prove a runtime failure. In the other direction, a newer compiler
could need values absent from an older export. We had no matching Mac
JDKs for the three older compilers, so these results concern mixed pairs.

The 25.3 and 25.4 compilers requested the same rows but generated
different C for `BuiltinDirectives`. The newer code made conversions
explicit in signedness tests. Compiling just those standalone probes
on Linux gave identical results for all 54 rows. A source change
justifies measuring again. By itself it does not establish an ABI break
on macOS. A matching new pair can go through the same checks without
editing a version list.

Compiler features can also change independently of the Java language
level. The [native Mac control](verification.md#apple-silicon-counter-prototype)
failed on CE 25.0.2 during analysis of `linkToNative` and passed on 25i6.
The Linux experiment initializes the downcall holders at runtime, so
that result applies to the control. Each build path needs its own test.

Even the working pair had 35 different shared `java.base` classes.
They include expected platform differences. The number alone says
nothing about reachability or correctness. Inspect how the application
uses them. The kqueue substitution originally left a Linux poller policy
in the image. Network interface
selection and native library name lookup also differ between the JDKs.
Exercise virtual thread I/O, network selection and native library loading
against a native Mac build before extending coverage beyond Counter.

### Which differences should stop the build?

The [prototype preflight](../native/macos-cross/README.md#check-a-toolchain-change)
runs outside Gradle. It applies the same checks during a real build.

| Change | Automated response |
|---|---|
| Different release label, archive compression or installation path | Accept a CE JDK 25 pair if the relevant sources and measured inputs agree. Ignore the local JDK prefix in C includes. |
| JDK, compiler or SubstrateVM source revisions disagree across the pair | Name the mismatched components. Permit diagnostics only. Select the corresponding target build. |
| A target input changed since export | Identify the file. Export again from the selected Mac JDK. Recheck the libraries used at link time against the object report. |
| A query file, expression, key or repetition count changed | Report the affected directives and missing or extra rows. Never guess a measurement or use the host C compiler. |
| Different Java classes or replaced methods | Check both branches of the covered methods, compiled substitutions and emitted instructions locally. Report other class differences for review. |
| New LLVM release | Probe the Darwin driver options. Reject missing features, unresolved imports, incorrect layout or a broken signature. Verify on macOS. |

The exporter records 29 Mac CE 25i6 inputs in `TARGET.sha256` and the C
fingerprints in `QUERIES.sha256`. It keeps the generated C private.
The original 25i6 export lacks both. Its compatibility path recognizes
the original measurements and requires the original Mac archive.
The explicit `--download` option still verifies the one known 25i6
download. A checksum supplied with a file cannot identify its producer.
Same C source also leaves open changes in SDK headers, compiler flags
and measured values. Use a trusted Mac and compare the measurement digest
whenever its build environment changes.

### Counter reference inputs

The following fingerprints identify the local inputs used in this
experiment. Compare release artifacts with trusted upstream records before
promoting any digest into the plugin's catalog.

| Input | Counter baseline |
|---|---|
| [GraalVM CE release](https://github.com/graalvm/graalvm-ce-builds/releases/tag/graal-25.6.5.1) | 25.6.5.1+2.1 (25i6), Java runtime `25.0.5.1+2-jvmci-25.6-b29` |
| Linux x64 CE archive SHA-256 | `d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0` |
| macOS ARM64 CE archive SHA-256 | `19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0` |
| Apple Silicon ABI export SHA-256 | `c617ae495627a9a76d2d4215dc297a4271df70ccabbad48897c6fbff3e40b476` |
| Ubuntu LLD 21.1.8 executable SHA-256 | `6a65863a9eba1af6b6e8969f8e96a5ad4df0e8b705f98491a28b1790ce35718c` |
| Application inputs | Local Goldberry `2026.4-SNAPSHOT`, SLF4J API `2.0.20`, JSpecify `1.0.1` |

### Qualify a Mac update

| Risk | Required check before promotion |
|---|---|
| GraalVM or JDK internals change | Check class and method descriptors, substitution coverage and experimental options. Review the JMOD differences and the method bodies selected by the current adapter. |
| C layouts or provider choices change | Regenerate the export on a trusted Mac. Reject extra, missing or conflicting query rows. Check filesystem, kqueue, FFM and actual native calls on the target. |
| Host values survive analysis | Verify the patched host still works. Compare target behavior with a stock Mac build. Exercise exclusive create, append, symlinks, transfer, flush, truncation and paths containing non-ASCII text. |
| The JDK's imports change | Compare provider maps by symbol and library. Reject unknown, conflicting or unresolvable imports. Check the deployment floor on real macOS, including dynamically loaded APIs. |
| The linker changes | Repeat the link from one fixed object in different directories. Verify entry point, heap layout, chained imports and signature blocks. Reject a corrupt block or changed library ordinal. Verify the exact output with Apple tools on a Mac. |
| Additional libraries change the link | Inspect architecture, minimum OS, JNI exports, load paths and nested dependencies. Test extraction and relocation on a clean Mac. |
| Remote results are stale or incomplete | Test a changed dependency, bad digest, offline cache miss, cancellation and failed Mac run. Reject a response for another revision, target or object. |

Run Linux structural and negative tests on every change. Run the full
counter on Apple Silicon for each candidate toolchain, including the
oldest supported macOS and a current release. Exercise the Linux-linked
candidate, the same object's Apple-linked control and a native Mac build.
Record the complete dependency lists, launch results, file operations,
visible interactions and FFM behavior for each. Add a second application
with custom native dependencies before claiming general support.

Two Linux links from one fixed object produced identical executables.
Independent Native Image compilations have produced different object
hashes. Use each digest to verify that specific artifact in transit.

## What licensing review is needed?

Private experimentation with CE is consistent with a license that
permits modification. Redistribution needs a review of the actual
contents of each deliverable. This note records engineering precautions
and leaves clearance for a specific release to legal review.

### GraalVM editions and modifications

The [GraalVM licensing FAQ](https://www.graalvm.org/faq/) distinguishes
CE from Oracle GraalVM. Both tested CE archives contain matching
`LICENSE.txt`, `LICENSE_NATIVEIMAGE.txt`, `THIRD_PARTY_LICENSE.txt`
and Java base license texts. Keep those exact texts and the relevant
`legal/` subdirectories with the release evidence.

- **GraalVM CE.** Read the [GPLv2 and Classpath exception](https://github.com/oracle/graal/blob/master/LICENSE)
  alongside the headers of the exact JDK and Substrate VM files. For
  designated code, the exception permits linking with independent modules
  under their own licenses, subject to those licenses. It does not make
  derived JDK code an independent module. Check the exception on each
  affected file and preserve it where applicable to modifications.
- **Oracle GraalVM.** The [GraalVM Free Terms and Conditions](https://www.oracle.com/downloads/licenses/graal-free-license.html)
  grant rights for unmodified programs and address output from unmodified
  programs. They also restrict fee-bearing redistribution and recognize
  separately licensed components. Do not assume this patched workflow
  qualifies. Select CE explicitly and refuse a different distribution
  unless its terms and the intended modifications have been reviewed.

### Review what leaves the build

| Deliverable | Distribution review |
|---|---|
| Gradle plugin and development kit | Prefer upstream CE downloads. Keep independent plugin logic separate from any copied or adapted JDK code. The development kit includes the builder, substitutions and host adapter sources. Audit their provenance, headers and license boundaries. |
| ABI measurements | Review the generated data and provenance before publishing. Ship only approved measurements and a manifest. Keep Apple headers, SDK libraries, tools and generated C sources out of the Linux cache. |
| Object kit and native application | Both may contain compiled JDK or Substrate VM code, including modified runtime behavior. Inventory these separately from independent application code and the embedded Goldberry library. Check an object handoff independently of the exception for linking an executable. |
| Modified CE components | For distributed GPL-covered material, preserve required notices and license text, identify changed files and dates and satisfy applicable GPLv2 §§1–3 obligations. Prepare complete corresponding source, modifications and build scripts, or a compliant source offer where available. An upstream URL alone does not document local changes. |

The private Linux builder disappears after the build. Its changes can
still affect the output. Keep the original source revisions, transformation
code and build instructions available. Include applicable Goldberry
[Apache 2.0](../LICENSE), [NOTICE](../NOTICE), [third-party notices](../THIRD-PARTY-NOTICES.md)
and dependency texts for the components actually shipped. The prototype
ZIP is a test artifact. Prepare a separate release package with the
required materials before external distribution.

### Linux and Windows inputs

For Linux, inventory the sysroot packages, startup objects and linked
runtime libraries. Review notices and source obligations per component,
including any statically linked libraries. For Windows, record the exact
SDK, toolset, runtime and DLLs used. Verify which files can accompany
the application before packaging them. Keep build tools and SDKs on the
approved builder or provision them separately. A fingerprint in a
catalog entry gives no permission to redistribute the underlying file.

### Apple tools and release signing

Keep Xcode, Apple SDKs, Apple-supplied framework stubs and signing identities on the
authorized Mac under the [Xcode and Apple SDKs Agreement](https://www.apple.com/legal/sla/docs/xcode.pdf).
The Linux job reads the macOS CE archive and generates its own temporary
linker inputs from imported names. Review their provenance and any
distribution of derived symbol lists separately. Using LLD supplies no
rights to redistribute an SDK. If the plugin distributes an LLVM tool,
include the applicable [LLVM license and notices](https://llvm.org/LICENSE.txt)
and review the exact binary's dependencies.

Ad hoc signing provides no publisher identity. For a public direct-download
release, follow the [macOS packaging plan](gradle-plugin-plan.md#native-distributions)
and [Apple's notarization guidance](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution).
Verify the embedded library's signing and loading under the hardened
runtime, sign nested code and the application with the publisher's
Developer ID, notarize, staple and test Gatekeeper on a clean Mac.
Run these steps in a protected release job with separately authorized
credentials. A successful local launch does not qualify a release.
