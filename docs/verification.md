# Verification

Use this file for outstanding checks and repeatable verification procedures.
When a check stays open, record the revision, environment, command, result
and the capability needed to finish it. Clear completed runs after linking
the evidence from [Answered](TODO.md#answered) or the relevant progress
notes. Keep reusable procedures here.
[Testing](testing.md) covers test design and troubleshooting.

- [Open verification](#open-verification)
- [Build, CI and release](#build-ci-and-release-verification)
- [Feature acceptance](#feature-acceptance)
- [Plugin publication](#single-gradle-plugin-marker) and [native distributions](#native-distribution-acceptance)
- [Documents and audio](#document-views-and-ui-sound-checks)
- [GPU](#gpu), [Media](#media) and [Vulkan AV1 hardware decoding](#vulkan-av1-hardware-decoding)
- [Desktop integrations](#downstream-desktop-verification)
- [Design and web-view checks](#design-and-web-view-checks)

## Open verification

### CI on e74b30b8

2026-12-26, Linux x64, Temurin 25, Gradle 9.9.3 with a private cache.
[Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/51076334728)
passed, including the [Windows fixtures](https://github.com/DigitalSmile/goldberry/actions/runs/51076334728/job/157709633275).
Checked the Actions artifact digests. The Media metadata in `goldberry-maven`
matched the locally generated file with 68 downcalls, including both
widths for VPX initialization and decode.

**Showcase.** [Qodana](https://github.com/DigitalSmile/goldberry/actions/runs/51076334678)
reported one new High finding. The SARIF identified the discarded
`Window.onFrame` subscription in `ShowcaseSmoke.start`. A cleanup callback
still triggered the inspection. The smoke check now owns the listener
and timer and releases both at shutdown. Repeated the [full scan](testing.md#reproduce-a-hosted-run-locally)
with the hosted build `263.8789` and the committed baseline. The gate
passed. Comparing new SARIF fingerprints with CI showed only the removal
of `AutoCloseableResource` (`f3f0ac142b687d8f`). All 101 Moderate
findings were unchanged between scans.

**Cross-builds.** The [CPU run](https://github.com/DigitalSmile/goldberry/actions/runs/51076598087)
recorded its eight successful foreign builds' inputs by 14:10 UTC on
December 22. The [Maven job](https://github.com/DigitalSmile/goldberry/actions/runs/51076334728/job/157726855370)
published modules between 14:25 and 14:27, while the controls resolved
their dependencies. All three native controls passed. The nine reports
showed six input mismatches and three missing Mac uploads.
The [Apple Silicon runner](https://api.github.com/repos/DigitalSmile/goldberry/check-runs/157716503766/annotations)
was never assigned. The handoffs had expired, so the differing JARs
could not be identified individually. Planning now waits for the matching
Snapshot and keeps the per-target input comparison.

**Windows to Mac.** The original Native Image logs had expired.
A [single-route run](https://github.com/DigitalSmile/goldberry/actions/runs/51914349030/job/160506748713)
with the published snapshot reproduced the compiler failure.
`SecurityServicesFeature` found a runtime-initialized `AppleProvider`
in the image heap through the JCE verification cache. Checked the target
`java.base.jmod` against the CE 25i6 manifest and inspected the provider
and nested service bytecode with `javap -p -c`. The Windows builder now
initializes just those two classes at build time. The compiler step
prints the extracted stack trace and retains diagnostic artifacts for
14 days.
The [native Mac control](https://github.com/DigitalSmile/goldberry/actions/runs/51914349030/job/160507955956)
passed on `macos-26`. Its comparison failed because the Windows build
had produced no executable.

Reproduced the image heap error on Linux CE 25i6 with the measured Mac
`apple/security` classes patched into `java.base` and the Apple provider
appended to the compiler's provider list. The probe requested a default
`KeyStore` and a JCE cipher. Without a keystore request, Native Image
omitted the Apple services. With both requests, `native-image -Ob` failed
analysis before the fix. Adding the Windows builder's
`--initialize-at-build-time=apple.security.AppleProvider,apple.security.AppleProvider$ProviderService`
built an executable that found both Keychain service descriptors.

**Nightly manifests.** On [December 23](https://github.com/DigitalSmile/goldberry/actions/runs/51289908235),
[24](https://github.com/DigitalSmile/goldberry/actions/runs/51549112887)
and [25](https://github.com/DigitalSmile/goldberry/actions/runs/51759168059)
all 100 started jobs passed. GitHub reported [runner capacity limits](https://api.github.com/repos/DigitalSmile/goldberry/check-runs/160010502615/annotations)
for all 11 unassigned Mac jobs. Assembly and publication skipped each day.
The December 25 CE 25i6 Mac artifact includes `lib/libnet.dylib` in
`abi.zip`'s `TARGET.sha256`. The workflow now requests one Mac at a time
and still requires all 36 measurements.

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=3 :build-logic:test
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=3 --continue \
    -Dgoldberry.native.library="$PWD/build/linux-cross/host-test/libgoldberry.so" \
    :example:spotlessJavaCheck :example:test --tests '*ShowcaseStartupTest' \
    --tests '*ShowcaseSmokeTest' --tests '*NativeLibraryCheckTest' \
    :core:test --tests '*WindowFrameListenerTest' :native:gradle-plugin:test \
    --tests '*DarwinCrossTest' --tests '*CrossFixtureTest' :native:gradle-plugin:jar \
    :example:pmdMain :example:run -Pgoldberry.example.frames=3 \
    -Dgoldberry.backend.videoDriver=dummy checkMarkdown
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
python3 -B -m unittest discover -s native/macos-cross
actionlint .github/workflows/cross-e2e.yml .github/workflows/toolchains.yml
bash -n .github/scripts/cross-compile.sh
git diff --check
```

Passed 512 build-logic tests, 16 workflow script tests and three Gradle
plugin tests. The embedded Darwin driver matched the source. The first
Darwin test run used a Temurin installation without JMODs. With GraalVM
CE 25i6 on `PATH` all 102 passed. Actionlint 1.7.12 and Bash syntax
checks passed. Simulated missing, successful and failed Snapshot runs
and a failed API lookup with a stub GitHub CLI.

Eight Showcase tests and four frame listener tests passed, as did
Spotless, PMD, Markdown and the three-frame module-path launch.
Ran the rebuilt Showcase JAR with the snapshot modules and all four
Linux x64 classifiers under `xvfb-run -a`. Both `--smoke linux-x64 cpu`
and `--smoke linux-x64 gpu` passed. The first presented six CPU frames.
The second used Mesa lavapipe for five Vulkan frames with no CPU fallback.

**Open.** Verify the patched Windows-to-Mac Showcase on hosted runners,
the full destination matrix after Snapshot publication and the serial
Mac measurements. GitHub can still run out of Apple Silicon capacity.

### Cross-compilation qualification

2026-12-22, work based on `c94ff7b1`. Apple Silicon, macOS 26.7.3,
Gradle 9.9.3, JDK 25, GraalVM CE 25.6.5.1+2.1, Apple Clang 21,
LLD 21.1.8 and a private cache. Used the [pinned candidate](#nightly-ce-manifests)
and a local Maven repository with the matching snapshot modules.
[Profiles](../native/cross/e2e/README.md) · [Plan](cross-compilation.md#gradle-build-flow) ·
[Evidence and promotion](catalog-qualification.md)

**Counter.** Ran the [batch script](../.github/scripts/cross-compile.sh)
with `E2E_PROFILE=counter-batch`, `HOST_ID=macos-aarch64`,
`E2E_PROJECT="native/cross/Counter batch"` and
`TARGET_IDS=linux-x64,linux-aarch64,windows-x64`. Used two Linux sysroots
and the pinned Microsoft archives. After preparation, one offline
invocation compiled all three images with one application weave.
The dry run reused the configuration cache. Checked the separate
manifests against single-target controls. The two Linux binaries passed
in diskless QEMU guests with loopback. The Windows binary passed under
Wine 10 in an x64 guest. TestKit also switched between target sets to
check for stale manifests.

**Showcase.** Built the [standalone fixture](../native/cross/showcase/README.md)
from the actual Showcase sources and generated resources. The relocated
Mac executable passed strict signature verification, Media and Vector
loading and a keyboard interaction in the native HTML preview. The CPU
run presented five CPU frames. The GPU run presented five Metal frames
with new pixels and no CPU fallback on an M1 Pro. JVM negative checks
rejected the dummy driver and each missing optional library.

On Linux ARM64, X11 could expose a prior frame before the preview
mounted. Reproduced the failure and added an offscreen regression for
the repeated frame. The corrected Apple Silicon build passed both smoke
modes in an ARM64 Linux 6.17 guest under Xvfb. The GPU check used Mesa
lavapipe, with five Vulkan composites and no CPU fallback. The preview
uses LiteHTML and works without WebKit or a tray in the guest.

**Cross compiler.** The x64 Linux and Windows Showcase builds exposed a
direct callback method type mismatch in CE's `HighLevelDirectUpcallStub`.
Verified the [target linker selection](snapshot/adr/0839-direct-upcalls-use-the-destination-linker.md)
in the four patched feature initializers. The Windows compiler then
reported a missing `management_ext` JNI archive. Included the target
management archives, their symbol manifests and the SDK's PSAPI library.

Both x64 targets then reported the same register width conflict in the
ThorVG canvas downcall. Reproduced with quick build and `-O1`. Keeping
the descriptor metadata and initializing the Vector holders at run time
removed twelve host downcalls. The cross-built x64 Linux image used the equivalent
separate property exclusions and passed CPU and software Vulkan in an
Ubuntu 24.04 Xvfb guest. The plugin built and verified the Windows PE.
The original Counter also built for Windows with the updated plugin.
Its classifier manifest matched the batch manifest.

The first Windows run under Wine reported a missing VPX decoder downcall.
The process returned zero, but the required success marker was absent.
The published Media JAR contained only the Unix prototypes. Regenerated
the JAR with both widths of C `long` for initialization and decode.
Compared the resulting 68 downcalls with the prior 66. Only the two
Windows signatures were added.
All 18 VPX decoding cases passed against the Mac classifier. A fresh
Mac control with the rebuilt Media JAR passed both presentation checks.
The rebuilt Windows executable passed under Wine 10 and Xvfb, including
the HTML interaction and five CPU frames. The guest emitted a warning
about the missing 32-bit Wine utility and a `tzmappings` diagnostic.
The smoke test does not establish Windows time zone behavior.

| Showcase destination | CPU presentation | GPU presentation | Executable SHA-256 |
|---|---|---|---|
| macOS ARM64 native control | Passed | Metal | `4386d9544d71dac20451ac42d27a59a1574addc9d25c9a7a42a415473100f86f` |
| macOS ARM64 object linked with LLD | Passed | Metal | `719585bf480df5016a99a63e26efd8b6862e77a990f7ffa00bea41ec3075d5f7` |
| Linux ARM64 guest | Passed | Software Vulkan | `35df7350305fa1c719b7f55c5a33b7e73db5426a3f0d15d99ab8925742a90b88` |
| Linux x64 guest | Passed | Software Vulkan | `41358f3663c4c96c242830972127368151328939b41fa87c1a6b6e92c0c30257` |
| Windows x64 under Wine | Passed | Open | `8dca1326a145e8d99f9583bea01ada9638bb2b5282accc0f7bf046c9cb247401` |

These checks used an Apple Silicon compiler. The two Linux images and
the LLD link check used the original Media artifact. The Windows image
and final native Mac control used the rebuilt JAR. These are separate
development checks, outside the same-revision catalog evidence set.

**Snapshot prerequisite.** Inspected all 33 jobs and five annotations
on [Snapshot 51053746578](https://github.com/DigitalSmile/goldberry/actions/runs/51053746578)
at `c94ff7b1`. The [Windows job](https://github.com/DigitalSmile/goldberry/actions/runs/51053746578/job/157632147616)
failed to delete temporary Gradle resolution stores in all five
`crossCompilerUsesTargetExecutableNamesAndClassifiers` cases. The
Maven job was skipped. Stopping the fixture before JUnit cleanup
releases the stores. The focused test passed on macOS with an assertion
that no binary stores remained. Confirm Windows cleanup and snapshot
publication before testing against the new Media artifact.

**Darwin inputs.** Generated a fresh `crossManifest` for CE 25i6 using
the four pinned asset entries in `GOLDBERRY_CE_RELEASE`. Verified all 29
target hashes including `management_ext`. The ABI ZIP digest was
`5af3d02c95ccc2efe78ba01efd00d41907b947e32d1f34dbddc75995046bfce6`.
The two earlier pinned ABI exports resolved the same 29 files.
The ordinary native control lacks the runtime filesystem construction
required by the cross audit. Rebuilt the Mac object with that setting,
16 KiB pages and the cross-build FFM initialization settings. The
analysis, ARM64 code and static JNI checks passed. Linked with the
[Darwin driver](../native/macos-cross/linux_link.py) and measured JDK
inputs. The relocated result passed strict signature verification
and both CPU and Metal interaction checks. This exercised the linker
with an object from a Mac compiler.

**Catalog.** Tested paired reports and independent supplemental evidence
with fixture manifests, temporary Ed25519 keys and a loopback registry.
Verified that staging leaves both tags untouched, rehearsal performs no
writes and explicit promotion advances the verified stable digest. A
missing application marker, changed report, incomplete test list or stale
decision failed. No production key or live registry write was used.

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=2 :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar :native:gradle-plugin:javadoc \
    :build-logic:test --rerun-tasks --continue
./gradlew --offline -Pgoldberry.skipNative=true :example:spotlessJavaCheck :example:test \
    --tests '*ShowcaseSmokeTest' --tests '*NativeLibraryCheckTest' --tests '*ShowcaseStartupTest' \
    :example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
./gradlew --offline -Pgoldberry.skipNative=true :optional:media:foreignMetadata :optional:media:jar
./gradlew --offline -Pgoldberry.skipNative=true :optional:media:spotlessJavaCheck :optional:media:test \
    --tests '*MediaForeignMetadataTest' --tests '*MediaDescriptorsTest' --tests '*NativeStructsTest' \
    --tests '*MetadataGrammarTest' --tests '*NativeLayoutTest' --tests '*LayoutCheckTest' \
    --tests '*VpxDecoderTest' -Pgoldberry.media.libdir="$media"
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
python3 -B -m unittest discover -s native/macos-cross
actionlint .github/workflows/cross-e2e.yml .github/workflows/catalog-promotion.yml
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:qualifyCrossCatalog \
    :native:gradle-plugin:signCrossCatalog :native:gradle-plugin:stageCrossCatalog \
    :native:gradle-plugin:verifyCrossCatalog :native:gradle-plugin:promoteCrossCatalog --dry-run
bash -n .github/scripts/cross-compile.sh
bash -n .github/scripts/cross-tools.sh
bash -n native/macos-cross/link-object.sh
bash -n native/windows-cross/build-object.sh
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
git diff --check
```

Passed 335 plugin tests with 40 conditional skips, 511 build-logic
tests, 40 Media tests with the macOS classifier, seven focused
Showcase tests, three Counter and two standalone
Showcase tests, 16 workflow tests and 102 Darwin tests. The standalone
Windows object, PE and portable probe checks passed. The module-path
Showcase painted three frames. Plugin validation, JAR generation,
Javadoc, Showcase formatting, actionlint, Bash syntax and the catalog
task dry run passed.

**Open.** Run all four profiles on the same pushed revision. The
[previous hosted matrix](#apple-silicon-e2e-allocation) covers the original
Counter only. Check desktop behavior and physical GPU presentation on
each destination, collect minimum and current OS coverage and the
remaining application evidence. Configure the trusted key and required
environment reviewers before an authorized live rehearsal or promotion.

### Apple Silicon E2E allocation

2026-12-22, [run 51043138038](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038)
on `eb803534`, both selectors set to `all`. [Host and target matrix](cross-compilation.md#host-and-target-matrix) ·
[Workflow](../native/cross/e2e/README.md) ·
[Decision](snapshot/adr/0838-cross-builds-run-on-their-destination.md)

**First attempt.** All nine Linux and Windows builds passed, including
the [Windows to Mac poller check](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157597016901).
GitHub [cancelled Apple Silicon](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157600772042)
after 15 minutes without assigning a runner. The [annotations](https://api.github.com/repos/DigitalSmile/goldberry/check-runs/157600772042/annotations)
reported an ARM64 capacity shortage. The [Linux x64](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157610650794),
[Linux ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157610651320)
and [Windows](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157610650731)
logs each showed three passes and one missing Mac upload. No executable
failed its smoke test.

**Recovery.** Requested the cancelled job with its dependents while the
nine handoffs were available. The [Mac job](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157614770740)
acquired a `macos-15` runner. Its native control and all three incoming
Counters passed on macOS 15.8.3. It uploaded three separate builds for
[Linux x64](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157623622371),
[Linux ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157623622477)
and [Windows x64](https://github.com/DigitalSmile/goldberry/actions/runs/51043138038/job/157623622418).
All 14 jobs finished green. Verified the four new `smoke-*` ZIPs against
their Actions digests. The reports cover exactly twelve distinct routes,
four native controls and twelve passing fixture tests. Each destination
reported matching inputs, one control hash and the expected success markers.

**Workflow changes.** The planner accepts the standard [ARM64 images](https://github.com/actions/runner-images#available-images)
`macos-26` (default) and `macos-15`. Both use one shared job. Either
image can encounter [capacity limits](https://github.com/actions/runner-images/issues/15291).
The verifier checks available builds before reporting missing uploads.
The cancellation diagnostic identifies the upstream job and recovery options.

**Local checks.** With JDK 25, Gradle 9.9.3 and a private cache, all
508 build-logic tests and 12 workflow tests passed. The planner
preserved every route and control for both images. Checked the actual
`all`/`all` planner outputs, which differed only in the Mac runner label.

On macOS 26.7.3, verified the same three incoming ZIP digests, origins,
catalog, inputs and executable hashes. All three passed signature and
relocation checks alongside the local control. Replayed the
[target action](../.github/actions/cross-target/action.yml)
in one isolated checkout with CE 25i6, Apple Clang 21,
LLD 21.1.8 and cached toolchains. Ran `goldberryCrossCompile e2eInputs`
and `cross_e2e.py stage macos-aarch64 "$target"` separately for each
destination. Verified all three handoffs, including the revision,
catalog, dependency classifiers and executable hashes. The two Linux
Counters passed `--smoke` under QEMU and the Windows Counter passed
under Wine 10 in a diskless x64 guest.

```sh
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
actionlint .github/workflows/cross-e2e.yml
bash -n .github/scripts/cross-tools.sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=3 :build-logic:test --rerun-tasks --continue
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
git diff --check
```

Actionlint, Bash syntax, Markdown and whitespace checks passed.

**Open.** The hosted recovery used the original workflow. Verify
the new `macos-26` dispatch default on the next [manual run](../native/cross/e2e/README.md).

### Windows host TCP hooks

2026-12-22, [run 51029850958](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958)
on `d26780c6`, both selectors set to `all`. Reviewed all 14 jobs and
the failure and cancellation annotations. [Windows host](cross-compilation.md#windows-x64-host) ·
[Decision](snapshot/adr/0837-the-windows-builder-retains-its-host-runtime.md)

**Hosted.** All six Linux-origin builds passed. Windows built both
Linux images. On [x64](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958/job/157577760867)
and [ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958/job/157577760924)
the native and other Linux Counters passed, but the Windows-built
Counter threw `NullPointerException` in `NetHooks.beforeTcpBind`.
The [Windows to Mac build](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958/job/157567727046)
failed its `KQueuePoller.poll` reachability check. The
[Windows destination](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958/job/157577761121)
passed its control and both Linux builds. All three destinations also
reported missing Mac uploads. GitHub cancelled the [Mac job](https://github.com/DigitalSmile/goldberry/actions/runs/51029850958/job/157567725583)
before assigning a runner due to [capacity](https://api.github.com/repos/DigitalSmile/goldberry/check-runs/157567725583/annotations).

**Reproduction.** On macOS 26.7.3 with CE 25i6, used the merged
`NetHooks` bytecode with a predicate selecting Windows in the compiler
JVM and Unix in the image. The Windows initializer skipped the provider.
The Linux ARM64 guest reproduced the exception at `NetHooks.java:83`.
The Mac control reproduced both the missing method and the exception.
Changing only `--initialize-at-run-time=sun.net.NetHooks` restored
the provider and the reachable path through bind to virtual thread I/O.
The Darwin analysis, ARM64 code and static JNI audits passed without
changes. Linked the 16 KiB page object with LLD and verified the signature.
Both Linux QEMU guests and the relocated Mac Counter passed `--smoke`.
These controls used a Mac compiler, with the Windows branch simulated.

**Mac comparison.** Verified both Linux-built Mac ZIPs against their
Actions digests. The local Mac classifier differed from the CI inputs.
Rebuilt the control with the matching Sonatype snapshot
`2026.4-20261221.204006-24` in a separate repository. The
[destination verifier](../.github/scripts/cross_e2e.py) confirmed the
revision, catalog, dependencies, executable hashes and signatures.
Both downloads and the control passed after relocation.

**Checks.** Both Linux argument tests and the Mac argument test failed
before the fix. Repeated the [JDK input checks](#windows-x64-host)
on all 556 patched classes, including the Unix provider allocation.
Used Gradle 9.9.3 with a private cache and JDK 25, with CE 25i6 for the
Counter and Darwin tests.

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar :native:gradle-plugin:javadoc \
    :build-logic:test --rerun-tasks --continue
./gradlew --offline -p native/cross/e2e --no-daemon --configuration-cache --max-workers=1 \
    -Pgoldberry.repository="$repo" test nativeDistribution e2eInputs -Pgoldberry.targets=macos-aarch64
python3 -B -m unittest discover -s native/macos-cross
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
actionlint .github/workflows/cross-e2e.yml
bash -n .github/scripts/cross-tools.sh
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
git diff --check
```

Passed 328 plugin tests, 507 build-logic tests, three Counter tests,
101 Darwin tests and nine workflow tests. The plugin skipped 40
conditional tests. Plugin validation, JAR generation, Javadoc,
actionlint, Bash syntax, Markdown and whitespace checks passed.
The module-path Showcase painted three CPU frames.

**Follow-up.** All three Windows-built Counters passed on their
destinations in the [fourth run](#apple-silicon-e2e-allocation).

### Windows host provider discovery

2026-12-22, [run 51006211491](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491)
on `bf7d9731`, both selectors set to `all`. [Host plan](cross-compilation.md#windows-x64-host) ·
[Provider decision](snapshot/adr/0837-the-windows-builder-retains-its-host-runtime.md) ·
[E2E workflow](../native/cross/e2e/README.md)

**Build jobs.** All six Linux-origin builds and Mac to Linux ARM64
passed. The three Windows builds passed the tool and ABI checks. The
[Linux x64](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157471705265),
[Linux ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157471705185)
and [Mac](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157471705292)
logs all named `crypt32` and `ncrypt` during analysis, then reported
`Missing static library for built-in JNI library: sunmscapi`.
CE 25i6 discovers services from the live JVM before the image field
transformations apply. The private JVM now gets the Unix provider
order at startup and checks it before analysis.

GitHub cancelled the Mac builds for
[Linux x64](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157471705140)
and [Windows x64](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157471705206),
and the [Mac comparison](https://github.com/DigitalSmile/goldberry/actions/runs/51006211491/job/157481527794)
before assigning a runner. All three annotations reported hosted runner
capacity. The [target action](../.github/actions/cross-target/action.yml)
keeps the three Mac-origin builds on the same allocation as the Mac
control. The full matrix still checks twelve routes against four
native controls.

**Destinations.** Both Linux destinations and Windows passed their
controls and every Counter they downloaded. The jobs reported only
missing handoffs. The Linux x64 job successfully read its sole
download after the [previous fix](#hosted-cross-compilation-e2e).
Checked the two Linux-built Mac artifacts against the Actions digests,
revision, catalog, signatures and executable hashes. Rebuilt the Mac
control with the matching snapshot classifier. All dependency hashes
agreed. The two artifacts and the control passed `--smoke macos-aarch64`
after relocation on macOS 26.7.3. Windows had no Mac image to compare.

Replayed all three outgoing Mac builds in one checkout using the target
action's command with offline inputs. Each Gradle invocation produced
an independent handoff. Verified each result's catalog, host, target and
executable digest and checked that each dependency manifest contained
the target classifier. The planner tests exercise all 25 host and target
selections, including the four invalid self-pairs.

**Local reproduction.** Used a private copy of Mac CE 25i6 with the
Windows CE provider module and provider settings. The modular Counter
reproduced the hosted analysis failure. With the new guard and the
overlay omitted, setup rejected the active SunMSCAPI provider. With
the overlay, all three controls completed analysis and linking without
the Windows libraries. The Mac image passed signature verification
and the Counter checks. The Linux images used the Mac-to-Linux
compiler patches and passed in diskless QEMU guests.

| Destination | Local control SHA-256 |
|---|---|
| macOS ARM64 | `ac1008968fc01a148e69939f64592b9739773054b02e7fc0afcc4bd283650548` |
| Linux ARM64 | `c325d02791b4dab8a8b718f998a5e9319dead82a4fedfd135df303bb6629efe9` |
| Linux x64 | `4844dd3fc89b2ef96b4f646ae14923d3a0d73a85e657dcdba6c9910f66642349` |

Separately, ran the patched Windows CE JVM with `-Xint -Xverify:all`
under Wine 10 in a Linux x64 guest. The [JVM checks](#windows-x64-host)
passed for all three patch sets, including effective provider order,
strong randomness, filesystem and WEPoll operations. The installed JDK
was unchanged. The complete Windows Native Image compiler still needs
a hosted run.

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar :native:gradle-plugin:javadoc \
    :build-logic:test --rerun-tasks --continue
python3 -B -m unittest discover -s native/macos-cross
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
actionlint .github/workflows/cross-e2e.yml
bash -n .github/scripts/cross-tools.sh
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
git diff --check
```

Passed 328 plugin tests, 507 build-logic tests, three Counter tests,
101 Python tests for the Darwin adapter and nine workflow tests.
The plugin skipped 40 conditional tests. Plugin validation, Javadoc,
JAR generation, actionlint, Bash syntax, Markdown and whitespace checks
passed. The module-path Showcase painted three CPU frames.

**Follow-up.** All three Windows builds passed provider discovery on
the [third run](#windows-host-tcp-hooks).

### Hosted cross-compilation E2E

2026-12-22, [run 50993863524](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524)
on `bb3ac2dc`, both selectors set to `all`. Reviewed all 17 jobs and the
failure annotations. Seven foreign builds succeeded, five failed and
all four native controls passed. [Matrix](cross-compilation.md#host-and-target-matrix) ·
[Workflow instructions](../native/cross/e2e/README.md)

| Destination | Run result |
|---|---|
| [Windows x64](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524/job/157439093490) | Both Linux hosts and Apple Silicon passed alongside the native control on Windows Server 2022. |
| [macOS ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524/job/157439093508) | Both Linux Counters passed. The Windows build failed before handoff. |
| [Linux x64](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524/job/157439093369) and [Linux ARM64](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524/job/157439093428) | Both jobs downloaded the other Linux host's Counter into `incoming/`. The verifier looked one directory deeper. Neither Mac nor Windows produced a Linux handoff. |

**Single download.** Replayed the layout of the sole matching artifact.
The old verifier failed on `origin.json`. With the fix it checked the
producer and retained the missing-route and tamper failures. Verified
each downloaded ZIP against the Actions digest, the origin against
the run revision, the dependency hashes against the hosted controls
and the executable hash against its build result. Both relocated
downloads passed `--smoke` in diskless Linux QEMU guests with loopback.

**Mac to Linux.** Reproduced both preflight failures with Apple Clang
21 and the runner's Homebrew LLD 23.1.7 on macOS 26.7.3. The vendor
prefix preceded `LLD`. Both real traces passed after recognizing
the version line while retaining the probe and resolved input checks.
Built both targets in one Gradle invocation with CE 25i6, Gradle 9.9.3,
the [pinned catalog](#nightly-ce-manifests) and local snapshot repository.
Both new Counters passed in the same two guests.

| Linux destination | Hosted Linux build SHA-256 | Corrected Mac build SHA-256 |
|---|---|---|
| x64 | `e21a1d9d758150ecb51a44fe3bffd6f279508769dfc08a87b1734902aa5cf3ce` | `466fe01f770b5ad24be30f807271bbce9de6d5818821adf3a76ec102c937c610` |
| ARM64 | `539e20f71e57a08f4b8e515603361ed5a1c280541d19f1a7414a527931468192` | `993d7e478b0dce47f3c0c9eaab938f58c50d14922ea532bcdafde82991ca35e2` |

**Windows to Linux.** MSYS2 Clang 23.1.7 looked for compiler-rt
builtins absent from the target sysroots. Reproduced that failure and
the unwinder mismatch under Wine 10 with MSYS2 CLANG64 23.1.8.
Using `--rtlib=libgcc --unwindlib=libgcc` in the probe and final link
selects the supplied target libraries. Both C probes passed the trace,
loader, 64 KiB alignment, zlib and glibc checks.

**Windows to macOS.** [Job 157430993969](https://github.com/DigitalSmile/goldberry/actions/runs/50993863524/job/157430993969)
finished generating queries but failed the ABI comparison. Its log
artifact omitted the generated C. Replayed the CE 25i6 writer's Windows
path separators and CRLF against the pinned queries. Before the fix
the Darwin and POSIX directives differed. Translating the separators
in generated system includes restored all 24 source hashes across the
Mac and both Linux targets. All 1,625 Darwin measurements matched.
Changed header names and C expressions still fail verification.

**Checks.** Replacing a snapshot plugin JAR in place initially reused
the old task graph. In a separate fixture, the new input tracking
invalidated the cache after replacement and reused it on a third run.

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar :native:gradle-plugin:javadoc \
    :build-logic:test --rerun-tasks --continue
./gradlew --offline -p native/cross/e2e --max-workers=1 --no-configuration-cache \
    -Pgoldberry.repository="$repo" goldberryCrossCompile --continue \
    -Pgoldberry.targets=linux-x64,linux-aarch64 -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256" \
    -Pgoldberry.linuxX64Sysroot="$x64" -Pgoldberry.linuxArm64Sysroot="$arm64"
./gradlew --offline -p native/cross/e2e --configuration-cache --max-workers=1 \
    -Pgoldberry.repository="$repo" goldberryCrossCheck test e2eInputs \
    -Pgoldberry.targets=linux-x64,linux-aarch64 \
    -Pgoldberry.linuxX64Sysroot="$x64" -Pgoldberry.linuxArm64Sysroot="$arm64"
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
python3 -B -m unittest discover -s native/macos-cross
actionlint .github/workflows/cross-e2e.yml
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
git diff --check
```

Passed 328 plugin tests including 122 cross-compilation tests, 505
build-logic tests, three Counter tests, 100 Darwin tests and seven workflow tests. The
plugin skipped 40 conditional tests, including six cross checks.
Plugin validation, JAR generation, Javadoc, actionlint, Markdown and
whitespace checks passed. The module-path Showcase painted three CPU frames.

**Follow-up.** The [second run](#windows-host-provider-discovery)
passed the earlier preflight, query and single-download checks.

### Linux ARM64 host and end-to-end CI

2026-12-22, working tree based on `57fb1296`. Mac host running macOS
26.7.3, Gradle 9.9.3, GraalVM CE 25.6.5.1+2.1, LLVM 21.1.8. The
diskless ARM64 QEMU guest used Linux 6.17.0-14-generic, glibc 2.39,
4096-byte pages and the Linux ARM64 CE JVM. [Plan](cross-compilation.md#linux-arm64-host) ·
[Workflow instructions](../native/cross/e2e/README.md) ·
[ADR-0838](snapshot/adr/0838-cross-builds-run-on-their-destination.md)

**Split builds.** The ARM64 guest ran the private Linux builder and
generated both foreign objects for the modular E2E Counter. Transferred
the objects to the Mac for inspection and linking with LLVM. Used the
same woven Counter JAR for both, SHA-256
`df1ad1762dda563d2a05fd1812abd6c68dfec8984102567f693383f0cec135a6`.

| Target | Executable SHA-256 | Result |
|---|---|---|
| Windows x64 | `72520fbc0c20ca6c11a9d42b453e572a4385b41102e712423b030f8163aa907b` | COFF and PE checks, Counter under Wine 10 in a Linux x64 QEMU guest |
| macOS ARM64 | `a97252c0416238ebe31e5c2f150bee3b1dc9e5f4864d1bcfd127acb3cd5c78a0` | ARM64 object checks, ad hoc signature, relocated run on Apple Silicon |
| Native Mac control | `1b749a63c260c47b6ac44e74af26d7c41c88ad223a1982663dde8eafa2536af6` | Matched the relocated Mac application output |

The [Windows checks](../native/windows-cross/README.md) validated the
Win64 calling convention, host and target module identities, COFF
relocations, unwind records and PE imports. The standalone Windows
probe also passed under Wine, including the strong random source and
asynchronous channel provider. Both PE files exited zero.

The [Darwin build](../native/macos-cross/README.md) matched eight C
query hashes and 1,625 ABI rows. The first Counter inherited ASCII
filenames from the Linux guest's C locale. It failed on `файл.txt`.
Setting UTF-8 in the image fixed the run without launcher overrides.
The [destination harness](../.github/scripts/cross_e2e.py) verified
both Mac signatures and ran each copy from a separate directory.
All three Counters checked platform providers, Unicode file operations,
virtual thread sockets, weaving, KDL, CSS, offscreen paint, press and Reset.

**Gradle and handoff.** Used a local Maven repository with matching
2026.4-SNAPSHOT dependencies, the local Mac classifier and a private
Gradle cache. With the [pinned catalog](#nightly-ce-manifests), ran

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:jar
./gradlew --offline -p native/cross/e2e --configuration-cache -Pgoldberry.repository="$repo" \
    test nativeDistribution e2eInputs -Pgoldberry.targets=macos-aarch64
./gradlew --offline -p native/cross/e2e --configuration-cache --max-workers=1 -Pgoldberry.repository="$repo" \
    goldberryCrossCompile e2eInputs -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$sysroot" -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
python3 .github/scripts/cross_e2e.py stage macos-aarch64 linux-aarch64
```

The three fixture tests passed. The last command used the workflow's
`GITHUB_SHA` and `CATALOG_SHA256` environment variables. The relocated
ELF from that handoff passed `--smoke linux-aarch64` in the ARM64 guest
with SHA-256 `8a2dbf12580984e3e99f94940abb5382d54897819cf5142c79acf2c34306a883`.

**Repository checks.** With a JDK 25 and Python 3.14, ran

```sh
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar :native:gradle-plugin:javadoc \
    :build-logic:test --rerun-tasks --continue
python3 -B -m unittest discover -s native/macos-cross
python3 -B -m unittest discover -s .github/scripts -p test_cross_e2e.py
actionlint .github/workflows/cross-e2e.yml
bash -n .github/scripts/cross-tools.sh
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
git diff --check
```

Passed 327 plugin tests (121 cross-compilation), 505 build-logic tests,
99 Darwin tests and six workflow helper tests. The plugin skipped 40
conditional tests, including six cross checks for other hosts. Plugin
validation, Javadoc, the embedded JAR source comparison, actionlint
1.7.12, Bash syntax, Markdown and whitespace checks passed. The
module-path Showcase painted three CPU frames.

**Follow-up.** The [hosted run](#hosted-cross-compilation-e2e) exercised
all three Linux ARM64 links. Visible windows, the minimum OS matrix
and full signed qualification remain open.

### Windows x64 host

2026-12-22, working tree based on `57fb1296`. Apple Silicon, macOS
26.7.3, GraalVM Community Edition 25.6.5.1+2.1 (25i6), Gradle 9.9.3
and LLVM 21.1.8. [Plan](cross-compilation.md#windows-x64-host) ·
[Gradle setup](snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64) ·
[ADR-0837](snapshot/adr/0837-the-windows-builder-retains-its-host-runtime.md)

**JDK inputs.** Used the verified Windows x64 CE ZIP and matched Linux
and macOS CE modules. With `pairs/<target>/jmods` containing the four
JDK modules from each archive, run the following from the checkout with
the matching CE JDK on `PATH`. The inspection reads Windows classes as
data and rejects swapped inputs.

```sh
out=$(mktemp -d)
javac -Xlint:all -Werror -d "$out/builder" native/cross/UnixBuilder.java \
    native/cross/WindowsHostBuilder.java native/cross/WindowsHostBuilderTest.java \
    native/linux-cross/WindowsLinuxCompiler.java native/linux-cross/WindowsLinuxCompilerTest.java \
    native/macos-cross/DarwinRuntimeAudit.java native/macos-cross/DarwinProviderAudit.java
javac -Xlint:all -Werror --add-modules org.graalvm.nativeimage -d "$out/substitutions" \
    native/cross/WindowsHostProviders.java native/cross/UnixFeature.java
java -Xverify:all -cp "$out/builder" dev.goldberry.prototype.WindowsLinuxCompilerTest \
    "$windows/lib/svm/builder/svm.jar"
for target in linux-x64 linux-aarch64 macos-aarch64; do
    java -Xverify:all -cp "$out/builder" dev.goldberry.prototype.WindowsHostBuilderTest \
        --inspect "$pairs/windows-x64/jmods" "$pairs/$target/jmods" "$target" "$out/$target"
done
java -cp "$out/builder" dev.goldberry.prototype.DarwinRuntimeAudit \
    "$pairs/macos-aarch64/jmods/java.base.jmod" "$out/macos-aarch64" "$out/substitutions" windows-x64
```

All 556 patched `java.base` classes passed verification (197 per Linux
CPU and 162 for Darwin). The Darwin audit checked seven method bodies
and 20 provider methods. The compiler test rejected a changed CE
factory. The Windows CE driver JAR's argument parser round-tripped a
56,000-character module path with drive letters, spaces, Unicode and
shell characters. A separate argument contained quotes.

**Windows JVM.** Used the Windows CE binaries under Wine 10 in a
diskless Linux x64 QEMU guest with loopback enabled. The first selector
probe found a missing Windows `PipeImpl` constructor. Added Windows
pipe and socket operations to the host branch. For each patch, run the
same host check as the Gradle adapter. In the guest the JDK directory
contained a space and Java ran with `-Xint`. For the current adapter,
use a fresh patch directory and the extracted Unix JDK's `jmods`
and `conf/security/java.security` under `$unix`.

```powershell
java -cp $builder dev.goldberry.prototype.WindowsHostBuilder $patch "$unix/jmods" $target
$providerUri = ([System.Uri](Resolve-Path "$patch/providers.properties").Path).AbsoluteUri
java -Xverify:all "-Djava.security.properties=$providerUri" `
    "--patch-module=java.base=$patch/java.base" `
    "--patch-module=java.prefs=$patch/java.prefs" "--patch-module=jdk.net=$patch/jdk.net" `
    "--patch-module=jdk.sctp=$patch/jdk.sctp" -cp $builder `
    dev.goldberry.prototype.WindowsHostBuilderTest $patch $target
```

All three patched Windows JVM runs exited zero. The tests exercised
Windows file creation and append, the strong random source, WEPoll
selector wakeup, the Windows foreign linker and the Unix call-state
layout. The guest emitted process affinity warnings and a missing
32-bit Wine helper warning. The Windows driver reported CE 25i6.
Its dry run stopped at Visual
Studio discovery. The guest has neither Visual Studio nor `vswhere.exe`.
No Windows-generated executable has been qualified.

**Local controls.** Used the seven pinned Ubuntu packages for each CPU.
Both helper tests passed, including corrupt input and existing-directory
rejection. Apple Clang and LLD linked C probes with the symlink-free
sysroots. Both ELF images required glibc 2.34 and zlib, with the correct
loaders and 64 KiB alignment. A private Mac CE compiler using the Linux
invocation patch built an x64 main that passed under QEMU (Linux
6.8.0-31, glibc 2.39, 4096-byte pages). A native Mac control with the
shared Unix substitutions passed file, separator, FFM and selector
checks. A separate ARM64 probe matched 1,625 Darwin ABI measurements,
linked with `ld64.lld`, passed `codesign --verify --strict` and reported
`MacOsAArch64Linker`.

```sh
python3.14 -B native/linux-cross/test-windows-sysroot.py x64 "$debs_x64"
python3.14 -B native/linux-cross/test-windows-sysroot.py arm64 "$debs_arm64"
python3.14 -B -m unittest discover -s native/macos-cross
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 \
    :native:gradle-plugin:check :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --rerun-tasks --continue
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
```

Passed all 96 Python tests, 323 plugin tests including 117
cross-compilation tests, and 503 build-logic tests. The 39 conditional
skips included five cross checks for other hosts. Plugin validation,
Javadoc, JAR generation and Markdown checks passed. The module-path
Showcase painted three CPU frames. `git diff --check` passed.

**Open.** Run [the three builds](snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64)
on Windows x64 with Visual C++ and LLVM. Start with Linux x64, then
Linux ARM64 and macOS ARM64. Exercise long module paths and a project
path with spaces. Repeat the combined command with `--offline` and
`--configuration-cache`. Verify hashes after copying the distributions,
restore execute permissions, run each probe and Counter on the target
and compare to a native build before signing any qualification report.

### Apple Silicon to Windows x64

2026-12-21, working tree based on `5b626854`. Apple M1 Pro, macOS
26.7.3 (25G342), case-insensitive APFS, Gradle 9.9.3, Apple Clang
21.0.0, LLD 21.1.8 and GraalVM CE 25.6.5.1+2.1.
[Plan](cross-compilation.md#windows-x64) ·
[Setup](../native/windows-cross/README.md#build-on-apple-silicon) ·
[ADR-0836](snapshot/adr/0836-the-windows-object-writer-uses-the-target-cpu.md)

**Inputs and preflight.** Verified the Windows JDK ZIP and ABI against
the [pinned catalog](#windows-x64-objects). The [CRT and SDK](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
matched the plugin's digest pins. Apple Clang produced an AMD64 COFF
probe for `x86_64-pc-windows-msvc`. LLD linked a PE32+ console image
with the CRT and Kernel32 imports. Substituting the ELF driver failed.
The two spellings of each CRT library resolved to the same file.
Preparation passed with no Microsoft archives. The check failed with
a corrupted copy of the CRT and passed after restoring the same file.
Both runs reused the configuration cache, including a relative path
with a space. A second three-target dry run reused the task graph.

**Builder.** The first analysis found the Mac's `en0` interface in
the image heap. The Mac JDK also caches a Darwin library loader policy.
The updated builder keeps both initializers on the host branch only.
The next object write read the JVM's saved AArch64 architecture despite
the AMD64 compiler target. The private COFF writer now selects x86-64.
An early consumer replay reused a cached configuration with an older
buildscript JAR. Used `--no-configuration-cache` for the standalone
builds and checked the extracted builder sources.

The [builder checks](../native/windows-cross/WindowsBuilderTest.java)
passed under `-Xverify:all` on the Mac and in a diskless Linux x64
QEMU guest with the matching CE 25i6 JVM and `-Xint`. The guest built
the patches and checked the JVM only. The checks rejected mixed Mac
and Windows modules, an unpatched COFF writer and the older Mac network
policy. The standalone object, PE, Windows handoff and portable probe
tests passed.

```sh
src=native/windows-cross
plugin=native/gradle-plugin/build/classes/java/main
javac -Xlint:all,-restricted -Werror --add-modules org.graalvm.nativeimage \
    -cp "$plugin" -d "$out/checks" native/cross/UnixBuilder.java "$src"/*.java "$src"/probe/*.java
java -cp "$out/checks" dev.goldberry.prototype.WindowsObjectTest
java -cp "$out/checks" dev.goldberry.prototype.WindowsImageTest
java --enable-native-access=ALL-UNNAMED -cp "$out/checks" dev.goldberry.prototype.windows.probe.WindowsProbeTest
```

**Gradle.** Used separate modular consumers with the plugin JAR and
2026.4-SNAPSHOT dependencies. The Windows probe used its own foreign
metadata. The minimal main checks the OS and CPU. Its object omitted
both polling and process-environment code. The [object checker](../native/windows-cross/WindowsObject.java)
now distinguishes an unused subsystem from a missing provider.

```sh
pin=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
./gradlew --offline --no-configuration-cache goldberryCrossCompile \
    -Pgoldberry.targets=windows-x64 -Pgoldberry.crossCatalogSha256="$pin" \
    -Pgoldberry.crossCatalog="$ZIP" -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
./gradlew --offline --configuration-cache --max-workers=1 goldberryCrossCompile \
    goldberryCrossCompileWindowsX64 -Pgoldberry.targets=windows-x64,linux-x64,linux-aarch64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" -Pgoldberry.linuxArm64Sysroot="$ARM64_SYSROOT" \
    -Pgoldberry.crossCatalog="$ZIP" -Pgoldberry.crossCatalogSha256="$pin" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

The three-target [Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
build prepared one catalog and wove the application once. Each target
had separate metadata, compiler files, executable and `result.json`.
The Windows object had 59,166 symbols and 93,916 relocations. Rechecked
all three Windows objects against the Windows JDK symbol lists, including
IOCP in the probe and woven bindings and actions in Counter. All three
matched seven C queries and 1,451 ABI rows. The measurement tests rejected
a changed C include and a POSIX directive. PE inspection found no delay
imports. Each ZIP contained only the distribution and its verified report.

| Windows x64 program | PE runtime functions | Executable SHA-256 |
|---|---:|---|
| Main | 17,246 | `7b02ba89f07e54235b4da13d323f10ca1c97369344041e799fe0159e57d151a8` |
| Probe | 18,279 | `371e0f0f11d6eced224180a624ca5d7f2ef02ca318e917f03b6407dee695f025` |
| Counter | 30,032 | `d092683650b48f31b0ffd95b2e99abaefc7741a8f6c216842f7663e2f2c1c610` |

**Runtime, 2026-12-21 to 2026-12-22.** Copied the verified executables into a directory with a
space in its name. Used Wine 10.0 and the Windows CE x64 runtime DLLs
in a diskless QEMU 8.2.1 guest with Linux 6.8.0-31, glibc 2.39, two
Haswell virtual CPUs and loopback only. The initial Wine setup lacked
the guest's `zlib1.dll` dependency. After supplying it, the C probe
and main exited zero. The main reported `Windows 10 amd64`. Counter
passed CSS, increment and Reset with `--smoke`.

The Windows probe initially failed to create `файл.txt`. The guest set
`LANG=C.UTF-8` but lacked the locale files. Supplied the matching
Ubuntu 24.04 `libc-bin` locale data and verified the active UTF-8
codeset. Replayed the same PE hashes in one fresh Wine prefix with
the local `bash build/mac-windows/runtime/suite.sh` harness. An
independent Win32 control passed `CreateFileW`, `MoveFileW` and
`DeleteFileW` with `файл.txt` and `新 name.txt`. The Java probe passed
Win64 FFM, error capture layout, SunMSCAPI, Unicode rename, WEPoll,
asynchronous loopback I/O on a virtual thread and the qsort callback.
The main, Win32 control, Java probe, Counter and C link probe all
exited zero. Wine warned about the missing 32-bit setup executable
in the x64-only prefix. No JDK or SDK was installed in the guest.

**Repository checks.** Used a private Gradle cache and JDK 25.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --rerun-tasks --continue --max-workers=4
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
```

Passed 310 plugin tests including 104 cross-compilation checks and 503
build-logic tests. Thirty-eight conditional plugin checks skipped,
including four Linux-only cross checks. An intermediate run compiled
the diagnostics test after the main classes were already built. The
new assertion failed against the old classes and passed after recompilation.
Validation, Javadoc, Markdown and `git diff --check` passed.
The Showcase painted three CPU frames.

**Open.** Compare on clean Windows x64 hardware with a native control.
Record the runtime version, executable hashes and visible button
behavior before qualifying this direction for a signed catalog.

### Apple Silicon to Linux x64

2026-12-21, working tree based on `5b626854`. Apple M1 Pro, macOS
26.7.3 (25G342), Apple Clang 21.0.0, LLVM 21.1.8, Gradle 9.9.3 and
GraalVM CE 25.6.5.1+2.1. [Host plan](cross-compilation.md#adding-another-host) ·
[Guide](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64-on-apple-silicon) ·
[ADR-0835](snapshot/adr/0835-the-mac-to-linux-link-check-is-independent-of-native-image.md)

**Inputs.** The Ubuntu 24.04 amd64 package index matched the SHA-256
in `noble/InRelease` over HTTPS. The [seven packages](../native/linux-cross/sysroot-x64.sha256)
matched the index. Online and offline assembly produced identical
files and symlinks. Tested both architectures, including a corrupt
package, an unsupported architecture and an existing output directory.

```sh
native/linux-cross/prepare-sysroot.sh x64 "$X64_SYSROOT" "$X64_DEBS"
native/linux-cross/test-sysroot.sh x64 "$X64_DEBS"
native/linux-cross/test-arm64-sysroot.sh "$ARM64_DEBS"
```

With the [pinned Linux x64 JDK and ABI](#linux-x64-cross-build),
the [builder test](../native/linux-cross/README.md#check-the-private-mac-builder)
passed for both targets. It rejected the Mac and opposite CPU's
`java.base`. The patched HotSpot JVM retained the Mac filesystem,
kqueue and Mac AArch64 FFM linker under `-Xverify:all`. The x64 builds
matched eight C query fingerprints and 1,625 measured rows. The ARM64
build matched eight fingerprints and 1,571 rows.

**Gradle consumer.** Used the plugin JAR with 2026.4-SNAPSHOT dependencies,
embedded linkage, `-Ob -J-Xmx5g --parallelism=6` and the cached candidate
ZIP. Built a modular main and the [Linux probe](../native/linux-cross/probe/ArmProbe.java)
for `linux-x64` alone. Built the [Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
for both targets with one preparation and one weave.

```sh
./gradlew --offline --configuration-cache --max-workers=1 goldberryCrossCompile \
    -Pgoldberry.targets=linux-x64,linux-aarch64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" \
    -Pgoldberry.linuxArm64Sysroot="$ARM64_SYSROOT" \
    -Pgoldberry.crossCatalog="$ZIP" \
    -Pgoldberry.crossCatalogSha256=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
```

`goldberryCrossPrepare` passed for both JDKs without sysroots. An
ARM64 sysroot for x64 stopped the build at `goldberryCrossCheck`.
With a relative x64 path containing a space, hiding `zlib.h` failed
only the x64 probe. Restoring it passed. Both runs reused Gradle's
configuration cache. A separate x64 C probe printed `1.3` in the guest.

**Runtime.** The x64 ELF reports recorded `/lib64/ld-linux-x86-64.so.2`,
`libz.so.1`, `libm.so.6`, `libc.so.6` and glibc through 2.34.
Verified the staged hashes against `result.json` and the x64 test
ZIPs against the staged files. Copied each executable into a diskless
QEMU 8.2.1 TCG guest with loopback only. The x64 guest used Linux
6.8.0-31-generic, glibc 2.39, 4 KiB pages and two virtual CPUs.
Repeated the [ARM64 guest check](#apple-silicon-to-linux-arm64).

| Program | Executable SHA-256 | Result |
|---|---|---|
| x64 main | `a40547396d8583391eff2d6c93295e36997713b394876d0b442c38a151ca36c7` | Printed `Hello from Goldberry on Linux amd64` |
| x64 probe | `288f87eeb5ccdd6d14ab68c985143936b49f398abeac1ceb4cc644031529e646` | `--x64-control` passed SysV FFM, epoll, symlink refusal, mapped atomic, virtual socket and qsort callback |
| x64 Counter | `b7bbbafd61a6653116aca12c6fd66a8f9757c54fc69430698850f5ee2bd5d319` | `--smoke` passed CSS, increment and Reset |
| ARM64 Counter | `d332cd71a700e77a9f5879795831781684327eaeae4407c1c8a4c1d20adc02ec` | `--smoke` passed CSS, increment and Reset |

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --rerun-tasks --continue --max-workers=4
```

Passed 304 plugin tests including 98 cross-compilation checks and 503
build-logic tests. Thirty-eight conditional plugin checks skipped,
including four Linux-only cross checks. Plugin validation and Javadoc passed.
The [Markdown and module-path command](#mac-to-linux-arm64-link-check)
passed with three CPU frames on SDL's dummy driver. `git diff --check`
and shell syntax checks passed.

**Open.** Compare the same binaries with native controls on physical
Linux x64 and ARM64, including visible increment and Reset, network
interface selection, CPU and page size. Emulation does not qualify
either direction for signed publication.

### Snapshot and Qodana on fb7fa602

2026-12-21, local `master` based on `5667ab56`, macOS ARM64, GraalVM CE
25i6 and Gradle 9.9.3. Reviewed the failed jobs and public annotations
on [Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/50765423558)
and [Qodana](https://github.com/DigitalSmile/goldberry/actions/runs/50765423325).

**Native caches.** Both Linux architectures restored dav1d and ThorVG
build directories from Meson 1.12.1. Meson 1.13.0 refused them at setup.
Reproduced both errors with the repository CMake projects, Ninja, dav1d
1.5.5 and ThorVG 1.1.4. Replayed the [source cache](testing.md#media-and-vector-caches)
in fresh build directories with Git transports disabled. CMake reused
both clones, checked their pinned commits, reapplied the ThorVG patches
and built and installed both static libraries with Meson 1.13.0.
The three cache regression cases failed on the old workflows and passed
after the fix. Ruby parsed both workflow files and the shared Mac action.

**Inspections.** The report contained 105 new findings including five
High ones. Reproduced the ignored lock, slow list lookups and suspicious
collection call in an isolated IntelliJ IDEA 2026.3.2 project. The same
inspection pass also flagged removal of host paths in the new Mac code.
After the fixes a fresh index reported no findings for those inspections
or resource ownership. The Qodana baseline and thresholds are unchanged.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --rerun-tasks --continue
```

Passed 301 plugin tests, including 95 cross-compilation checks, and
503 build-logic tests. Thirty-eight conditional plugin checks skipped.
Plugin validation and Javadoc passed. Repeated the [module-path launch](#mac-to-linux-arm64-link-check)
and [minimal Java cross-build](#apple-silicon-to-linux-arm64) with the
revised plugin. The Showcase painted three CPU frames. The Linux guest
printed `Hello from Goldberry on Linux aarch64` and exited zero.
The executable matched its build report, SHA-256
`25c068005ae50fdc7159d26dc6c9350608714f88225ec30fd0e35abd0445c680`.
The Markdown and staged whitespace checks passed.

**Open.** Confirm both manylinux architectures and the full Qodana scan
on a fresh hosted run. This Mac has no Docker runtime for those images.

### Apple Silicon to Linux ARM64

2026-12-21, working tree based on `5667ab56`. Apple M1 Pro, macOS
26.7.3 (25G342), SDK 26.5, Gradle 9.9.3, GraalVM Community Edition
25.6.5.1+2.1 on both platforms and the [private C toolchain](#mac-to-linux-arm64-link-check).
[Plan](cross-compilation.md#adding-another-host) ·
[Guide](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64-on-apple-silicon) ·
[ADR-0835](snapshot/adr/0835-the-mac-to-linux-link-check-is-independent-of-native-image.md)

Verified the [Linux ARM64 JDK and ABI digests](#linux-arm64-cross-build).
All eight generated C query fingerprints and 1,571 ordered rows matched.
The first analysis exposed the Mac SCTP stubs and a cached Mac network
interface. The adapter now stages the target SCTP implementation and
uses Linux's default interface policy. The Mac driver also needed the
glibc subdirectory containing the Linux replacement `libjvm.a`.
The [builder test](../native/linux-cross/README.md#build-for-linux-arm64-on-apple-silicon)
passed against the target modules. The patched host JVM still reported
Mac OS X on AArch64 under `-Xverify:all`.

Used the plugin JAR in separate projects with Sonatype 2026.4-SNAPSHOT
dependencies, a modular main asserting the OS and CPU, and the
[Counter fixture](../native/gradle-plugin/src/test/fixtures/counter/README.md).
Both used `-Ob -J-Xmx5g --parallelism=6`. With the pinned candidate ZIP
and cached target archive, ran

```sh
./gradlew --offline --configuration-cache goldberryCrossCompile \
    -Pgoldberry.targets=linux-aarch64 -Pgoldberry.linuxArm64Sysroot="$SYSROOT" \
    -Pgoldberry.crossCatalog="$ZIP" \
    -Pgoldberry.crossCatalogSha256=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
```

The dry run reused the configuration cache. Both Gradle results named
`macos-aarch64` as host and `linux-aarch64` as target. The ELF checks
found 64 KiB load alignment, `/lib/ld-linux-aarch64.so.1`, glibc through
2.34, `libc.so.6`, `libz.so.1` and the loader. Each local test ZIP contains
the staged distribution and `result.json`. Verified CRCs, executable bits
and hashes against the build reports.

Booted a diskless QEMU 8.2.1 TCG guest with two Cortex-A53 CPUs, a
Linux 6.17.0-14-generic kernel from Ubuntu 24.04.4 ARM64, 4 KiB pages,
glibc 2.39 and guest loopback only. Copied each executable into an
initramfs with its runtime libraries, including libstdc++ for Counter.
All three exited zero.

| Program | Executable SHA-256 | Result |
|---|---|---|
| Gradle main | `38d87382f96e09aabb81e00ac30da73fe456bce5cac42da1dc23bf5b9c243664` | Printed `Hello from Goldberry on Linux aarch64` |
| [Runtime probe](../native/linux-cross/probe/ArmProbe.java) built separately | `6835ce7970949922574265a6649b647cafd9573af41d5031760f4ca4ee4ad2f2` | Linux AArch64 FFM, epoll, symlink refusal, mapped atomic write, virtual-thread socket and qsort callback passed |
| Gradle Counter | `63138c772599322e39637ddc1c51313e178c7c5c193d1ecbd8fe32f2fe91f101` | `hello --smoke` passed the CSS, increment and Reset checks |

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --continue
python3 -B -m unittest discover -s native/macos-cross
```

Passed 299 plugin tests including 93 cross-compilation tests, 501
build-logic tests, all 90 Mac builder tests, validation and Javadoc.
Thirty-eight conditional plugin checks skipped, including four Linux-only
cross checks. The TestKit case stopped before preparation or compilation
when the Mac lacked a usable sysroot. Repeated the [Markdown and
module-path checks](#mac-to-linux-arm64-link-check) with the updated
builder. Both passed, with three CPU frames. `git diff --check` passed.

**Open.** Compare on physical Linux ARM64 with a native build, including
visible interaction, page sizes and network selection. The emulated runs
do not qualify a signed catalog route.

### Mac to Linux ARM64 link check

2026-12-21, working tree based on `5667ab56`, Apple M1 Pro, macOS
26.7.3, Apple Clang 21.0.0, LLVM 21.1.8, GraalVM CE 25.6.5.1+2.1
and Gradle 9.9.3. [Plan](cross-compilation.md#adding-another-host) ·
[ADR-0835](snapshot/adr/0835-the-mac-to-linux-link-check-is-independent-of-native-image.md) ·
[Setup](../native/linux-cross/README.md#build-for-linux-arm64-on-apple-silicon)

Used a private `ld.lld` and `llvm-readelf` from the conda-forge macOS
ARM64 packages, checked against their archive digests. The Ubuntu
24.04 ARM64 package index matched the SHA-256 in `noble/InRelease`.
Verified all seven package digests and extracted their payloads without
running package scripts. Both online and offline assembly worked.

```sh
native/linux-cross/prepare-arm64-sysroot.sh "$SYSROOT"
native/linux-cross/test-arm64-sysroot.sh "$DEB_DIRECTORY"
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:jar :native:gradle-plugin:validatePlugins \
    :native:gradle-plugin:javadoc :build-logic:test --continue
```

The helper rejected a corrupt package and preserved an existing directory.
The plugin passed 296 tests, including 90 cross-compilation tests.
Thirty-eight conditional tests skipped, including four Linux-only cross
checks. All 501 build-logic tests, plugin validation and Javadoc passed.
In a standalone application using the new plugin JAR, ran

```sh
./gradlew --offline --configuration-cache goldberryCrossCheck \
    -Pgoldberry.targets=linux-aarch64 -Pgoldberry.linuxArm64Sysroot="$SYSROOT"
```

The probe linked against glibc 2.39 and zlib 1.3 with GCC 13 startup
objects. A separate copy linked with the same options had SHA-256
`e47318c1134b22e4c3c763f602e3aed723341a58cc9d940e3a795acb098c5977`.
`llvm-readelf -W -h -l -d -V probe` showed AArch64, entry `0x10740`,
four 64 KiB-aligned load segments, `/lib/ld-linux-aarch64.so.1`,
`libc.so.6`, `libz.so.1`, glibc through 2.34 and no embedded search path.

With configuration-cache reuse, hiding `zlib.h` in a copy whose path
contained a space failed the check. Restoring the header passed. Omitting
the sysroot failed for Linux ARM64 and passed for the Mac target.
`goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 --dry-run`
still rejected the Mac host as expected.

From the toolkit checkout, the Markdown check, `git diff --check` and
the three-frame module-path launch passed. SDL's dummy driver used
the CPU renderer.

```sh
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/macos-aarch64/install/lib/libgoldberry.dylib"
```

**Follow-up.** The same C probe printed `1.3` and exited zero under
the [Linux ARM64 guest](#apple-silicon-to-linux-arm64).

### Apple Silicon Gradle control

2026-12-21, `fb7fa602`, Apple M1 Pro, macOS 26.7.3 (25G342), Apple
Clang 21.0.0, SDK 26.5 and Gradle 9.9.3. [Host plan](cross-compilation.md#adding-another-host)

With Corretto 25.0.5.1 and a private Gradle cache, ran

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:test \
    --tests 'dev.goldberry.gradle.application.cross.*'
```

Passed 84 tests. Four Linux-only checks skipped. The first offline run
lacked `native-gradle-plugin:1.1.21`. The online run resolved it.
Staged 2026.4-SNAPSHOT in a temporary Maven repository with the
`macos-aarch64` classifier built from the installed desktop and WebView
libraries. In a separate [Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
project, ran

```sh
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
    run --args=--smoke test
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
    distZip -Pgoldberry.targets=macos-aarch64
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
    goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 --dry-run
```

The JVM smoke check and JUnit test passed. The Mac-built ZIP passed
CRC inspection. Its launcher includes `-XstartOnFirstThread` and passed
`hello/bin/hello --smoke` after extraction into a path containing a space
and Cyrillic letters. This exercised the stylesheet, increment and Reset
offscreen. The [Linux-built JVM ZIP](#single-host-build-matrix) still needs a Mac run.

The dry run rejected `macos-aarch64 → linux-aarch64` during task selection
as expected. Apple Clang produced an AArch64 ELF object with
`xcrun clang --target=aarch64-linux-gnu -c target.c -o target.o` for an
empty main. A C probe including `stdio.h` lacked Linux headers and
`-fuse-ld=lld` found no linker. The Mac ARM64 probe compiled, linked,
passed `codesign --verify --strict` and ran.

**Mac ABI.** Verified the [CE 25i6 archive](cross-compilation.md#counter-reference-inputs)
against its pinned digest. Set `JAVA_HOME` and `GRAALVM_HOME` to the
extracted `Contents/Home` and supplied the four matching archive URLs
and digests from the [nightly catalog](#nightly-ce-manifests) as
`GOLDBERRY_CE_RELEASE`. From the toolkit checkout, ran

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:crossManifest \
    -Pgoldberry.targets=macos-aarch64
```

The 14,097-byte ABI ZIP has SHA-256
`605e6859ce9eabbfae3f6e8290e30ab0e636d3232e2bb975bc3647bbf70b6f76`.
Verified all 26 `TARGET.sha256` rows against the extracted JDK. Compared
with the hosted macOS 15.8.3 measurement, the only change was the new
`lib/libnet.dylib` entry. Its digest matched the plugin's compatibility
pin. All eight CAP files and query fingerprints matched byte for byte.
The new measurement remains local.

**Native reference.** In the Counter project with CE 25i6, set
`nativeImageArgs` to `['-Ob', '-J-Xmx5g', '--parallelism=6']` and used
the downloaded nightly ZIP and its digest for input preparation.

```sh
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
    nativeRun --args=--smoke nativeDistribution
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
    goldberryCrossCheck goldberryCrossPrepare -Pgoldberry.targets=macos-aarch64 \
    -Pgoldberry.crossCatalog="$zip" -Pgoldberry.crossCatalogSha256="$pin"
```

Both passed. Preparation selected the hosted CE 25i6 ABI. The Mac-built
ARM64 executable had SHA-256
`3ca5af7ca80d4ef6b740582deb57f92738f0aead5e501183044dfbcb09f6bffe`.
The staged and relocated copies matched. The relocated copy passed
`codesign --verify --strict` and `hello --smoke` from outside its directory.
`otool -L` listed libSystem, Foundation, libz, CoreFoundation and libobjc.
`xcrun vtool -show-build` reported a minimum of macOS 26.0 for both
embedded libraries and the executable. For a macOS 14 control, rebuild
all three with `MACOSX_DEPLOYMENT_TARGET=14.0` as in the Mac workflow.

The repository checks `./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown`
and `git diff --check` passed.

**Open.** The [Linux-built Mac Counter](#multi-target-cross-compilation)
was unavailable on this host. Verify its executable hash and signature, relocate
the distribution and run `hello --smoke`. Check **Press me** and **Reset**
in a visible window against the Mac control. Repeat on macOS 14.

### Multi-target cross-compilation

2026-12-21, Linux x64, working tree based on `813e5417`, Gradle 9.9.3,
GraalVM CE 25.6.5.1+2.1 and LLD 21.1.8.
[Plan](cross-compilation.md#gradle-build-flow) ·
[ADR-0834](snapshot/adr/0834-cross-compilation-shares-inputs-and-isolates-targets.md) ·
[Guide](snapshot/goldberry-gradle-plugin.md#build-several-targets-together)

Used a separate [Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
with the plugin JAR on its buildscript classpath, 2026.4-SNAPSHOT
dependencies from a local Maven repository, the [ARM64 cross compiler](#linux-arm64-cross-build),
both LLVM linker drivers and the [Windows import archives](#gradle-windows-and-macos-cross-builds).
The four compilers used `-Ob -J-Xmx5g --parallelism=6` each.

```sh
./gradlew --offline --configuration-cache --max-workers=4 goldberryCrossCompile --continue \
    -Pgoldberry.targets=linux-x64,linux-aarch64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogSha256=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

The task graph ran one tool check, preparation and application weave.
All four `inputs.json` files contained the same catalog digest. Compared
each ABI archive with its recorded SHA-256. Each target's generated
metadata included the KDL, CSS and only its own core and WebView libraries.
A dry run of the same task graph reused the configuration cache.

All four builds linked and staged. Verified the executable formats,
manifest and executable hashes, and the target assignment of every
metadata, compile and distribution event. The four test ZIPs contain
only the corresponding `distribution/` and `result.json`. ZIP integrity
checks passed.

| Target | Executable SHA-256 | Check |
|---|---|---|
| Linux x64 | `71027b71dc521bc39b03aafdf01680e903cf902962bf803cd5ff05253abdb3f0` | Native `hello --smoke` passed |
| Linux ARM64 | `f649f72aca4ba7613c594d25e4ef3a977d2e716fe9cfec42eb6fd1e8e6340d49` | `qemu-aarch64 -cpu cortex-a53 -L "$sysroot" hello --smoke` passed |
| Windows x64 | `324102facfad3126c89451fd0823eb16b3ee457055eb8d1583f4451aae7471aa` | `hello.exe --smoke` passed under Wine |
| macOS ARM64 | `4fb90e3473c7e8373684dfcc524342da06cd5fcca2340b600852a33e6ff8954c` | Mach-O inspection and all 11,606 ad hoc signature pages passed |

The Mac heap report repeated the three `GraalSupport` warnings from the
[single-target build](#gradle-windows-and-macos-cross-builds). Run these
new files on Apple Silicon, physical Linux ARM64 and Windows before
using them as target qualification evidence.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:jar :native:gradle-plugin:validatePlugins \
    :native:gradle-plugin:javadoc :build-logic:test checkMarkdown --continue
./gradlew --offline -Pgoldberry.skipNative=true :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/build/linux-cross/host-test/libgoldberry.so"
```

Passed 318 plugin tests, including 91 cross-compilation checks, and
501 build-logic tests. Seventeen conditional plugin tests skipped.
Plugin validation, Javadoc, Markdown and `git diff --check` passed.
TestKit covered late DSL selection, duplicate IDs, command-line override,
configuration-cache reuse and shared prerequisites. With `--continue`
an invalid Mac image failed the build and left the Windows distribution
and its verified result available. The module-path launch painted three
CPU frames with SDL's dummy driver.

### Signed catalog updates

2026-12-21, Linux x64, working tree based on `cd13b535`, JDK 25,
Gradle 9.9.3 and a private Gradle user home. [Plan](cross-compilation.md#moving-catalog) ·
[ADR-0833](snapshot/adr/0833-stable-catalogs-require-qualified-routes.md) ·
[Plugin settings](snapshot/goldberry-gradle-plugin.md#follow-signed-catalog-updates)

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc \
    :native:gradle-plugin:jar :build-logic:test --continue
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:promoteCrossCatalog
```

The last command failed as expected before any publication. The plugin
suite passed 315 tests including 89 cross-compilation checks. Seventeen
conditional tests skipped. All 501 build-logic tests, plugin validation,
Javadoc, Markdown and `git diff --check` passed. JAR inspection found
the verifier and refresh code, with no signing keys or publisher. The signer
tests covered incomplete, failed and stale reports, automatic merging
and explicit withdrawals. The loopback registry verified anonymous
readback, identical publication, an intervening tag change, expiry,
rollback rejection and recovery with a higher revision. The consumer
tests covered a day between refreshes, earlier expiry, forced refresh,
offline misses and a new explicit pin. HTTP 503 allowed an unexpired
cached decision. HTTP 403, 404 and corrupt bytes stopped the refresh.

**Offline consumer.** Used the [nine-release candidate](#nightly-ce-manifests),
temporary Ed25519 keys and synthetic complete reports for three CE 25i6
directions. Ran the automatic signer with `"routes": "qualified"` and
seeded the private history through the same refresh code using a local
copy of the signed ZIP. Loaded the plugin JAR in the Counter project
with the real Linux x64 CE JDK and cached Windows and macOS archives.

```sh
./gradlew --offline --configuration-cache goldberryCrossPrepare \
    -Pgoldberry.targets=linux-x64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogKey="$PUBLIC_KEY"
```

All three targets recorded the same signed ZIP digest. Repeated with
configuration-cache reuse, then passed the same digest explicitly with
`-Pgoldberry.crossCatalogSha256="$PIN"`. Both replays passed.

**Open.** The test reports approve no production builds. Collect actual
target evidence, provision an independent production key and verify
an authorized promotion and recovery on GHCR. No live tag was changed.

### Gradle Windows and macOS cross-builds

2026-12-21, Linux x64, working tree based on `91a568bb`, Gradle 9.9.3,
GraalVM CE 25.6.5.1+2.1 and Ubuntu LLD 21.1.8. [Plan](cross-compilation.md#gradle-build-flow) ·
[ADR-0832](snapshot/adr/0832-gradle-links-windows-and-macos-executables-on-linux.md)

Used the freshly built plugin JAR on the buildscript classpath of
separate [Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
projects with local 2026.4-SNAPSHOT dependencies, the [cached catalog](#nightly-ce-manifests),
the two [Microsoft archives](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
and `-Ob -J-Xmx5g --parallelism=6`. Used the same Linux host CE JDK
for Gradle and Native Image. No hosted runner or Docker was involved.

```sh
pin=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
./gradlew --offline --configuration-cache goldberryCrossCompile \
    -Pgoldberry.targets=windows-x64 -Pgoldberry.crossCatalogSha256="$pin" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
./gradlew --offline --configuration-cache goldberryCrossCompile \
    -Pgoldberry.targets=macos-aarch64 -Pgoldberry.crossCatalogSha256="$pin"
```

Both builds wove the Counter and its actions, generated target-specific
metadata, checked the C queries and linked a single executable. Each
stored its configuration cache. Rebuilt Windows with
`--no-configuration-cache` after making its separate tool check an
explicit prerequisite. Checked the final formats and SHA-256 values
against `build/goldberry/cross/<target>/result.json`.

| Target | Staged file | SHA-256 |
|---|---|---|
| Windows x64 | `hello.exe` | `4b9362278419894ed2f600c1630808a77608e1c498c1598abb84e16410bb9179` |
| macOS ARM64 | `hello` | `d8c9c831ec7acbc0f3b59584fa32c6969727d125aadd342eb4eb06769dd43eeb` |

**Windows.** The COFF and PE checks passed. The executable had 29,962
runtime functions and no delay imports. Running `hello.exe --smoke`
under Wine passed, including after extracting the ZIP into a different
directory with a space in its name. An invalid CRT path failed the preflight.

**macOS.** The first public CE 25i6 measurement lacks `lib/libnet.dylib`.
Only for that exact ABI digest the plugin checks the file against its
pinned digest from the matching macOS JDK. New measurements must supply
all 26 fingerprints. The provider, analysis and ARM64 instruction checks
passed. Native Image emitted the same three `GraalSupport` heap-report
warnings as the [socket build](#apple-silicon-socket-and-reset-checks).
The linker inspection verified 11,606 signature pages, ARM64, the macOS
14 deployment target and four system library dependencies.

**Repository checks.** Used JDK 25 with a private Gradle user home.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:jar :native:gradle-plugin:validatePlugins \
    :native:gradle-plugin:javadoc :build-logic:test --continue
python3 -B -m unittest discover -s native/macos-cross -v
bash -n native/windows-cross/build-object.sh
./gradlew --offline -Pgoldberry.skipNative=true :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/build/linux-cross/host-test/libgoldberry.so"
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
```

Passed 306 plugin tests including all 80 cross-compilation tests, 501
build-logic tests and 90 Mac builder tests. Seventeen conditional plugin
tests skipped. Plugin validation, Javadoc and Markdown checks passed.
The standalone Windows
COFF, PE and [measurement checks](#windows-x64-objects) passed for the
existing probe and Counter inputs. The plugin JAR contains 119 classes
targeting Java 17 or earlier and 25 builder files matching the checkout.
It contains no JDKs, Microsoft libraries or catalog producers. The
module-path launch painted three CPU frames. Rebuilt with
`-Pgoldberry.targets=linux-aarch64` using the same pin and the
[ARM64 toolchain](#linux-arm64-cross-build). The resulting Counter passed
`--smoke` under `qemu-aarch64 -cpu cortex-a53 -L "$sysroot"`.

**Target report, 2026-12-21.** The user confirmed both Gradle
distributions worked. The report did not include executable hashes,
OS builds or individual test results.

**Open.** Compare hash-identified runs of `--smoke`, visible increment
and Reset with native builds and record OS and runtime versions.

### Nightly CE manifests

2026-12-20, Linux x64, working tree based on `e22b031f`, Gradle 9.9.3
and GraalVM Community Edition 25.6.5.1 for Java 25.0.5.1.
[Plan](cross-compilation.md#nightly-candidates) ·
[Decision](snapshot/adr/0828-nightly-ce-measurements-are-candidates.md) ·
[Plugin instructions](snapshot/goldberry-gradle-plugin.md#prepare-cross-compilation-inputs)

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:crossManifest -Pgoldberry.targets=linux-x64
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc :build-logic:test
./gradlew --offline -Pgoldberry.skipNative=true :core:test --tests '*GoldberryNativeLibrariesTest'
./gradlew --offline -Pgoldberry.skipNative=true :example:run -Pgoldberry.example.frames=3 \
    -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
```

The Linux x64 native probe produced a 12,943-byte ABI ZIP with SHA-256
`d9c76550bb2194aedbcd6bbd36af97aa9a346944b60a626a63c2072ae7a0075d`.
GitHub's CE archive digest matched the [Counter baseline](cross-compilation.md#counter-reference-inputs).
The tests cover independent OS, image and CE changes, missing host tools,
bad binaries, CAP rows, catalog assembly with four fixture platforms,
digest mismatches, failed replacement and offline misses. No Python
interpreter is required for these tasks.

Gradle passed plugin validation and Javadoc, 249 plugin tests, 501 build
logic tests and five native library lookup tests. Seventeen conditional
plugin tests skipped because the corresponding platform installers,
publication repositories or release archives were absent. The module-path
Showcase launch painted three CPU frames with SDL's dummy driver. The
workflow parsed as YAML and JAR inspection confirmed that the measurement
classes and scripts stay out of the published plugin.

An isolated Gradle application used the plugin JAR, real upstream CE
metadata for all four platforms and a fixture catalog that reused Linux
measurements for the foreign entries. With `linux-x64,windows-x64` selected,
`goldberryCrossCheck` passed. Two downloads reached the original five-minute
deadline and left no partial cache file. After extending the deadline
for toolchain inputs, `goldberryCrossPrepare --no-configuration-cache`
downloaded only the 316,322,078-byte Windows CE ZIP. Its SHA-256 was
`1f534c46337f838880553c47f973a3d769b4058036288afcec930e2abddf06a1`.
The Windows release file matched the Linux JDK, compiler and SubstrateVM
revisions. Running `goldberryCrossPrepare --offline --configuration-cache`
twice passed, including on configuration reuse. This checked retrieval
and staging only. No Windows program ran.

**Registry publishing.** The plugin `check`, `jar`, `validatePlugins`,
`javadoc` and build logic `test` tasks passed with `--offline` and
`-Pgoldberry.skipNative=true`. Loopback tests exercised the token exchange,
blob and manifest uploads, rejected upload redirects, anonymous retrieval,
bad layers, a private first upload, recovery and an unchanged second
publication. The default registry cache test checked an offline hit, a
miss and a corrupt file. The workflow parsed as YAML. JAR inspection
found the registry reader and excluded the publisher.
`./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:publishCrossCatalog`
refused publication as expected.

**First hosted run.** On 2026-12-20, [run 50599220169](https://github.com/DigitalSmile/goldberry/actions/runs/50599220169)
at `b85354e9` measured both Linux targets and macOS ARM64 successfully.
The [Windows job](https://github.com/DigitalSmile/goldberry/actions/runs/50599220169/job/156130128358)
used PowerShell, which split `-Pgoldberry.skipNative=true`. Gradle tried
to select a task named `.skipNative=true` before running the probe.
Catalog assembly and publication were skipped. The workflow now uses
Bash on all runners, matching the existing Windows build.

On Linux x64 with GraalVM CE 25.6.5.1, the new regression assertion failed
against the original workflow. After the fix, YAML parsing confirmed the
Bash default and all 501 build logic tests passed. The dry run selected
the intended Gradle task without running the Windows probe.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test --rerun
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:crossManifest \
    -Pgoldberry.targets=windows-x64 --dry-run
```

**First public catalog.** All six jobs in [run 50599761610](https://github.com/DigitalSmile/goldberry/actions/runs/50599761610)
passed on 2026-12-20 at `cd528260`. Windows Server 2022 ran the probe
under Bash. Both Linux runners and macOS reused their measurements from
`b85354e9`. The [publisher](https://github.com/DigitalSmile/goldberry/actions/runs/50599761610/job/156132588669)
verified anonymous retrieval. The GHCR `nightly` tag and the Actions
artifact matched the same 52,254-byte ZIP. The plugin verified all four
CE 25.6.5.1 manifests. A separate Java check verified the checksums of
all 31 CAP files.

In a temporary Linux x64 consumer with an empty toolchain cache, both
commands passed with the application plugin JAR and GraalVM CE 25.6.5.1.

```sh
pin=ffa55c48f549359028e9d3d7e16ff6595dbd47a41d8b59499f174480555b25b9
./gradlew goldberryCrossPrepare -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$pin"
./gradlew goldberryCrossPrepare -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$pin" --offline
```

**All CE releases.** On Linux x64, ran the following against the public
GraalVM Community release API with Gradle 9.9.3 and CE 25.6.5.1.

```sh
./gradlew :native:gradle-plugin:crossReleases -Pgoldberry.skipNative=true --no-daemon
```

Discovery returned nine published releases, including `jdk-25.0.0`,
`jdk-25.0.1`, `jdk-25.0.2` and six Innovation releases. All 36 platform
archives had SHA-256 digests. The release JSON written to the GitHub
step output matched `build/toolchains/releases.json` in the plugin project.

For each installed compiler, supplied its discovery row as
`GOLDBERRY_CE_RELEASE` and set `JAVA_HOME` and `GRAALVM_HOME` to the same
installation. These checks used the release row without new API queries.

```sh
./gradlew --no-daemon --offline -Pgoldberry.skipNative=true \
    :native:gradle-plugin:crossManifest -Pgoldberry.targets=linux-x64
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test --continue
```

CE 25.0.0, 25.2.4, 25.3.4.1, 25.4.4.1.1 and 25.6.5.1 produced separate
Linux x64 measurements. The initial release reported Java `25` and
`GraalVM CE 25+37.1`. Its tag remained `jdk-25.0.0`. Assembly with
the five native measurements and 31 fixture entries passed all 36
archive checks. The reader selected each installed compiler. A temporary
Gradle consumer selected `jdk-25.0.0` offline from this test ZIP and
retrieved the previous schema 1 pin from public GHCR for CE 25.6.5.1.
The test ZIP remained local. Plugin validation and Javadoc passed.
All 501 build logic tests and 256 plugin tests passed. The same 17
platform and publication tests skipped. The plugin JAR excludes discovery,
measurement and publishing classes.

**First expanded run.** On 2026-12-20, [run 50602039211](https://github.com/DigitalSmile/goldberry/actions/runs/50602039211)
at `a9dfabfc` scheduled all 36 combinations. All Linux and Windows jobs
passed, as did all six macOS Innovation jobs. macOS ARM64 failed at
`AbiProbe.export` on [25.0.0](https://github.com/DigitalSmile/goldberry/actions/runs/50602039211/job/156139436890),
[25.0.1](https://github.com/DigitalSmile/goldberry/actions/runs/50602039211/job/156139436863)
and [25.0.2](https://github.com/DigitalSmile/goldberry/actions/runs/50602039211/job/156139436846).
All three listed `PosixDirectives` and lacked the separate `DarwinDirectives`
that the probe required. The [25.0.2 sources](https://github.com/oracle/graal/tree/jdk-25.0.2/substratevm/src/com.oracle.svm.core.posix/src/com/oracle/svm/core/posix/headers/darwin)
lack the [separate class present in 25.1.3](https://github.com/oracle/graal/blob/graal-25.1.3/substratevm/src/com.oracle.svm.core.posix/src/com/oracle/svm/core/posix/headers/darwin/DarwinDirectives.java).
All three older releases declare `MAP_JIT` and `__darwin_mcontext64` under
`PosixDirectives`. The failed jobs uploaded no measurements to inspect.

Checked the 33 Actions ZIPs against their SHA-256 values, run revision,
discovered archive URLs and digests. All 255 CAP checksums passed.
The local assembler rejected the incomplete set. In a separate temporary
directory the 24 Innovation artifacts formed a valid schema 2 catalog.
The plugin selected the matching four targets for each of the four
installed Innovation versions. A Linux x64 consumer ran
`goldberryCrossPrepare --offline` using the local ZIP and CE 25.6.5.1.
GitHub skipped assembly and publication. The GHCR `nightly` tag still
matched the first public ZIP above. Repeating both online and offline
commands against that pin passed with a fresh toolchain cache.

**Legacy Darwin layout.** On Linux x64, GraalVM CE 25.6.5.1, the new
fixture cases reproduced the failure for all three older versions.
After the change, all nine probe tests passed. The fixtures cover both
required Darwin markers, mismatched query files, the absence of a
synthetic Darwin file in the export, and rejection of a missing separate
directive on CE 25.1.3. The full run passed 261 plugin tests and 501
build logic tests with 17 conditional skips. The Linux x64 producer
also passed with the CE 25.6.5.1 discovery row in `GOLDBERRY_CE_RELEASE`.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:test --tests '*AbiProbeTest'
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :build-logic:test --rerun --continue
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:crossManifest \
    -Pgoldberry.targets=linux-x64
```

**First complete multi-release catalog.** On 2026-12-20, all 39 jobs in
[run 50627462243](https://github.com/DigitalSmile/goldberry/actions/runs/50627462243)
passed at `f5d0b96d`. All nine CE releases had all four platforms. The
matrix reused 31 measurements from `a9dfabfc` and measured five afresh.
macOS ARM64 on CE 25.0.0, 25.0.1 and 25.0.2 supplied both required
Darwin markers under `PosixDirectives` without a separate Darwin file.
Linux x64 also ran fresh probes for CE 25.1.3 and 25.6.5.1 because the
runners switched between AWS and Azure kernels. Both ABI ZIPs retained
their previous digests.

The [published ZIP](https://github.com/DigitalSmile/goldberry/actions/runs/50627462243/job/156220146431)
was 461,247 bytes. Its SHA-256 matched the Actions artifact digest and
the GHCR `nightly` layer. Compared all 36 archive URLs and SHA-256 values
with a fresh CE release listing, matched the JDK, compiler and SubstrateVM
revisions across each release, and verified all 276 CAP checksums and
the corresponding query file lists.

In a temporary Linux x64 application using the plugin JAR and a fresh
catalog cache, anonymous retrieval and both offline runs passed. The
staged manifests and ABI checksums matched the selected releases.

```sh
pin=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
./gradlew goldberryCrossPrepare -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$pin"
./gradlew goldberryCrossPrepare --offline -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$pin"
GRAALVM_HOME="$HOME/.sdkman/candidates/java/25.2.4-graalce" ./gradlew goldberryCrossPrepare \
    --offline -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$pin"
```

**Local replay.** On 2026-12-20, anonymously pulled the pinned ZIP above
with the plugin's GHCR reader. Restaged the exact 36 manifests and their
ABI payloads under `<tag>-<target>/` in a temporary directory. Ran
`Manifests.assemble` twice against the nine rows from `releases.json`.
Both outputs matched the 461,247-byte ZIP byte for byte. The loopback
publisher test recorded zero additional writes on the second upload.
This replay did not use the hosted cache or write to GHCR.

**Apple Silicon readback, 2026-12-21.** At `fb7fa602`, used the plugin's
anonymous GHCR reader to resolve `nightly`, fetch the corresponding
digest tag and validate all 36 manifests. The 461,248-byte ZIP had SHA-256
`341657d48879be96922a0c2f47f27c4b3606aee64837f469ab1e61cece0f6c24`.
All nine Mac ABI archives still omitted `lib/libnet.dylib` from
`TARGET.sha256`. Six came from `a9dfabfc` and three from `f5d0b96d`.
The CE 25i6 archive contained 25 fingerprints. Compare with the
[Mac control](#apple-silicon-gradle-control).

**Open.** The Mac cache key now includes the target file list. On the
first run after this change expect fresh Mac measurements that include
`lib/libnet.dylib`. On an unchanged subsequent run
expect one cache hit per release and target, no native measurements and
no writes to either registry tag. Change one runner image and check
that only the measurements on that runner run again. Record
native control and compiler direction results separately before promotion.

### Signed catalogs and Linux control

2026-12-20, Linux x64, working tree based on `f5d0b96d`, Gradle 9.9.3,
GraalVM CE 25.6.5.1 and a private Gradle cache.
[Producer](cross-compilation.md#sign-a-reviewed-catalog) ·
[Application settings](snapshot/goldberry-gradle-plugin.md#verify-a-signed-catalog) ·
[ADR-0829](snapshot/adr/0829-signed-catalogs-qualify-individual-build-directions.md)

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:jar :native:gradle-plugin:validatePlugins \
    :native:gradle-plugin:javadoc :build-logic:test --continue
```

Passed 274 plugin tests including 48 cross-compilation checks and all
501 build-logic tests. Seventeen conditional plugin tests were skipped.
Plugin validation, Javadoc, workflow YAML parsing and `git diff --check`
passed. Failed preparation blocked Native Image even with `--continue`.

Pointed `signCrossCatalog` at the temporary 36-manifest replay directory
using a Gradle init script. Used a temporary Ed25519 key pair and a
fixture report for the Linux x64 control. The task and standalone
producer generated identical ZIPs. In a separate project, used the
plugin JAR to prepare the local signed ZIP, then repeated twice with
an unavailable mirror. Both offline runs reused Gradle's configuration
cache and checked the same signed selection. JAR inspection found the
verifier and excluded the signer, probe and publisher.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:signCrossCatalog
./gradlew --offline --configuration-cache goldberryCrossPrepare -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.crossCatalog="$ZIP" -Pgoldberry.crossCatalogSha256="$PIN" \
    -Pgoldberry.crossCatalogKey="$PUBLIC_KEY"
```

Tests exercise independent directions, wrong keys, missing and modified
evidence, payload tampering, invalid times, rollback, withdrawals,
interrupted replacement and anonymous retrieval through a loopback
registry. Fixtures demonstrate verification behavior only. No real route
was approved or published. See the [signed update rehearsal](#signed-catalog-updates)
for the consumer and promotion checks.

**Linux x64 control.** In a temporary snapshot consumer, used the pinned
nightly ZIP and a private Maven repository. Repeated the command with
the standalone Counter and a variant using external CSS and two native
libraries. Both built successfully.

```sh
./gradlew --offline --configuration-cache -Pgoldberry.version=2026.4-SNAPSHOT \
    -Pgoldberry.repository="$repo" -Pgoldberry.crossCatalog="$candidate" \
    -Pgoldberry.crossCatalogSha256="$pin" -Pgoldberry.targets=linux-x64 goldberryCrossCompile
```

The task wove Counter and its commands. The variant loaded `libcodec.so`
beside the executable. Its constructor required `libsupport.so` via
`$ORIGIN`. From a different working directory, ran `hello --smoke`
in a copy moved to a path with spaces. Library loading, CSS, increment
and Reset passed. Removing the support library produced the expected
`UnsatisfiedLinkError`. Restoring it recovered the moved copy.

`readelf` identified an x86-64 ELF64 PIE with entry point `0x20000`
and interpreter `/lib64/ld-linux-x86-64.so.2`. Its SHA-256 was
`9b0d72d2d626e459396131ffd1f97e039da5e6316472fb1def1e9f6a228e9eb9`.
Checked the executable, manifest, ABI and catalog digests against
`result.json`. Repeating the command reused the configuration and
compiled image while repeating preparation and staging. Ran the final
entry-point guard separately against the same executable after adding
the zero-entry rejection.

### Linux ARM64 cross-build

2026-12-20, Linux x64, working tree based on `f5d0b96d`, Gradle 9.9.3
and GraalVM Community Edition 25.6.5.1+2.1 (Java 25.0.5.1).
[Plan](cross-compilation.md#linux-arm64) ·
[ADR-0830](snapshot/adr/0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)
· [Probe and target instructions](../native/linux-cross/README.md)

**Inputs.** Used the [36-manifest nightly pin](#nightly-ce-manifests).
The ARM64 CE archive SHA-256 was
`d8e6edf0009bb5d70c6a670eb030d36aa804795427306434c0f7f63c01435307`.
Its release, `java.base`, `java.prefs` and `jdk.net` matched the target
fingerprints. The ABI ZIP SHA-256 was
`039f091260f709fcf1e8351fdd91b51ce5dffa2e893e3deb866beabf22529bb4`.
All eight C fingerprints matched. Cross-compiled the queries separately
with the target headers, ran them under QEMU and compared all 1,571
rows in order. Every value agreed with the measurements on ARM64.

Extracted a private Ubuntu 24.04 cross toolchain using signed Ubuntu
package indexes and archive checksums. Used GCC 13.2.0, binutils 2.42,
glibc 2.39 and zlib 1.3. The C link trace stayed within the private
sysroot. QEMU 10.2.1 reported 4 KiB pages. The target loader resolved all
seven direct dependencies of `libgoldberry.so` and `dlopen` succeeded.
The test machine's installed JDK and system packages were unchanged.

**Behavior.** The x64 and ARM64 `java.base` JMODs differed in 11 classes.
The five patched file methods use ARM64 values of 32768 for
`O_NOFOLLOW` and 65536 for `O_DIRECT`. Without the file method patches,
the ARM64 probe selected the correct linker and epoll but failed with
`NOFOLLOW_LINKS followed a symlink`. With the patches the same test
passed, along with a mapped atomic write, virtual-thread socket I/O and
an FFM call to libc `qsort` with a Java callback. The cross-built
Counter passed its CSS, increment and Reset assertions.
The Linux x64 JVM and a native x64 build of the probe passed with
`--x64-control`. Both used `SysVx64Linker`. The ARM64 image reported
`LinuxAArch64Linker`. The socket test required loopback permission.

**Private kit.** The archive contains the standalone probe and the final
Gradle-built Counter, renamed from `hello` to `counter` without changing
the executable bytes. Its original build record is in `notices/result.json`.
The Counter used the woven snapshot modules and the Linux ARM64 classifier.
The ELF interpreter was
`/lib/ld-linux-aarch64.so.1`. The load segments had 64 KiB alignment.
The Counter referenced glibc symbols through 2.34. This does not
establish a deployment floor for the whole application.

| File | SHA-256 |
|---|---|
| `check` | `0b84bdab1d50358221a1bcbad4fb0b6fb5c70dc901c3e57ff3ac7ce0516d9cc5` |
| `counter` | `821ffb1165c236a175b9a39a1c4cf4c63c5892d9c140d3426f529fffd02bbab3` |
| `Goldberry-Counter-linux-aarch64.tar.gz` | `586142bafbb578d1605482de6eeca13e2298749fce56cca87f153da73a389967` |

Checked the archive members and ran both executables from an extracted
copy in a path containing spaces. Set `sysroot` to the directory containing
the target's `lib/ld-linux-aarch64.so.1`.

```sh
sha256sum -c SHA256SUMS
qemu-aarch64 -cpu cortex-a53 -L "$sysroot" ./check
qemu-aarch64 -cpu cortex-a53 -L "$sysroot" ./counter --smoke
```

**Gradle consumer.** A temporary standalone Counter used the local
`2026.4-SNAPSHOT` plugin and modules. The first build omitted preparation
from the task graph. Requesting both tasks explicitly produced an ARM64
executable that passed under QEMU. The plugin now declares the preparation
task directly. Repeat in a fresh project with `GRAALVM_HOME` pointing to
the x64 JDK and the AArch64 cross compiler on `PATH`.

```sh
./gradlew --offline --configuration-cache -Pgoldberry.version=2026.4-SNAPSHOT \
    -Pgoldberry.repository="$repo" -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.crossCatalogSha256="$pin" goldberryCrossCompile
qemu-aarch64 -L "$sysroot" build/goldberry/cross/linux-aarch64/distribution/hello --smoke
```

The clean project ran preparation first, wove the Counter and its actions,
and generated ARM64 metadata for the KDL, CSS and ARM64 classifier.
With `-Ob -J-Xmx4g --parallelism=4` the resulting executable had SHA-256
`81a0d08bbd67bc202a7ea9f44780bb148e6835f4d58020c2bc3eadca9b90d5d6`.
The relocated executable passed `--smoke` with QEMU's Cortex-A53 CPU.
The ELF check recorded the expected interpreter and direct dependencies
`libz.so.1`, `libc.so.6` and `ld-linux-aarch64.so.1`.
Rebuilt with the final plugin after adding scratch-directory overlap
checks, matching the probe's working directory to the application's and
forcing ARM64 compilation when Gradle would otherwise reuse the image.
The final archive above contains this second result.

**Repository checks.** Used a private Gradle user home and the existing
Linux x64 snapshot library for the module-path launch.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc :build-logic:test --continue
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$WORK/host-test/libgoldberry.so"
```

Gradle's configuration cache initially tried to resolve the BOM and
native classifiers in a preflight fixture without a repository. Cleared
the external dependencies in that fixture. The final run passed 291
plugin tests, including 65 cross-compilation tests, and 501 build-logic
tests. Seventeen conditional plugin tests were skipped. Plugin validation
and Javadoc passed. All 114 compiled classes in the plugin JAR target
Java 17 or earlier. The three builder sources matched the checkout.
The signer, publisher and ABI producer were absent from the JAR.
Markdown checks passed. The module-path Showcase launch painted three
CPU frames with the dummy driver. The native GPU and web view were not
part of this check.

**Mac regression.** All 87 Mac prototype tests passed. The repackaged
builder produced the same 20 patch outputs byte for byte, selected the
same 21 methods and matched all 1,625 rows on the legacy 25i6 export.

**Open.** Compare with native controls on a physical Linux ARM64 machine,
including the visible Counter window. Record kernel, CPU, glibc, page size
and executable hashes. Other page sizes, older runtime versions and
automatic catalog promotion remain unverified. The [reverse build](#linux-x64-cross-build)
has separate evidence.

### Linux x64 cross-build

2026-12-20, working tree based on `f5d0b96d`. The physical machine
runs Linux x64. Used QEMU 10.2.1 user-mode emulation for the Linux ARM64
JVM with the Ubuntu 24.04 ARM64 sysroot from the
[forward build](#linux-arm64-cross-build). Both JDKs were GraalVM CE
25.6.5.1+2.1. [Plan](cross-compilation.md#linux-x64) ·
[Build instructions](snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64)
· [ADR-0830](snapshot/adr/0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)

**Target measurements.** Used the [nine-release pin](#nightly-ce-manifests).
The target Linux x64 JDK archive had SHA-256
`d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0`,
and the corresponding ABI ZIP had SHA-256
`d9c76550bb2194aedbcd6bbd36af97aa9a346944b60a626a63c2072ae7a0075d`.
The JDK, compiler and SubstrateVM source revisions agreed. Repeated
the C annotation measurements on Linux x64. The eight normalized C
hashes and all 1,625 rows matched the hosted measurements.

**Builder checks.** Compiled the builder and substitutions with CE 25i6.
Run the test once on each host, setting `target_jdk` to the other JDK
and `target` to its Goldberry classifier.

```sh
javac -Xlint:all -Werror --add-modules org.graalvm.nativeimage -d "$classes" \
    native/cross/UnixBuilder.java native/linux-cross/*.java
java --add-modules org.graalvm.nativeimage -cp "$classes" \
    dev.goldberry.prototype.LinuxBuilderTest "$work" "$target_jdk/jmods/java.base.jmod" "$target"
```

Both directions passed. The tests check the five Unix file methods,
target ABI constructor, linker selection and mismatched platforms.
The ARM64 JVM generated the reverse patches under QEMU. The ARM64
Native Image driver needed a private Java launcher invoking
`qemu-aarch64 -L "$sysroot"` because the kernel did not dispatch ARM64
child processes automatically. The ARM64 JVM used the `FORK` process
launch mechanism to start the machine's x64 GNU compiler. This exercises
an emulated ARM64 builder and a native x64 linker. A physical ARM64
builder needs its own ARM64-hosted `x86_64-linux-gnu-gcc`.

Ran the ARM64 builder's query-only pass on the woven Counter with
`--target=linux-amd64`, `-march=compatibility` and the Linux x64 native
classifier. The plugin's verifier accepted all eight C query fingerprints
and 1,625 rows. The resulting measurement files matched the freshly
generated x64 control byte for byte. The x64 POSIX file has 622 rows
compared with 568 for ARM64.

**Counter on x64.** Used the two module patches and Linux x64
substitutions with the ARM64 Native Image driver under QEMU. Ran
the query comparison separately from the application build. The
application used the pinned CAP cache with host fallback disabled,
the previously woven Counter module and the matching Linux x64 native
classifier. The compiler warned about slow resource scanning and
completed with 128 downcalls and 25 upcalls. GCC 15.2.0 linked the
x64 executable. This was a direct compiler test. Gradle's ARM64 host
selection was exercised separately in plugin fixtures.

The plugin verified an x86-64 PIE with interpreter
`/lib64/ld-linux-x86-64.so.2`, direct dependencies `libz.so.1` and
`libc.so.6` and glibc symbol versions through 2.34. The read-only header
segment used 4 KiB alignment and the other load segments used 64 KiB.
On Linux x64 with glibc 2.43 and 4 KiB pages, a copy moved to a path
with spaces passed `--smoke` with an isolated home and temporary
directory. The extracted archive also passed the stylesheet, increment
and Reset checks without QEMU.

| Private artifact | SHA-256 |
|---|---|
| `counter` | `1615d7803045e63380ce4cc4e8cc4a5124f34b47112dd63d85d7da6120f3d53d` |
| `Goldberry-Counter-linux-x64.tar.gz` | `b5a5a27f3994441e1c3f29ef89c8996f57278412c93e92b6d15d29b0d33a608e` |

```sh
sha256sum -c Goldberry-Counter-linux-x64.tar.gz.sha256
tar -xzf Goldberry-Counter-linux-x64.tar.gz
cd Goldberry-Counter-linux-x64
sha256sum -c SHA256SUMS
./counter --smoke
```

**Plugin verification.** On the x64 host, used the existing snapshot
library for a three-frame CPU launch. Ran with the AArch64 cross tools
on `PATH` and a private Gradle user home.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:jar :native:gradle-plugin:validatePlugins \
    :native:gradle-plugin:javadoc :build-logic:test --continue
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$WORK/host-test/libgoldberry.so"
```

Passed 297 plugin tests including 71 cross-compilation tests, plus
501 build-logic tests. Seventeen conditional tests were skipped.
Validation, Javadoc, Markdown and the module-path launch passed.
The project fixtures exercise direction selection, target classifier
checks and the ARM64 host's embedded linkage restrictions. The loader
tests reject swapped interpreters and accept the 4 KiB alignment of an
x64 GNU ELF header segment.

**Forward regression.** Installed the plugin into a temporary local
Maven repository. From a clean Counter project on Linux x64, ran
`goldberryCrossCompile --offline --configuration-cache` with the pinned
catalog, `-Pgoldberry.targets=linux-aarch64` and the ARM64 sysroot.
The staged ARM64 executable matched the recorded SHA-256
`8bfe49fdd716f6169178141e40c0fcb39dd9a2f1bf9f0db0914bfe02f6776554`.
Moved it to a path with spaces and ran `--smoke` with QEMU's Cortex-A53
CPU model. The styled Counter, increment and Reset passed.

**Open.** Run the full Gradle command on physical Linux ARM64 with an
x64 sysroot. Compare the relocated output to an x64 native control on
the same hardware, including file operations, FFM callbacks, the oldest
supported glibc and the visible window. No automatic promotion.

### Windows x64 objects

2026-12-20, Linux x64, working tree based on `f5d0b96d`. Used GraalVM
Community Edition 25.6.5.1+2.1 on JDK 25.0.5.1. This check covers
object generation. [Plan](cross-compilation.md#windows-x64) ·
[Instructions](../native/windows-cross/README.md) ·
[ADR-0831](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)

**Inputs.** Used the [nine-release catalog](#nightly-ce-manifests).
The Linux x64 archive matched the [x64 control](#linux-x64-cross-build).
The Windows x64 archive had SHA-256
`1f534c46337f838880553c47f973a3d769b4058036288afcec930e2abddf06a1`.
The Windows Server 2022 measurement ZIP had SHA-256
`865b67692101f0f171ff1792eabfebc8a24466979d0a8b9e04f619ece758e0af`.
Both builds matched the target release, three JMOD hashes, seven
generated C fingerprints and 1,451 ordered measurement rows, including
447 Windows rows. Accounted for CRLF and Windows header paths when
comparing C. No fallback to Linux measurements.

Used the ordinary `hello.jar` from the standalone Counter fixture and
the snapshot Windows classifier. A [later link and smoke test](#windows-msvc-link-under-wine)
exposed missing weaving. These earlier object and kit hashes are historical.
Their input SHA-256 values were
`cb527407e5b7da5e316dffa50ed93cc0f74d76d1088171fea2e050917c5d7aa9` and
`6acd101f965ca716e2c24b600f8a24e7c9af35647494cf1fb36a3eb6eedd3e1a`.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc --continue
src=native/windows-cross
out=build/windows-cross
bash -n "$src/build-object.sh"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$out/probe"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$out/counter" "$modules" "$classifier"
```

**Local checks.** Both builds ran the patched Linux JVM with
`-Xverify:all` and checked host file operations, the default filesystem,
environment access and FFM linker. The probe registered a downcall and
an upcall. The Counter registered 123 downcalls and 24 upcalls. Its
embedded resource report included both Windows DLLs, CSS and KDL.
Passing the module directory alone had omitted foreign registrations.
The script lists individual module JARs and checks the result.

The COFF inspector requires an external `main`, Windows providers,
JNI references present in the target libraries' symbol lists,
valid relocations and matching unwind sections. It rejected an earlier
probe with Linux `NativePRNG$RandomIO`. The final objects use the
Windows seed generator. The object timestamps make hashes run-specific.

GNU nm 2.46 independently found definitions for all 164 probe and 161
Counter `Java_` references in the Windows CE static libraries. The
remaining Windows API and C runtime imports need the target linker.

| Object | Sections | Symbols | Relocations | Unwind records |
|---|---|---|---|---|
| `probe.obj` | 7 | 28,727 | 44,875 | 14,223 |
| `counter.obj` | 7 | 58,674 | 93,147 | 29,198 |

The private ZIP includes only the objects, checksums and handoff notes.
Tested the ZIP and rechecked both digests after extraction.

| Artifact | SHA-256 |
|---|---|
| `probe.obj` | `2ba360969910456c2e86683a3c5dfd7ec39fd176083f8732051f03e22bcf9f89` |
| `counter.obj` | `21912bcebe68e295354b259c51c04f5bcb8b773c5254882ef4949f2f8fcfd6b4` |
| `Goldberry-Counter-windows-x64-objects.zip` | `4f4e215579df88b732e96b450c891c5b65d38f4fef747c3f888f3b793972bad4` |

**Tests.** Used the extracted Linux CE JDK on the path. The probe's
portable operations passed on the Linux JVM and in a Linux native image,
including the Unicode rename, virtual-thread socket, asynchronous
channel and callback from `qsort`. The Windows entry point rejected
Linux. The measurements tests rejected a changed C include and a
POSIX directive. The builder refused a wrong archive and a pre-existing
output directory. The COFF tests covered wrong architectures, truncated
tables, extended relocation counts, broken unwind data, a missing IOCP
provider and unknown JNI symbols.

```sh
plugin=native/gradle-plugin/build/classes/java/main
javac -Xlint:all,-restricted -Werror --add-modules org.graalvm.nativeimage \
    -cp "$plugin" -d "$out/checks" native/cross/UnixBuilder.java "$src"/*.java "$src"/probe/*.java
java -cp "$out/checks" dev.goldberry.prototype.WindowsObjectTest
java --enable-native-access=ALL-UNNAMED -cp "$out/checks" dev.goldberry.prototype.windows.probe.WindowsProbeTest
for app in probe counter; do
    dir="$out/$app"
    java -cp "$out/checks:$plugin" dev.goldberry.gradle.application.cross.WindowsMeasurementsTest \
        "$dir/abi.zip" "$dir/queries" "$dir/host" "$dir/graalvm-community-25.6.5.1+2.1" "$dir/checked"
done
```

Gradle 9.9.3 on JDK 25 passed 297 plugin tests including all 71
cross-compilation tests. Seventeen conditional tests were skipped.
Plugin validation and Javadoc passed after removing embedded builder
sources from Javadoc's search path. The module-path launch with the
existing Linux x64 snapshot library passed three CPU frames. Markdown
checks passed. Gradle and the loopback self-test needed local sockets.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :example:run \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/build/linux-cross/host-test/libgoldberry.so"
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
```

**Follow-up.** The [MSVC link under Wine](#windows-msvc-link-under-wine)
uses a corrected Counter JAR. Native Windows desktops and other CE
releases remain open.

### Windows link and control kit

2026-12-20, working tree based on `0722e38c`, Linux x64 and GraalVM
Community 25.6.5.1+2.1. Used the [two checked objects](#windows-x64-objects)
and the same application modules and Windows classifier.
[Instructions](../native/windows-cross/README.md#windows-handoff) ·
[Plan](cross-compilation.md#windows-x64) ·
[ADR-0831](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)

```sh
out=build/windows-cross
bash -n native/windows-cross/pack-check.sh
bash native/windows-cross/pack-check.sh "$out" "$out/modules" "$classifier" "$out/Goldberry-Windows-x64-check"
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
```

The private ZIP had SHA-256
`41d665d16391faef59eba963d54795866ed9189f673107878314a7c1877ccde0`.
The packaging checks compiled with warnings as errors, verified the
Windows release and object hashes, checked both command lines and
passed `WindowsImageTest`. Tested the ZIP, extracted it to a path with
a space and a Cyrillic character and rechecked both objects. A changed
object checksum and a launch on the Linux JVM were rejected. The PE
inspector accepted the Windows JDK's 34 console executables and rejected
its four GUI executables. For `java.exe` it found entry RVA `0x14d0`,
nine direct imports, no delay imports and 27 runtime functions.

**Windows JVM checks.** Used Ubuntu Wine 10.0 in a private prefix.
Verified the original Windows CE ZIP and ran these commands from the
extracted test kit with its Windows `java.exe`. Both passed, including
the Win64 FFM callback, WEPoll, asynchronous channels, Unicode rename,
loopback socket and the Windows Goldberry DLL's offscreen Counter.
Wine reported unsupported processor affinity queries.

```bat
java --enable-native-access=ALL-UNNAMED -cp check.jar dev.goldberry.prototype.windows.probe.WindowsProbe
java --enable-native-access=dev.goldberry.natives -cp windows-x64.jar --module-path modules --module com.example.hello/com.example.hello.Hello --smoke
```

**Reference objects.** The Windows Native Image driver stopped at
Visual Studio discovery. For a compiler comparison only, invoked the
unmodified Windows JDK's `NativeImageGeneratorRunner` directly under
Wine. Adapted the Linux driver's verbose dry-run arguments to the
Windows module paths and library directories. The seven normalized
Windows C queries matched the nightly hashes and both Linux-generated
sets byte for byte. Used the verified cache with host fallback disabled
and stopped after the relocatable object write. The Counter registered
123 downcalls and 24 upcalls, matching the Linux build.

| Windows builder under Wine | Relocations | Unwind records | SHA-256 |
|---|---|---|---|
| Probe | 44,658 | 14,045 | `e6bf13e99e04bc23a6b6e41dfba06de317cb9c75fab242180ed02387215fa444` |
| Counter | 93,378 | 29,269 | `dc7ec5e29c0450d809c81b19792dbf3344d9cf0cff0f060e432e6a29e00678d2` |

Compared undefined symbols with `nm -u`. Both Windows-built objects
reference `WSAGetLastError` and the SunMSCAPI provider, which is absent
from the Linux JDK. The Windows provider contributes three additional
JNI calls to the probe and fourteen to the Counter. Only the Linux
objects reference three WEPoll layout queries at run time. The matching
C measurements alone do not establish runtime parity.

**Follow-up.** An exploratory Linux LLD 21.1.8 link against MinGW-w64 13
failed on MSVC runtime symbols including `__GSHandlerCheck` and
`__security_check_cookie`. The [Microsoft runtime libraries](#windows-msvc-link-under-wine)
resolved those symbols. No replacement stubs were used.

### Windows provider and call state

2026-12-20, local Linux x64 working tree based on `c623632e`. Used the
[pinned CE 25i6 inputs](#windows-x64-objects), original Counter
modules and Windows classifier. The initial [Windows comparison](#windows-link-and-control-kit)
found missing SunMSCAPI and Winsock symbols. [Builder instructions](../native/windows-cross/README.md)
· [Decision](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)
· [Plan](cross-compilation.md#windows-x64)

The pinned Windows archive supplies `jdk.crypto.mscapi.jmod`,
`conf/security/java.security`, `sunmscapi.lib` and its symbol list.
The module SHA-256 was
`3f9166de23b0740580a4aada98750d19164b1ed1dda692ca6fbffa55c27991c5`.
The temporary module retained its Java service declaration. Both private
builders discovered SunMSCAPI before SunPKCS11, passed `-Xverify:all`
and used a host provider for strong random bytes. The installed JDK
and its security configuration were unchanged.

```sh
out=build/windows-cross
stage="$out/provider-v2"
src=native/windows-cross
mkdir -p "$stage"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$stage/probe"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$stage/counter" "$modules" "$classifier"
bash "$src/pack-check.sh" "$stage" "$modules" "$classifier" "$out/Goldberry-Windows-x64-provider-check"
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
```

Both C query comparisons passed and the staged CAP files were byte
identical to the earlier caches. The measurements tests rejected edited
queries and POSIX directives. The object tests covered missing
`WSAGetLastError`, `JNI_OnLoad_sunmscapi` and a missing PRNG call.
The inspector rejected both previous Linux-built objects. The updated
probe requested strong random bytes with `Windows-PRNG` and verified
the `GetLastError`, `WSAGetLastError`, `errno` layout on the Windows
JVM under Wine 10.0. The two Windows link commands now include
`sunmscapi.lib`, `ncrypt.lib` and `crypt32.lib`.

Rebuilt the updated probe using the Windows CE builder under Wine with
the same [direct Java invocation](#windows-link-and-control-kit) and
cache as before. Reused the reference Counter object because its inputs
were unchanged. Compared sorted `nm -u` names for each pair. Both Linux
objects reference every external symbol in the corresponding Windows
object. Each has exactly three extra JNI calls for the WEPoll event
size and data and events offsets. The Linux builder defers those queries
until application startup. GNU nm found definitions for all 167 probe
and 175 Counter `Java_` references in the CE static libraries, including
the SunMSCAPI library. Both objects contained the Windows strong RNG
setting and neither contained the Linux setting.

| Program | Windows reference symbols | Cross-build symbols | Cross-build relocations | Cross-build unwind records |
|---|---|---|---|---|
| Probe | 258 | 261 | 45,061 | 14,281 |
| Counter | 266 | 269 | 93,598 | 29,336 |

The packaging tests checked COFF, PE fixtures and link arguments.
Verified the ZIP and object hashes after extraction to a new path with
spaces and Cyrillic text. Both JVM checks from the previous section
passed from this directory on Windows CE 25i6 under Wine. This kit used
the unwoven JAR and has since been [replaced](#windows-msvc-link-under-wine).

| Artifact | SHA-256 |
|---|---|
| Windows reference probe object under Wine | `d9f8271cfa49571a0a4c30d9bccb819ecae233892ee8e38781af8a3cd671b240` |
| Linux-built `probe.obj` | `fb82d29880c386e6f4597c54f6c8b5e00f14706e930e90a934ef58db7e51e11a` |
| Linux-built `counter.obj` | `bece87f7a38d9357bb4ddea0306fcd55ae4abc2258b8a9f89392af22ff56a4df` |
| `Goldberry-Windows-x64-provider-check.zip` | `173f038a9a0f25ef755cab6664c1e0c5c8dfe30b7ee4e1c66338bb50fcd6704b` |

### Windows MSVC link under Wine

2026-12-20, local Linux x64 tree based on `c623632e`. Used the
[pinned CE 25i6 pair](#windows-x64-objects) and the [provider fixes](#windows-provider-and-call-state).
[Docker command](../native/windows-cross/README.md#local-docker-check) ·
[Plan](cross-compilation.md#windows-x64) ·
[ADR-0831](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)

**Local tools.** Docker Engine 29.10.2, Wine 10.0, Visual Studio 2022
17.14, x64 `cl.exe` 19.44.35230 and `link.exe` 14.44.35230.0.
Used Windows SDK 10.0.26100.0 from the Microsoft.Windows.SDK.CPP and
Microsoft.Windows.SDK.CPP.x64 NuGet packages 10.0.26100.9457. Their
sizes and SHA-512 digests matched NuGet's catalog. The VS channel's
manifest length and digest differed from the served manifest. Checked
the six downloaded VSIX hashes against the manifest and Microsoft URLs
and independently verified their Microsoft signatures, certificate chains,
timestamps and 568 signed parts. Revocation was not checked.

The two private images run as an unprivileged user with networking
disabled, dropped capabilities, a read-only root and temporary Wine
state. The compiler image mounts the Windows JDK read-only. The
runtime image has Wine and VC++ runtime DLLs without MSVC, SDK or JDK.
Wine warned about the missing 32-bit setup executable on first launch.
All tested executables are 64-bit.

**Counter correction.** The first linked Counter failed on
`counter.label` despite passing on the JVM. The fixture's ordinary
`build/libs/hello.jar` lacked generated bindings. Replaced it with
`build/goldberry/native-application/hello.jar` from
`goldberryNativeApplicationJar`, SHA-256
`0d85eff06d96e0369a4ede6b7e486ad1ea52166acfd1a48cf7669517d513b784`.
Kept the same Windows classifier. The input check reads both models'
interfaces with the Java 25 class-file API. The COFF inspector also
requires the generated binding and action symbols. Replayed the
unwoven JAR and its object as negative controls.

**Reproduction.** Follow the [object and kit instructions](../native/windows-cross/README.md).
Use the woven JAR in `modules` and the Windows classifier separately.
Run the private container command from the same page on a fresh extraction.
The checker starts each reference build in its own output directory.
Wine's Windows NIO provider reported a writable Linux bind mount as
read-only to the explicit output path check. A simple output name in
the selected working directory passed.

**Checks.** Used fresh directories for the final object and kit.
The `probe` directory below refers to the [previously checked probe](#windows-provider-and-call-state).
The Windows CE archive and application classifier kept their earlier
hashes. The new kit replaces the earlier Windows check ZIPs.

```sh
out=build/windows-cross
src=native/windows-cross
stage="$out/verified-msvc"
mkdir -p "$stage"
ln -s ../provider-v2/probe "$stage/probe"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$stage/counter" "$modules" "$classifier"
bash "$src/pack-check.sh" "$stage" "$modules" "$classifier" "$out/Goldberry-Windows-x64-Docker-check"
./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown
```

The COFF, PE and handoff tests passed with JDK 25. Extracted the kit
and ran `java -jar check.jar` in `goldberry-msvc-local:14.44` with
networking disabled. The unmodified Windows CE builder compiled two
controls with MSVC. The same Microsoft linker linked the Linux-built
objects. All four programs passed from a directory with spaces and
Cyrillic text. The probe exercised the Windows random provider, Win64
FFM callback, Unicode rename, WEPoll and asynchronous loopback socket.
The offscreen Counter checked the CSS background, increment and Reset.

The four files were unsigned AMD64 PE32+ console applications, with
4 KiB file and section alignment and no delay imports. Compared the
sorted DLL and function names and ordinals with GNU `objdump -p`.
The complete sets matched within each pair. Both Counter executables
contained the exact bytes of both Goldberry DLLs in the Windows
classifier. The PE inspector checked these runtime function counts.

| Program | DLLs | Imports | Cross-build | Windows control |
|---|---|---|---|---|
| Probe | 23 | 375 | 14,906 | 14,637 |
| Counter | 21 | 365 | 29,962 | 29,605 |

**Runtime-only replay.** Ran the programs in `goldberry-windows-runtime-local:10`
with only Wine and the x64 VC++ runtime. Tested the final application
ZIP after extraction and digest verification. Both commands passed.

```bat
probe.exe
counter.exe --smoke
```

On Linux, LLD 21.1.8 also linked the same COFF objects with the target
CE static libraries and Microsoft import libraries. Used the checker’s
link arguments with a case-matched library directory and excluded both
spellings of `LIBCMT`. The resulting executables passed PE inspection
and both runtime-only smoke checks. The application ZIP uses MSVC.

| Private artifact | SHA-256 |
|---|---|
| `counter.obj` | `b594003d2afeb3f43219bc2e75ad34c460e4e4f61fc14e867a4d476a4283e41d` |
| `Goldberry-Windows-x64-Docker-check.zip` | `58a4569095a110e04efe6a7f174bec49bb92f97a60a42816354d7c7d84b00e52` |
| `probe.exe` | `1d0e0e231cdfa1953571a2fd9a58af972dfcd708fd2848dc782ed67840c81824` |
| `counter.exe` | `e5417910db3ce2aa02f9ea2686744fb36bdffb4a5b386c86bc2037254e72bce2` |
| `Goldberry-Counter-windows-x64.zip` | `1c736c3aa6ef367df35abe7fb93dc22156eea7fdd12ef59b3d069f6f49c200da` |

**Follow-up.** See the [Windows confirmation and direct Linux build](#windows-link-without-docker).
No signing, publication or catalog qualification was performed.

### Windows link without Docker

**Windows result, 2026-12-21.** The user confirmed that `probe.exe`
worked on Windows 11. The executable digest, linker and exact OS build
are unrecorded. This result covers the standalone probe. The
[Gradle Counter](#gradle-windows-and-macos-cross-builds) needs its own run.

**Linux replay, 2026-12-21.** Rebuilt the probe and Counter from the
working tree based on `c623632e` using the
[standalone instructions](../native/windows-cross/README.md#build-on-linux-without-docker).
Used Gradle 9.9.3 offline with JDK 25, the local 2026.4-SNAPSHOT Maven
repository, the [nine-release catalog](#nightly-ce-manifests) and the
same CE 25i6 archives. No Docker daemon or Windows compiler participated.

1. Ran `:native:gradle-plugin:classes`. In a fresh fixture,
   `goldberryCrossPrepare -Pgoldberry.targets=linux-x64` with the pinned
   digest found the cached catalog. Ran `installDist goldberryNativeApplicationJar`
   with `-Pgoldberry.targets=windows-x64`. The new woven JAR contained
   the same entries and bytes as the previous woven fixture. The input
   check rejected the ordinary JAR.
2. Ran `build-object.sh` for each program. Both COFF checks passed.
   Extracted just the documented import libraries from the verified
   Microsoft CRT VSIX and Windows SDK NuGet package. Replaying the link
   on the previous objects reproduced both earlier LLD images byte for
   byte. Fresh object builds can differ.
3. Ran Linux `lld-link` 21.1.8 and `WindowsImage` on each fresh build.
   Both files were AMD64 PE32+ console executables without delay imports.
   Direct Wine 10.0 runs of `probe.exe` and `counter.exe --smoke` passed.
   The probe exercised SunMSCAPI, Unicode files, loopback and Win64 FFM.
   The Counter checked its stylesheet, increment and Reset offscreen.
4. Ran `pack-check.sh` on the new inputs to exercise the COFF, PE and
   Windows handoff tests. Replayed `WindowsMeasurementsTest` for each
   program. The caches matched and altered queries were rejected.
   `./gradlew --offline -Pgoldberry.skipNative=true checkMarkdown` passed.

| Fresh Linux LLD output | Runtime functions | SHA-256 |
|---|---|---|
| `probe.exe` | 14,906 | `63a23ebaf4105300a13abb169c183853e41e04590a6ed6c9ac0886072f370209` |
| `counter.exe` | 29,962 | `982d72d68d0c8e3df2771229a835bfdf97d1c664a54fdbd868c7e3a910efea12` |

**Open.** Record the exact build, OS and runtime versions for each
linker on clean Windows systems. Confirm visible increment and Reset,
DLL discovery and the oldest supported OS before qualification.

### Apple Silicon counter prototype

2026-12-19, Linux x64, working tree based on `e22b031f`, GraalVM CE
`25.4.4.1.1+1.1` for JDK 25, LLVM 21 and GCC 15.2. Used the local
`2026.4-SNAPSHOT` [rehearsal publication](releasing.md#rehearsing-locally)
(`$repo`) with JDK 25 on `PATH`. [Kit instructions](../native/macos-cross/README.md) ·
[ADR-0827](snapshot/adr/0827-the-macos-counter-separates-the-launcher-and-application-image.md)

```sh
bash -n native/macos-cross/native-build.sh
bash -n native/macos-cross/Counter
python3 -B -m unittest discover -s native/macos-cross -v
python3 -B native/macos-cross/build.py --linux-control \
    --repository "$repo"
unzip -t build/macos-cross/Goldberry-Counter-macos-arm64.zip
```

The Linux JVM and the Linux LLVM launcher linked to
the GraalVM shared library passed the offscreen colour and click checks,
including a second native launch after relocation. Explicit module JARs
on the Native Image path restored resource and FFM registration after an
initial directory-only build missed the stylesheet. The Mac kit contains
an ARM64 Mach-O launcher object and an ARM64 Goldberry dylib. ZIP integrity,
executable permissions and the launcher's defined `_main` and imported
`_run_main` passed inspection. Both shell scripts passed syntax checks.
The isolated Gradle fixture could not start the file lock service in the sandbox.
The prototype uses `javac`, the model weaver and `jar` directly.

The Mac run with GraalVM CE 25.0.2+10.1 failed in
`PolymorphicSignatureWrapperMethod` at line 170 on `linkToNative`.
The [upstream change](https://github.com/oracle/graal/pull/13309)
handles the unbound downcalls that Goldberry initializes at build time.
With Showcase CI’s GraalVM Community 25.6.5.1+2.1 (25i6), the same
Linux build passed analysis with 128 downcalls and 25 upcalls and ran
the JVM, native and relocated native smoke checks.

On 2026-12-19 the user confirmed that the updated native counter worked
on their Mac after the 25.0.2 failure. Linux emitted the launcher object.
The Mac built the application image and linked the executable. The user
also reported a passing smoke check for the separate `Counter Direct.app`.
Its executable listed only macOS libraries in `otool -L`.

The local-only revision of `native-build.sh` passed the commands above
on Linux x64 with GraalVM CE 25.6.5.1+2.1. All 31 tests passed. Mac test
fixtures covered both ABI flags, the default app build and the optional
`--use-ci-graalvm` release check. They exercised JDK selection, missing or
incompatible installations and export integrity. The Linux control used
the installed JDK with failing `curl` and `wget` wrappers first on `PATH`.
Neither wrapper ran. All three smoke checks passed. The packaged script
matched the source and `unzip -tq` passed for the counter and ABI kits.
The Mac smoke results above predate this change. Recheck
`./native-build.sh` in the app kit with an installed Apple Silicon 25i6
JDK. The [measured export](#measured-apple-silicon-executable-object)
has since been checked on Linux.

#### Linux generation of the Darwin application object

2026-12-19, same checkout, Linux x64 and GraalVM CE 25.6.5.1+2.1.
The stock `./native-build.sh --probe` failed on the missing Darwin
`HostLocaleProviderAdapterImpl`. The matching macOS JDK source from
[labs-openjdk 216bad020e32](https://github.com/graalvm/labs-openjdk/tree/216bad020e32/src/java.base/macosx/classes)
allowed the compiler to emit eight C probes with 1,625 queries, including
repeated fields. On Linux, the empty Java probe and counter produced
byte-identical caches with `-H:+NewCAPCache -H:+ExitAfterCAPCache`.
The exit flag returned zero with a deliberate early-stop message.

For compiler diagnostics only, compiled the missing macOS classes from
that revision and used a provisional LP64 layout model. The POSIX model
used Apple open-source headers and Darwin definitions from Go and Rust.
The six common nonempty probe files came from the Linux control.
No measured Apple Silicon cache or target archive was available locally.
The sandbox could not resolve the GitHub download host. The experimental
driver used dynamic JNI library selection to reach object emission without
the Mac static libraries. No Linux archives were linked into the object.
Never use the provisional data for a runnable application.

Changing the whole VM's C ABI crashed x64 HotSpot while creating a
downcall stub. The private builder instead redirects the image's FFM
registrations and linker, leaves the compiler's own foreign calls on x64
and initializes Goldberry handles in the image at runtime. Deferring kqueue
initialization avoids a Linux lookup of `keventSize`. The filesystem patch
lets the target select the Mac provider through the common Unix interface.

The final diagnostic run called `cross.run_builder` with the source-built
class patches, provisional ABI ZIP and `dynamic_jni=True`. It wrote
`build/macos-cross/diagnostic-only/libcounter.o` after copying the object
out of the temporary build. `file` identified a 64-bit ARM64 Mach-O object.
`cross.inspect_counter` validated 48,138,894 bytes, including 17,394,640
bytes of code, a 28,377,088-byte image heap, 3,397 relocations, 29,476
symbols and the external `_run_main` definition. The log reported 128
downcalls and 25 upcalls. The object contains the counter smoke message,
its Java entry class and the Goldberry dylib name. Its SHA-256 was
`11c12ec1e308f83d74bfb2a1e1758c9dad4fb867d861f3751e8ce6dcac0248af`.

The first selector attempt retained epoll. Deferring the selector holder
left a runtime failure in its initializer. The final build routes both
selector entry points to kqueue. Its symbol table had 12 names starting
with `_KQueue`, four with `_MacOSXSocketOptions` and none starting with
`_Linux`, `_EPoll` or `_SysVx64`. The `jdk.net.LinuxSocketOptions` string
remains. Name checks alone cannot establish runtime behavior.

#### Measured Apple Silicon executable object

2026-12-19, Linux x64, the same checkout and GraalVM CE 25.6.5.1+2.1.
The supplied `Darwin-arm64-25i6.zip` had SHA-256
`c617ae495627a9a76d2d4215dc297a4271df70ccabbad48897c6fbff3e40b476`.
All eight file checksums and all 1,625 query rows (1,606 distinct) matched.
No values differed from the provisional model. The measured dynamic JNI
control emitted a shared-image object, but its compiled file operations
still used Linux flags. Do not link either dynamic diagnostic object.

The pinned Mac archive had SHA-256
`19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0`.
The builder selected the target bodies for 19 filesystem and socket
methods, keeping the host methods available to the Linux compiler.
The patched host JVM passed create-new, append, no-follow, transfer,
force and truncation checks in a temporary directory with `-Xverify:all`.

Use the first command in the extracted kit on Apple Silicon. Copy the
resulting ABI ZIP to the extracted kit on Linux and set `MAC_ARCHIVE`
to the local macOS ARM64 GraalVM 25i6 tarball for the remaining commands.

```sh
bash native-build.sh --export-abi
python3 -B cross/cross.py --abi Darwin-arm64-25i6.zip --mac-archive "$MAC_ARCHIVE"
file darwin-object/counter.o
cat darwin-object/inspection.json
```

The first executable-mode run produced a 47,633,232-byte ARM64 Mach-O
object with an external `_main`, 4,282 relocations, 128 downcalls and 25
upcalls. Its SHA-256 was
`040653cbd35aca5798f04a0c13d400eb7a716d65b452ce5f2938e568d76b5287`.
Of 264 imported names, all 165 JNI references matched the static manifests
for java (33), nio (104), net (16), extnet (3) and zip (9). LLVM 21
disassembly of `UnixChannelFactory.open` confirmed append `0x8`,
truncate `0x400`, no-follow `0x100`, create `0x200` and exclusive create
`0xa00`. The earlier Linux append bit was `0x400`.

A second run used the extracted kit's `cross/cross.py` with the local
archives. The object in `Goldberry-Counter-arm64-link-check.zip` has
SHA-256 `2eb600a565f5cee43e3198e43c96f2b025a71bec8d1dec452036908d40e10260`.
The two builds differed in object bytes but had the same size, imports,
relocation count and five checked file flags. A local inspection of the
nine static archives found 143 ARM64 object members. The link-check
archive passed `unzip -tq` and its object matched the digest in
`inspection.json`.

The test and control commands [above](#apple-silicon-counter-prototype)
passed again, including 39 tests and all three Linux smoke checks.
`bash -n native/macos-cross/link-object.sh` passed. Tests used stand-ins
for Xcode and signing. The Linux host has no Apple SDK or Apple linker.

#### Apple Silicon link and runtime check

The user ran `bash link-object.sh` on Apple Silicon for the link-only
archive above. The linker produced one ARM64 executable and ad hoc
signature verification passed. The eight listed dependencies were
Foundation, CoreFoundation, SystemConfiguration, CoreServices, CFNetwork,
libobjc, libSystem and libz. That kit intentionally stopped before launch.
The earlier successful smoke test used an image built on the Mac.

The Apple linker warned about the deprecated explicit undefined-symbol
policy and missing target metadata. It reduced alignment from 64 KiB
to 16 KiB on text, constants, data and the image heap. The 25i6 builder
defaults to at least 64 KiB. Its isolate entry accepts a compatible
smaller runtime page size. The runtime kit requests
`-H:PageSize=16384` when constructing the image and stamps macOS 14
in an `LC_BUILD_VERSION` command. The link check uses the default error
policy and verifies the linked heap's address, offset and size.

On Linux x64 with the same 25i6 JDK and target archives, rerun the
[object build](#measured-apple-silicon-executable-object) from a newly
assembled kit. Run the following from the checkout.

```sh
bash -n native/macos-cross/link-object.sh
bash -n native/macos-cross/smoke-object.sh
python3 -B -m unittest discover -s native/macos-cross -v
```

All 47 tests passed, including command padding and alignment failures,
link and signature checks, relocated execution, a timeout, a simulated
crash and the optional UI gate. Tests used stand-ins for Apple tools.
The Linux JDK 25 module-path launch of `com.example.hello.DarwinCounter`
passed the new file checks and the offscreen click. An initial control
invocation omitted `dev/goldberry` in the Linux classifier path. Correcting
the classpath restored native loading.

The new `Goldberry-Counter-arm64-runtime.zip` passed `unzip -tq`.
Its 47,437,813-byte object has SHA-256
`97aaf2b5102a82e79cd35862a51d4da524f5631c4a2b94bdf4b3565a7d366e19`.
Inspection found a macOS 14 build-version command, alignment exponent
14 on all four sections and a 27,820,032-byte heap. The 166 JNI imports
matched the Mac archive manifests, including the additional Darwin
`FileDispatcherImpl.force0` used by the file test. LLVM 21 disassembly
confirmed the same five Darwin flags as the earlier executable object.

On an Apple Silicon Mac with Xcode Command Line Tools, set
`GRAALVM_HOME` to the installed Apple Silicon 25i6 JDK. In a fresh
runtime kit run the following.

```sh
bash link-object.sh
bash smoke-object.sh --ui
```

On 2026-12-20 the user supplied the Apple Silicon log and reports for
the runtime kit. The link check verified 16 KiB alignment of the address,
file offset and size of the 27,820,032-byte image heap. The earlier linker
warnings were absent. `dependencies.txt` listed the same eight direct
system dependencies as the link-only kit. The signature replacement
message came from `codesign --force --sign -`. Strict verification passed.

Both relocated copies exited with status 0 without timing out. Both
reports recorded the same signed executable SHA-256,
`0c451e605081ff0d31589c3d71bd855cf1aaea5f51089d22d1f7c9d67d02d175`.

- `smoke-5zytzvxj.json` recorded both `files` and `counter` as true.
  The log identified `Mac OS X aarch64`, `MacOSXFileSystemProvider`,
  `KQueueSelectorProvider` and `MacOsAArch64Linker`. Exclusive creation,
  append, symlink following and refusal, transfer, flush and truncation
  passed. Goldberry loaded its embedded platform library. The offscreen
  test checked the background pixel and clicked **Press me** to verify
  the label changed to **Pressed 1 time**.
- `smoke-e5pnaf2v.json` recorded a successful UI process with an empty
  `checks` object. Confirm the visible count after **Press me** and
  **Reset** manually. Keep the older link-only executable for inspection.

On Linux, both shell syntax checks and all 47 tests above passed again.
The runtime ZIP passed a CRC check. Its object and both scripts matched
the local build output and script sources byte for byte.

Separate Mac checks remain for the JVM and shared-image bundles. Run
`./Counter.app/Contents/MacOS/Counter --smoke` with an ARM64 JDK 25.
Move the shared-image bundle to a different directory and run
`"./Counter Native.app/Contents/MacOS/Counter" --smoke` there.
Open both windows and exercise the press and reset actions.

#### Linux link without an Apple SDK

2026-12-20, Linux x64 on the working tree based on `e22b031f`.
[Workflow, drift and licenses](cross-compilation.md#macos-arm64) ·
[Kit instructions](../native/macos-cross/README.md#link-on-linux) ·
[Decision](snapshot/adr/0827-the-macos-counter-separates-the-launcher-and-application-image.md)

The installed Rust linker symlinks pointed to a missing `lld-21`.
The Ubuntu amd64 package `lld-21_21.1.8-6ubuntu1_amd64.deb` matched the
local APT SHA-256
`eb4f4208329364938c91d958fcdc3226db032c88ae3529adce13c4f3983c0603`.
Used `dpkg-deb -x` in the build directory and the existing libLLVM 21.
The resolved binary reported Ubuntu LLD 21.1.8 and hashed to
`6a65863a9eba1af6b6e8969f8e96a5ad4df0e8b705f98491a28b1790ce35718c`.
No system installation or Apple SDK was used.

Use the [25i6 archive](#measured-apple-silicon-executable-object)
and [runtime object](#apple-silicon-link-and-runtime-check). Set
`LLD` to the extracted `usr/lib/llvm-21/bin/ld64.lld`, preserving its
symlink name, and `OBJ` to the directory with `counter.o` and
`inspection.json`. Run in a fresh output location.

```sh
python3 -B -m unittest discover -s native/macos-cross -v
python3 -B native/macos-cross/linux_link.py --object-dir "$OBJ" \
    --mac-archive "$MAC_ARCHIVE" --lld "$LLD" --output linux-linked
python3 -B native/macos-cross/linux_link.py --object-dir "$OBJ" \
    --mac-archive "$MAC_ARCHIVE" --lld "$LLD" --output "second link"
cmp linux-linked/link-check/Counter "second link/link-check/Counter"
cmp linux-linked/link-check/inspection.json "second link/link-check/inspection.json"
file linux-linked/link-check/Counter
```

All 56 tests passed. The initial link retained absolute temporary archive
paths in the debug map, changing the UUID and signature across runs.
With `-S`, both comparisons passed. LLD rejects Apple's undocumented
`-no_compact_unwind` switch with fatal warnings. The Linux invocation
leaves LLD's unwind generation enabled. Removing `_mach_vm_region` from
a temporary test stub caused an undefined-symbol error and no executable.

The Linux link used the same object as the Apple linker control. The
result was a thin 47,907,968-byte ARM64 Mach-O executable with SHA-256
`9196dd3ccae1df50f4e6b14c34c417d3ec4599b1b5730b9b44bbc52608dc126f`.
The entry point matched `_main` and the minimum OS was 14.0. The original
27,820,032-byte heap was 16 KiB aligned at file offset 17,596,416.
The inspector verified 11,606 SHA-256 blocks of the ad hoc signature.
Of 412 observed names from five JDK clients, 193 appeared as external
imports. Their library ordinals matched libSystem (182), libobjc (1),
CoreFoundation (9) and Foundation (1). The chained table contained
192 names. Only `dyld_stub_binder` appeared solely in the symbol table.
The earlier Apple link retained four additional direct dependencies.

A fresh kit built with `build.py` using the local Maven repository and
JDK 25i6 passed `unzip -tq`. Its packaged link driver reproduced the same
binary from the original object. Repeating the complete object build
with the measured ABI and then linking produced object SHA-256
`5cbaf878f80709a9c2c9361af5ee92cd186f941b84afad821cfd1f1a1ad6f8db`
and executable SHA-256
`0ec03c8bc4a459888a127db6704f62ee535e34e3d3f52b5dd513866fb7ad10a2`.
All other fields in the linked reports matched. The same-object link
is repeatable here. Separate Native Image builds still differ.

The private `Goldberry-Counter-arm64-linux-linked.zip` test kit uses
the first executable to isolate the linker change. ZIP SHA-256 is
`642a58f80fcbb3809df07fd94ef77d4d0f58e6b0654209a4a7ff15ea3ad5ad41`.
ZIP CRC, executable digest, non-executable file mode, smoke script and
binary inspection passed after packaging. It includes notices for local
testing. Redistribution and release signing remain unqualified.

**Apple Silicon run, 2026-12-20.** The user ran the Linux-linked kit
with `bash smoke-object.sh --ui`. Both relocated copies passed the
script's checksum, ARM64, strict macOS signature and system dependency
checks. Both reports identify the exact Linux output
`9196dd3ccae1df50f4e6b14c34c417d3ec4599b1b5730b9b44bbc52608dc126f`.
No Mac relink or new signature was needed. Each process exited with
status 0 and neither timed out.

- `smoke-4j0jhkg3.json` recorded `files` and `counter` as true. The log
  reported `Mac OS X aarch64`, `MacOSXFileSystemProvider`,
  `KQueueSelectorProvider` and `MacOsAArch64Linker`. File operations,
  loading the embedded Goldberry library, the offscreen background
  pixel and the simulated counter click passed.
- `smoke-yhf074zt.json` recorded a clean UI exit. The user also inspected
  the window and confirmed that clicking the counter worked. The script
  records no UI assertions in this mode.
- The supplied `inspection.json` matched every field of the packaged
  report, including the 193 import mappings. Its `executed: false`
  describes the Linux inspection before the two Mac launches. The
  separately rebuilt executable beginning `0ec03c8b` has no Mac report.

The Linux test suite above passed again after the report comparison.
The Mac's OS version and a separate Reset result were not reported.
Check Reset, macOS 14 and a current release when qualifying the
toolchain. This test covers one application with one toolchain.

#### macOS toolchain drift

2026-12-20 on Linux x64, working tree based on `e22b031f`. Used the
same local Counter publication, CE JDK 25 and the original 25i6 Mac
tarball and ABI ZIP from the [object check](#measured-apple-silicon-executable-object).
The [comparison table](cross-compilation.md#what-changed-in-four-installed-compilers)
lists the four installed Linux compilers. To repeat the comparison, set
`GRAALVM_HOME` and `JAVA_HOME` to each Linux installation, put its
`bin` first on `PATH`, and use the extracted Counter directory as `KIT`.

```sh
python3 -B -m unittest discover -s native/macos-cross -v
bash -n native/macos-cross/native-build.sh
bash -n native/macos-cross/link-object.sh
bash -n native/macos-cross/smoke-object.sh
python3 -B native/macos-cross/cross.py --kit "$KIT" --check-only \
    --abi "$ABI" --mac-archive "$MAC_ARCHIVE" > compatibility.json
```

All 72 tests and all three syntax checks passed. The standalone
`Goldberry-macos-arm64-abi-check.zip` contained `native-build.sh`,
`compatibility.py` and `target-files.txt`. Its extracted exporter also
passed `bash native-build.sh --export-abi` with simulated Mac tools.
The Linux importer read all 25 file digests from its output.
Each real Linux compiler applied the private
patches and selected the same 19 Java methods. With the original Mac
inputs the 25.6.5.1 builder requested 1,625 rows and exited 0. Its
normalized C digest was stable across temporary directories and the
repacked kit. Each older compiler exited 1 with different JDK, compiler
and SubstrateVM revisions and 24 surplus POSIX measurements. No mixed
pair produced an object.

Inspected the C from the 25.3 and 25.4 probes with `diff -u`.
`BuiltinDirectives.c` changed the casts used to test signedness. Compiling
the self-contained C with `cc` and comparing stdout with `cmp` gave the
same 54 rows on Linux. Those values were never fed to Native Image.
On Linux CE 25i6, `-H:QueryCodeDir` saved identical C files during
`-H:+NewCAPCache -H:+ExitAfterCAPCache` and
`-H:+ExitAfterQueryCodeGeneration` for the empty probe.

Rebuilt the Counter ZIP with `build.py` in a private output directory.
`unzip -tq` passed. For a local integration fixture, added the 25 hashes
from the original Mac archive and query hashes from the Linux Darwin
builder to a copy of the real Mac measurements. Repacked just the 25
inputs into a second tarball. These locally derived manifests exercise
the file format. They do not establish that Mac and Linux generated
identical C. From the extracted kit, with a fresh output directory, ran
the following commands.

```sh
python3 -B cross/cross.py --abi "$FIXTURE_ABI" --mac-archive "$REPACKED"
python3 -B cross/linux_link.py --object-dir darwin-object \
    --mac-archive "$MAC_ARCHIVE" --lld "$LLD" --output linux-linked
```

The object and link checks passed across different archive layouts.
The new executable had SHA-256
`2b9c690460eac3e35526ef47266db62b81e456dfc69ff53004783e76bed687bb`.
It has no Mac run. Linking the original object again with the packaged
script reproduced the [Mac-tested executable](#linux-link-without-an-apple-sdk)
byte for byte. Both LLVM drivers reported 21.1.8. The Darwin driver
passed the option probe and the ELF driver failed it. Tests rejected a
changed library and a changed C expression with unchanged row keys.

**Open on Apple Silicon.** Run the [current exporter](../native/macos-cross/README.md#collect-the-target-abi-once)
on 25i6 and a second matched CE JDK 25 pair. Compare the actual C
fingerprints and values, build and test the Linux executable alongside
the Apple-linked and native Mac controls. Check virtual thread I/O,
network selection, library loading, file operations and both UI actions.
Record macOS and SDK versions. Other matching Mac JDKs and other real
LLVM versions were unavailable here. The Gradle binding pipeline and
public modules are unchanged.

#### Local runtime drift inspection

2026-12-20, Linux x64, working tree based on `e22b031f`. Used CE JDK
25.6.5.1+2.1, Ubuntu LLD 21.1.8 and the original 25i6 Mac archive and
measurements. See the [local checks](cross-compilation.md#local-runtime-drift-checks)
and [kit instructions](../native/macos-cross/README.md#inspect-runtime-drift-on-linux).
The original export lacks Mac C fingerprints. Its legacy check still applies.

Ran `python3 -B -m unittest discover -s native/macos-cross -v` with CE on
`PATH`. All 82 tests passed. Rebuilt the woven Counter ZIP in a private
directory with `build.py` and the same snapshot repository. Checked the ZIP
with `unzip -tq` and ran these commands from the extracted kit.

```sh
python3 -B cross/cross.py --abi "$ABI" --mac-archive "$MAC_ARCHIVE" \
    --check-only > compatibility.json
python3 -B cross/cross.py --abi "$ABI" --mac-archive "$MAC_ARCHIVE"
python3 -B cross/linux_link.py --object-dir darwin-object \
    --mac-archive "$MAC_ARCHIVE" --lld "$LLD" --output linux-linked
```

The packaged preflight matched the checkout's JSON byte for byte.
It checked both branches of 21 methods, including the two poller defaults,
and 15 compiled substitution or provider methods. The three older Linux
compilers still failed the mixed-pair source and query checks with the
[local manifest fixture](#macos-toolchain-drift). An inverted
`DarwinOS.isMacOS()` in a temporary copy failed preflight before analysis.

| Input | Observed local result |
|---|---|
| Earlier diagnostic `libcounter.o` | Rejected. The append branch adds 1024 where the target JDK specifies 8. |
| [Previously Mac-tested Counter object](#linux-link-without-an-apple-sdk) | Rejected before linking. The Linux read poller override still called `Runtime.availableProcessors`. The earlier target smoke did not detect this policy difference. |
| Corrected Counter object | The append and truncate branches add 8 and 1024 respectively. Both poller setup calls receive a default of one. The kqueue poll method is present. |

The full build reads the Native Image analysis call tree and image heap
histogram in its private directory. It found the target file, kqueue and
downcall methods, one Mac AArch64 linker instance and no flagged host
providers. Fixtures with reachable epoll code or a Linux filesystem
instance in the heap were rejected. The Linux link repeated the ARM64
instruction checks and verified 193 imports and 11,606 signature pages.

| Artifact | SHA-256 |
|---|---|
| Corrected `counter.o` | `9c610ed8e631a3e062a6955cd56432e70f109e4c8a3bd2ed5f1d5ab24cf07f61` |
| Linux-linked `Counter` | `354a04e0eed4bf90915734e9f2699d3d94381d7874d8d7d2175bdc7717107a94` |
| Private `Goldberry-Counter-arm64-audited.zip` | `88e9c789d1d0b84aa8682c6eb924a98c5cf3e997cf1a02bb2fcfb82cf202106e` |

**Open on Apple Silicon.** This executable has not run on a Mac. Check
the signature and run `bash smoke-object.sh --ui` from the extracted kit.
Exercise virtual-thread socket I/O against a native control separately.
The local checks cover selected methods and object types. They cannot
validate every initialized value, user override or runtime interaction.

#### Apple Silicon socket and Reset checks

2026-12-20, Linux x64, working tree based on `f5d0b96d`, GraalVM CE
25.6.5.1, LLVM 21.1.8, the snapshot repository and the original 25i6 Mac
archive and ABI export. [Kit](../native/macos-cross/README.md#link-on-linux) ·
[Plan](cross-compilation.md#macos-arm64)

```sh
bash -n native/macos-cross/native-build.sh
bash -n native/macos-cross/smoke-object.sh
python3 -B -m unittest discover -s native/macos-cross -v
python3 -B native/macos-cross/build.py --repository "$repo" --linux-control
```

All 85 tests passed. The JVM smoke test checked file behavior, the
loopback interface and a byte exchange on a virtual thread. Both the
Linux native control and a relocated copy tested increment and Reset.
A deliberately miswired Reset failed with a count of two. The Linux
native entry point runs the UI assertions only.

Repeated the [object and link commands](#local-runtime-drift-inspection)
from the extracted kit. The socket check introduced unresolved imports
in `libnet.a`. Added the target JDK's `lib/libnet.dylib` to the measured
inputs to identify the providers, including CFNetwork. The 1,625 rows
matched. The preflight recorded 26 target files. The compiler reached
`NioSocketImpl.park`, `NetworkInterface.getByInetAddress` and
`KQueuePoller.poll`. GraalVM warned while reading the `GraalSupport`
fields `graphEncoding`, `graphObjects` and `graphNodeTypes` for the heap
report. The link used 437 observed symbols from six clients across five
system libraries. All 224 imports and 11,663 signature pages passed
local inspection.

| Private artifact | SHA-256 |
|---|---|
| `counter.o` | `dab63ce91d12bd53c6906dd12aebf9615b1b2c0191d77b3ba686652f714ffbb1` |
| Linux-linked `Counter` | `4355b3a7439884de9e1c0b38b7c658901ad34952d43d42b110ce8a084848307d` |
| `Goldberry-Counter-arm64-socket.zip` | `bb7c26532281bafc7727b96868486c9e8af5d541145bda99feafd7b9762b6550` |
| `Goldberry-Counter-macos-arm64.zip` | `016cd4c0fbb066ac345b7b28ca71d591a51e3e3fd71425547aff6880b24a89a3` |

Both ZIPs passed integrity checks under `build/macos-cross/socket-check/`.

**Mac launch blocked.** The tester reported that macOS could not verify
Counter and that the warning returned after approval. The macOS version
is unknown. On Linux, `sha256sum -c SHA256SUMS` and
`unzip -tq Goldberry-Counter-arm64-socket.zip` passed. Rechecked the
packaged executable digest and all 11,663 signature page hashes. The
executable has an ad hoc signature without a Developer ID or notarization.
The alert alone gives no runtime result. Preserve the original bytes
and record any [Apple linker control](#apple-silicon-link-and-runtime-check)
separately.

**Open on Apple Silicon.** On macOS 14 and a current release, run
`bash smoke-object.sh --ui` in the extracted socket kit. Verify increment
and Reset visibly and retain the JSON reports. Follow `CHECKS.md` in
the second kit to compare with the native Mac build and an Apple link
of the same object. Repeat the current ABI export and preflight with
25i6 and a second matched CE pair. See the [launch retry](#apple-silicon-launch-retry)
for the subsequent tester result.

#### Apple Silicon launch retry

2026-12-20, Linux x64, working tree based on `f5d0b96d`. The first
launcher deleted the assessed copy after each attempt. The updated
launcher uses `ditto --qtn` to preserve quarantine information and keeps
one executable under `link-check/run/` for both stages and subsequent
attempts. It still verifies the file before each launch. The build
remains ad hoc signed.

```sh
bash -n native/macos-cross/link-object.sh
bash -n native/macos-cross/smoke-object.sh
python3 -B -m unittest discover -s native/macos-cross
cd build/macos-cross/socket-check/retry
sha256sum -c SHA256SUMS
unzip -tq Goldberry-Counter-arm64-retry.zip
```

All 87 tests passed using CE 25.6.5.1. The runner tests used stand-ins
for the Mac tools. They checked file identity after a failed launch,
fresh directories per process, repeated signature checks and rejection
of changed files, symlinks and hard links. Compared all 296 ZIP members
and file modes. Only the launcher and README contents changed. The
[Counter digest](#apple-silicon-socket-and-reset-checks) is unchanged.

| Private artifact | SHA-256 |
|---|---|
| `retry-counter.sh` | `c6325ce2c8d24f26325df00e53fb0f7243d4ce87006823497966f6b524a8fb22` |
| `Goldberry-Counter-arm64-retry.zip` | `c0f228d5a1643cd5ccd5dd37ce893bc2b33e0de47b0d0c32d1c542d28afe1f36` |

**Apple Silicon result.** On 2026-12-20, after the launcher update, the
tester reported that all checks passed and the app worked. No JSON
report, exact macOS version or individual manual observations were
supplied. Keep the minimum and current OS comparisons, the Apple linker
and native Mac controls and the second CE pair open.

To repeat with the original extracted socket kit, place
`retry-counter.sh` next to `smoke-object.sh` and run `bash retry-counter.sh --ui`.
The retry ZIP includes the same script as `smoke-object.sh`.

### Hosted follow-up

- **Release rehearsal.** Check the [shared Mac artifacts](#apple-silicon-runner-capacity),
  [native ZIPs](#archive-and-installer-checks) and [single application marker](#single-gradle-plugin-marker)
  in a nonpublishing Release run. Verify clean Central consumers and
  [Portal resolution](#gradle-plugin-portal-rehearsal) at the applicable
  publication stages.
- **CodeQL.** Reconcile the 79 tracked findings in
  `build/reports/codeql/document-sound-follow-up.sarif` with the hosted
  branch by rule and file. Compare the same commit and analysis category.
  [Reproduction](testing.md#codeql-and-github-code-scanning)
- **Dependencies.** Check pixel output and audio decoding separately
  before adopting the candidate libyuv and minimp3 revisions.

### Desktop frame pacing

- **M1, 60 fps Text resize.** Profile the draw phase at the matched
  sizes on Linux. At 60 Hz, the median paint times for 138 common
  transitions were 32.0 ms on XWayland and 48.9 ms on native Wayland.
  Both exceed the 16.7 ms frame budget. Repeat the 60 Hz measurements
  on macOS and Windows. [Capture procedure](#compare-showcase-resize-traces) ·
  [Timing method](snapshot/adr/0779-resize-timings-compare-acknowledged-size-transitions.md)
- **Power and occlusion.** Measure cadence for occluded macOS and X11
  windows. Confirm that Wayland keeps rendering when occlusion information
  is unavailable. Check the 30 Hz SDR animation cap on macOS Low Power
  Mode, Windows battery saver and GNOME's power-saver profile.
  [Energy and selection notes](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/energy-and-selection.md)

### Platform and dependency follow-up

- **Wayland decorations.** Recheck upstream libdecor before taking on a new
  launcher or client-side decorations. A C launcher confirmed the GTK
  plugin's initial-thread requirement. Forced Wayland needs `libdecor-0-dev`
  at build time and some desktops need the Cairo plugin at runtime.
  [Linux backend decision](../book/src/adr/0086-x11-is-the-linux-default-for-now.md) ·
  [libdecor build](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0083-on-gnome-wayland-libdecor-is-not-a-fallback.md) ·
  [GTK thread evidence](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0084-the-gtk-plugin-cannot-decorate-a-jvms-window.md)
- **Mutter teardown.** Reopen on a current compositor with a reproducible
  upstream case. The original disconnect crash was in GNOME Shell 46's
  client-destruction callback under Ubuntu 24.04 with VirtualBox or vmwgfx.
  [Original investigation](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/TODO.md#platform-compositor-and-ci)
- **JVM launch on macOS.** Exercise `-XstartOnFirstThread` through Gradle's
  run task on a macOS desktop. The packaged image presents frames in CI.
  [First-thread decision](../book/src/adr/0039-macos-needs-the-first-thread.md)
- **FFM layout coverage.** Check constants alongside struct layout and
  calling-convention probes on the applicable targets.
  [FFM binding decision](../book/src/adr/0010-hand-written-ffm-bindings.md) ·
  [Struct upcall test](../book/src/adr/0017-proving-the-struct-by-value-upcall.md)
- **Native Image reachability.** If packaging breaks a screen on macOS or
  Windows, compare runner-generated tracing output with checked-in metadata.
  The bounded image smoke test exercises the default launch.
  [Native Image guide](../book/src/native.md) ·
  [Showcase CI](../.github/workflows/showcase.yml)
- **md4c.** Before changing the `v0.6.0` pin, confirm the upstream fix for
  the inline and table parsing advisory. Add regression coverage for both
  paths. [Upstream advisory](https://osv.dev/vulnerability/OSV-2022-126)

### Screen-reader bridge on hold

If platform integration resumes, check toast announcements, links and
landmarks, per-cell names, text and picker values, and the two-axis colour
picker. The semantics tree continues to support widget behavior and tests.
[Accessibility decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## Build, CI and release verification

Use JDK 25. Record the commit, platform, native library or classifier, and
any capability skips. Use the [testing runbook](testing.md) for writing tests,
diagnostics and reproducing analysis runs.

### Build and test selection

Run the Java-only checks and verify any touched native lane separately.
For an offline build, populate the asset cache with the pinned fonts and
icons first. [Asset preparation](../book/src/adr/0033-assets-are-fetched-and-compiled-not-committed.md)

```sh
./gradlew build checkLicenses checkMarkdown -Pgoldberry.skipNative=true
./gradlew test testCodeCoverageReport -Pgoldberry.skipNative=true \
    -Pgoldberry.nativeImage=true -Pgoldberry.coverage.both=true
```

A painted suite should skip when the native library is missing. Check that
path explicitly after changing a renderer-dependent test.

```sh
./gradlew test --continue -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/nonexistent/libgoldberry.so
```

To run the SDL GPU tests, use a video driver that can make a GPU device.
The Linux runner uses `offscreen` with lavapipe. `dummy` is suitable for
a module-path smoke launch using CPU presentation.

```sh
./gradlew :native:libgoldberry:gpuTest :optional:gpu:gpuTest \
    -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true
./gradlew :example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
```

Run the module-path launch after changing module exports, services,
resources or the Gradle binding pipeline. This checks JPMS encapsulation
under the application launch.

Run the native suites with the target platform library and the applicable
required flags. Verify the corresponding layout stamp and classifier for
each affected ABI. The Camera and Showcase live tests run in sequence when
they share a device.
[Native test commands](testing.md#14-native-layer)

Use a fresh headless backend per test launch. With no renderer, confirm the
non-rendering checks still run and painter-dependent checks skip.

Run the included-build `./gradlew :build-logic:test` after changing the build,
release scripts or documentation. It covers the guide, source documentation,
decision log, module layout, licensing, publication and site. `BookMarkupTest`
in `:example` inflates guide samples against the real catalogue.

### Widget development checks

For widget changes, cover markup registration, catalogue and runnable guide
examples, focus and keyboard operation, semantic names and roles, and the
light and dark states that change appearance. Check theme contrast where
affected. Verify that rebuilds preserve element state under the same key and
that bound model changes reach the widget. Add or update the applicable
behavior and rendering tests and Showcase examples.
[Core widget development](core-widgets.md) ·
[Screen-reader bridge status](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

### CI matrix

| Lane | Workflow | Checks |
|---|---|---|
| Cross-compilation E2E | [Counter and Showcase](../.github/workflows/cross-e2e.yml) | Compare isolated and batch Counter builds or exercise CPU and GPU Showcase profiles against native controls. [Evidence](#cross-compilation-qualification) |
| Signed catalog | [Manual rehearsal and promotion](../.github/workflows/catalog-promotion.yml) | Verify a staged digest anonymously. Recheck history and signatures before an explicitly authorized stable update. [Procedure](catalog-qualification.md) |
| Toolchain candidates | [Nightly toolchain manifests](../.github/workflows/toolchains.yml) | Discover CE 25+ releases, measure changed release and target pairs, check the complete catalog and verify an anonymous GHCR pull before updating the nightly tag |
| Java-only | [Linux](../.github/workflows/linux.yml) | Build, licences and Markdown, then woven tests and aggregate coverage |
| Per-platform | [Linux](../.github/workflows/linux.yml), [macOS](../.github/workflows/macos.yml), [Windows](../.github/workflows/windows.yml) | Native build and verification, ABI probes, widget and raster tests. Linux verifies Wayland through Weston and GPU on lavapipe. macOS runs Metal GPU and DMG tests. Windows runs the live tray suite and builds an MSI with WiX. |
| Native optional libraries | [Media](../.github/workflows/media.yml), [Vector](../.github/workflows/vector.yml) and [HTML](../.github/workflows/html.yml) | Build and test classifiers on all four targets. Publishing shares the desktop Mac for the [artifact checks](#apple-silicon-runner-capacity). Standalone jobs retain their own Mac. Media and Vector also run sanitizer lanes. |
| Native Showcase | [Showcase](../.github/workflows/showcase.yml) | Verify embedded libraries, present frames while resizing and package the three desktop executables. Runs on tags or on dispatch |
| Repository analysis | [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml) | Separate static analysis scans |
| Nightly | [Nightly](../.github/workflows/nightly.yml) | PIT mutation testing, SpotBugs reports and benchmarks when relevant inputs change. Dispatch can run the workflow on demand |
| Packaging | [Snapshot](../.github/workflows/snapshot.yml), [Release](../.github/workflows/release.yml), [Publish](../.github/workflows/publish.yml) | Run the library verification matrix and stage or publish the complete artifact set |
| [Native release archives](releasing.md#native-release-archives) | Release tag or dispatch | Build four dynamic and three static ZIPs. Link probes on Linux x64, Linux AArch64 and macOS AArch64. Verify ZIPs against the plugin manifest. Only a tag attaches the files to the draft. |
| Pages | [Pages](../.github/workflows/pages.yml) | Check site and book scripts, guide links and the assembled deployment |

Start with the failed test's check annotation, then read the job log and
artifacts for the matching lane.

For reflective and woven binding, run separate Gradle invocations. Weaving
rewrites class files in place. The Showcase lane also loads the libraries
and presents 300 frames during a resize in the GraalVM native image.
[CI diagnostics](testing.md#windows-ci-diagnostics)

### Apple Silicon runner capacity

For the next nonpublishing [Release rehearsal](#release-checks), verify
that the [shared Mac job](../.github/actions/macos-classifier/action.yml)
delivers the desktop, Media, Vector and HTML classifiers and all five
macOS static inputs. Check the Maven job for the four targets of each
library and all [seven ZIPs](releasing.md#native-release-archives).
Snapshot omits the static archive steps. A runner that never starts
leaves its checks open.

### Missing MSVC diagnostic

On Windows with CMake and Ninja installed, run the following in Git Bash.

```sh
./gradlew :native:libgoldberry:checkToolchain -Pgoldberry.cl=C:/missing/cl.exe
```

Expect failure with the Native Tools Command Prompt and `vcvars64.bat`
instructions. Expect `Found instead` only when an alternative compiler
is available.

### Project dependency repository order

When upgrading Gradle, check project, included-build and plugin classpath
resolution against the [repository policy](snapshot/adr/0797-gradle-handles-dependency-download-retries.md).
Check Central first, then Google's mirror, with the Plugin Portal last
for plugins. Repeat `./gradlew pitest -Pgoldberry.mirrorFirst=true`
after building the host library. Only the project order should change.

Use two loopback repositories and fresh coordinates for each case.
Serve a valid POM and JAR from the second repository. Return 404 or
repeated 429 responses for the first POM and check that Gradle tries
the second repository. Then serve the first POM and fail its JAR with
the same status codes. Check that Gradle stays with the repository
that supplied the POM.

### Static analysis

- `BoundaryTest` and `DeterminismTest` exercise package boundaries and the
  deterministic layer. `PackageInfoTest` checks package documentation and
  nullness marking.
- The Java conventions wire Spotless and PMD into `check`. Error Prone and
  NullAway run during compilation where enabled. NullAway checks packages
  marked by JSpecify in those modules. SpotBugs produces advisory HTML reports
  in `build/reports/spotbugs/`.
- Published Java modules run Javadoc with doclint during `check`.
  `checkMarkdown` checks trailing whitespace and final newlines, and
  `formatMarkdown` fixes them.
- **Open source documentation check.** On the working tree based on
  `e22b031f` (Linux x64, JDK 25), `python3 -B tooling/tools/book/guide_links.py`
  exited 1. Review the 79 Media specification citations and rerun the
  script independently of `SourceDocsTest` and `checkMarkdown`.
- [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml)
  run in separate Actions workflows. See the [Qodana runbook](testing.md#qodana--intellijs-inspection-set)
  for its local scan and gate.

The job reports findings at all severities. Its gate allows zero **new
Critical and High** findings and has no threshold for the overall count.
The [committed SARIF baseline](../tooling/config/qodana/baseline.sarif.json)
contains 250 records, of which 248 are `unused` and two are
`WhileCanBeDoWhile`. Qodana marks fingerprints that match as `unchanged`.
Moved or refactored code can produce a new fingerprint for an existing
issue. [Baseline matching](https://www.jetbrains.com/help/qodana/baseline.html) ·
[Quality gates](https://www.jetbrains.com/help/qodana/quality-gate.html)

CodeQL results belong to a specific branch, commit and analysis category.
Compare the same filters and tracked files when reconciling local SARIF with
GitHub alerts. Confirm the CodeQL job completed and Qodana's inspection ran
and passed the gate on the revision under review.
[CodeQL reproduction](testing.md#codeql-and-github-code-scanning) ·
[Qodana reproduction](testing.md#reproduce-a-hosted-run-locally)

### Release checks

Run the repository, guide and site checks before a numbered release. Use
JDK 25 for doclint and a native renderer for the full Showcase suite.
The repository suite includes `SourceDocsTest`, `BookTest` and
`DecisionLogTest`. Showcase runs `BookMarkupTest` against the real catalogue.

```sh
./gradlew :build-logic:test checkMarkdown javadoc
./gradlew :example:test
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
MDBOOK_OUTPUT__HTML__SITE_URL=/docs/ mdbook build book -d /tmp/goldberry-site/docs
./gradlew checkLicenses -Pgoldberry.releaseCheck=true
```

- Dispatch **Release → Run workflow** on the candidate master commit. Inspect
  the `goldberry-maven` rehearsal artifact. Check all four targets, Linux x64 and
  AArch64, macOS AArch64 and Windows x64, for the desktop, Media and Vector
  classifier jars and layout stamps. Check the web-view shim and optional
  HTML classifiers where published. Check the marker, implementation and
  consumer results in the rehearsal job. Cover the same artifact matrix in
  the native lanes before publication. [Release workflow](../.github/workflows/release.yml) ·
  [Local packaging rehearsal](releasing.md#rehearsing-locally)
- Review the upstream notices against the current pins. Refresh a component's
  licence from the pinned checkout after an update. Check that the README,
  installation guide, first application guide, site preview announcement and
  changelog use the correct version and coordinates.
  `ReleaseNotesRepositoryTest` checks the coordinates against the changelog.
  Review the generated notes with `./gradlew -q :core:releaseNotes`.
- Check the promoted examples and screenshots, Showcase guide links, card
  coverage and the shipped search index. After adding or renaming a Showcase
  card, regenerate the index with
  `./gradlew :example:test --tests '*SearchIndexTest*' -Dgoldberry.golden.update=true`.
  [Guide and picture commands](book.md#pictures)
- After changing the Gradle wrapper, check `./gradlew --version` with a fresh
  Gradle user home on JDK 25. Use the published binary distribution SHA-256
  when regenerating it and compare the wrapper JAR with the checksum for the
  same release. [Gradle release checksums](https://gradle.org/release-checksums/)

### Book and site checks

```sh
./gradlew :build-logic:test checkMarkdown
./gradlew :example:test --tests '*BookMarkupTest*' -Pgoldberry.skipNative=true
./gradlew -p tooling/build-logic test --tests 'dev.goldberry.build.site.*'
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
python3 tooling/tools/book/guide_links.py
```

The included build covers links, anchors, catalogue headings and source
documentation. Pages checks the assembled artifact, including paths in
`site/content.js` and `site/news.js`. Match download metadata to the published
filenames. Run the picture tests without the update flag to verify a visual
change. After deployment, check the landing page, `/docs/`, `/sitemap.xml`,
`/robots.txt` and `/llms.txt`. The Node suite covers consent and the book's
screenshot viewer.
[Book runbook](book.md) · [Site deployment](site.md)

### Compare Showcase resize traces

Run the Text screen on the same display with the same refresh rate, scale,
renderer and window sizes. For example, on a GNOME Wayland session, run this
command once with `driver=x11` and again with `driver=wayland`.

```sh
driver=x11
./gradlew :example:run -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/path/to/libgoldberry.so \
    -Pgoldberry.example.screen=text -Pgoldberry.example.frames=300 \
    -Pgoldberry.example.size=960x640 -Pgoldberry.example.resize=1280x800 \
    -Dgoldberry.log.level=TRACE -Dgoldberry.backend.videoDriver="$driver" \
    > "$driver.log" 2>&1
```

Check that both runs reach the frame limit and report the intended display
refresh and GPU backend. The comparison reports median frame, paint and
present times for the acknowledged size transitions common to both traces.
[Resize target](#desktop-frame-pacing)

```sh
python3 tooling/tools/render/compare_resize.py x11.log wayland.log
```

The frame limit checks completion. Compare the cadence against the
16.7 ms frame budget at 60 Hz and inspect late frames as well as median
timings. Run the comparator tests with
`python3 -B -m unittest discover -s tooling/tools/render -v`.

### Media GPU parity on Linux

Run the parity suite headlessly with the installed renderer and Media
library. Use task-scoped `--rerun` when changing the driver environment so
the comparison executes on the selected Vulkan implementation.

```sh
VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json \
GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true \
./gradlew :optional:media:gpuTest --rerun -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/path/to/libgoldberry.so \
    -Pgoldberry.media.libdir=/path/to/media/lib \
    -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true
```

This selects lavapipe's reference filtering path. Run again with
`GALLIVM_PERF` unset to measure the default sampler. On Mesa 26.0.8 the
default 8-bit filter produced a three-level red, green or blue channel
delta in some fixtures, and the reference path met the two-level bound.

For a shader change that addresses the default filter, rerun against default
lavapipe sampling and measure its cost on a hardware driver.

## Feature acceptance

### Optional content module acceptance

| Work | Check |
|---|---|
| Interactive diagram | Pan and zoom the Showcase approval flow. Click a node and reach it by keyboard. Both report the same ID. Update the workflow while zoomed in and confirm that selection, the updated label and the rejection loop still identify the right step. |
| Spreadsheet grid | In the configuration matrix, reject a paste across a read-only column and round-trip a range with empty cells through TSV. Instrument cell requests on a large synthetic sheet and confirm that scrolling requests a bounded window on both axes. |
| Maps | Pan and zoom an offline route map. A marker stays aligned with its route, selection reports its ID and a missing tile leaves adjacent tiles usable. |
| EPUB | Open an offline manual, follow a cross-chapter link with a relative image, resize and reopen at the saved passage. |
| 3D models | Open a two-part GLB, fit both parts in view, orbit and select the rear part by its ID. Check the message for unsupported required asset features. |
| Diff viewer | Use one pair of files with an insertion, a deletion and a wrapped replacement. Check that unified and side-by-side modes visit the same changes in order. |

For each new view, cover model changes and keyboard behavior. Exercise KDL
discovery in a consuming application on the module path. For a module with
a native dependency, exercise classifier packaging and a Native Image
launch before publication. [Content module plan](content-modules-plan.md)

### Widget acceptance

| Widget | Check |
|---|---|
| Number field | With a step of 0.25, type `-`, finish typing `-1.25` and commit. The model receives one valid number. Stepping up yields `-1.00`. Test both bounds, an invalid commit and cancellation. |
| Command palette | Open it by keyboard, narrow the list, move to a result and press Enter. Exactly one command runs. Escape dismisses the palette and returns focus to the invoker. Removing a recent entry clears it from the results. |
| Property grid | Change an approval step's label and timeout, reject an invalid timeout and reset the original value. Switch steps with a draft open and check that the next step shows its own values. |
| Split button | Choose “Run native” from the menu and repeat it with the primary button. Opening or dismissing the menu leaves the run count unchanged. |
| Range slider | Trim a clip with the pointer. Bring both endpoints together and separate them again using the keyboard. Check the reported endpoints after each change. |
| Tree table | Expand a Gradle module to compare task durations. Collapse it while a child is focused and confirm that focus returns to the parent. |
| Filter builder | Build “Status is Open AND (Priority is High OR Owner is me)”, save and reopen it, then edit one rule. Confirm that grouping and value types survive the round trip. |
| Dock layout | Move an inspector beside an editor, restart and restore the arrangement. Remove a panel and repeat to check that the remaining panels are reachable. |

Use offscreen interaction tests for keyboard operation, validation, model
updates and focus restoration. Check light and dark rendering for states
that change appearance. [Widget expansion plan](widget-expansion-plan.md)

### PDF engine acceptance

- **Module boundary.** Use `jdeps --print-module-deps` on a minimal modular
  consumer, run it in a `jlink` image without `java.desktop` and inspect the
  distribution for PDFium binaries.
- **First thumbnail.** Use a self-authored one-page PDF with a coloured path
  and asymmetric Flate image to probe the exported paint operations, clipping
  and pixel ownership. Read the page box in a renderer-free test. In a
  renderer-backed test, check all four corners after cropping, rotation and
  rendering at two sizes. Opening an encrypted file must give a typed result.
- **Representative attachments.** Use the report with subset fonts and
  Cyrillic, a scanned page, and a slide with a reused Form XObject. Check that
  a rotated phrase can be selected at two zooms and copied verbatim, a JPEG
  scan paints and a link lands on the correct page after an incremental update.
- **Viewer.** Switch files during rendering and check that only the new
  document appears. Revisit an evicted page. Use a driven event loop for
  zoom, selection, cancellation and close.
- **Packaging.** Check KDL discovery in a consuming application on the
  module path. On each supported desktop, run a GraalVM Native Image smoke
  test that opens a fixture, renders a thumbnail and extracts a phrase.
  Compare the packaged bytes of a base app with the same app plus PDF.
- **Fixtures and benchmarks.** Use deterministic samples with documented
  redistribution rights. Assert object resolution, glyph placement,
  extracted text and error results in Java-only tests. Cover truncated
  streams, invalid offsets, cycles, budget exhaustion and an unsupported page
  beside a supported one. Use pixel goldens with known expected output and
  benchmark first-thumbnail latency, repeated zoom, peak memory and raster
  cache bytes on the same fixtures. Record which fixture demonstrates each
  supported-feature matrix row. [PDF engine plan](pdf-engine-plan.md)

### Native task ownership

Run the plugin checks with JDK 25.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:test \
    :native:gradle-plugin:check :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
```

Run the [two-project fixture](../native/gradle-plugin/src/test/fixtures/native-tools/README.md)
on Linux x64. Repeat `:app:nativeRun :app:nativeTest`
offline with the project's Wrapper and configuration cache. Check
compiler ownership per project, missing and conflicting launchers,
native tests and a relocated desktop application.

### Single-host build matrix

**2026-12-19 · Linux x64.** The [matrix](cross-compilation.md#host-and-target-matrix)
separates packaging, native compilation and target execution. All probes
ran locally.

**JVM packaging passed.** Used the standalone [counter](../native/gradle-plugin/src/test/fixtures/counter/README.md),
Temurin 25.0.5.1, Gradle 9.9.3 and the existing local 2026.4-SNAPSHOT
Maven repository including the plugin and all four native classifiers.
In a temporary copy, ran the following once per classifier and once
with the full list, saving the ZIP after each invocation.

```sh
targets=linux-x64,linux-aarch64,windows-x64,macos-aarch64
./gradlew --offline -Pgoldberry.version=2026.4-SNAPSHOT -Pgoldberry.repository="$repo" \
  -Pgoldberry.targets="$targets" distZip test
```

All five ZIPs passed CRC checks and contained both launch scripts and
exactly the selected native JARs. Checked the nested libraries with
`file` for ELF x86-64, ELF AArch64, PE32+ x86-64 and Mach-O arm64.
The host JUnit test passed. After extraction outside the project,
`hello/bin/hello --smoke` passed for the x64 Linux and combined ZIPs.
The other platforms were inspected only.

**Native Image.** Compiled a Java main class that prints one line with
GraalVM CE 25.4.4.1.1. Used the installed Linux x64 toolchain without a
foreign SDK. Ran each target separately.

```sh
javac Hello.java
native-image --target="$target" -Ob --parallelism=2 -J-Xmx2500m \
  -J-XX:TieredStopAtLevel=1 -cp . Hello "hello-$target"
```

| Target | Result |
| --- | --- |
| `linux-amd64` | Generated an x86-64 ELF executable that printed the expected line. |
| `linux-aarch64` | The installed x86-64 compiler failed the target architecture check. |
| `windows-amd64` | Initialization could not load the Windows `WinNTFileSystem` substitution target. |
| `darwin-aarch64` | Initialization could not load the Darwin `HostLocaleProviderAdapterImpl` substitution target. |

### Native library descriptors

Compare the [local library](snapshot/goldberry-gradle-plugin.md#load-a-local-native-library)
and a classifier archive using one logical name. Check
the same layout on the JVM and in a moved native executable. Reject
collisions, missing files, escaping links and target mismatches. Check
other desktop loaders, installer layouts and ZIP extraction with file
modes and links. Keep build provenance separate from the runtime descriptor.

### Single Gradle plugin marker

Follow the [publication procedure](releasing.md#gradle-plugin-publication)
in the hosted rehearsal and in clean Groovy and Kotlin consumers of
Central snapshots and the numbered release. Verify `dev.goldberry.application`
launches the counter and weaves libraries. Check the descriptor, marker
POM, sources and Javadoc. The old weaving ID must fail to resolve.

For a focused local check with the dependencies cached, use a fresh
Maven repository. The full counter and portable distribution suites
also require the [toolkit and classifiers](releasing.md#rehearsing-locally).

```sh
repo=$(mktemp -d)
./gradlew --offline -Pgoldberry.skipNative=true -Dmaven.repo.local="$repo" \
    :native:gradle-plugin:publishToMavenLocal :native:weaver:publishToMavenLocal
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:test \
    -Pgoldberry.consumer.repository="$repo" -Pgoldberry.consumer.offline=true \
    --tests '*PublishedPluginArtifactsTest' --tests '*applicationPluginWeavesLibraries' \
    --tests '*standaloneWeavePluginIsUnavailable' \
    --tests '*offHostTargetOverrideDoesNotScheduleLocalCompilation' \
    --tests '*mixedDirtyBuildFailsPreflightAndClearsOnlySelectedResults'
```

### Gradle Plugin Portal rehearsal

Check the [local handoff](releasing.md#rehearsing-locally) against the
Central artifacts and the native checksums. After a public tagged
release, use the protected [Portal workflow](releasing.md#gradle-plugin-portal)
for authenticated validation. Submission needs separate authorization.
After approval, test the public listing in both counter DSLs with fresh
Gradle homes and the default plugin resolver.

### Gradle application and IDE plugin acceptance

Use the [standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
and a clean Gradle user home for each consumer. The
[plugin plan](gradle-plugin-plan.md) lists the remaining targets.

1. **Portable distributions and executables.** On Windows x64, macOS
   AArch64 and Linux AArch64, run the Linux-built JVM ZIP with JDK 25.
   Verify first-thread startup on macOS. With GraalVM for JDK 25 and
   the host linker, run `nativeCompile` and `nativeRun`. Edit the model
   and CSS, rebuild and check the bound action and styling. Verify the
   Linux AArch64 executable on ARM hardware before advertising support.
   [Showcase matrix](../.github/workflows/showcase.yml)
2. **Resource loading.** With `--exact-reachability-metadata`, verify that
   the core loader can proceed from its first named-module resource lookup
   to the classifier classpath. GraalVM 25.4.4.1.1 stopped at the first lookup.
3. **Hosted builds and publication.** Test the
   [live runner matrix](gradle-plugin-plan.md#collect-executables-from-live-runners)
   with successful, unavailable and failed targets. Check executable
   permissions, checkout SHA and smoke results. Verify the single
   application marker through the [publication procedure](releasing.md#gradle-plugin-publication).
4. **IDE compatibility and editor.** Install a single ZIP on compatible
   IDEA and OpenIDE builds. Check KDL parser support against the corpus,
   incomplete edits and both distributions. In both IDEs, navigate from
   `press="counter.press"` to the action and render offscreen with the
   project JDK. Compare valid and invalid parser fixtures with the actual
   parser and inflater. Include partial documents, slashdash comments,
   repeated keys, parent-read attributes, a custom widget and actual
   Showcase documents. From `.primary`, Find Usages returns the matching
   token in `class="primary compact"` and the Java argument. It excludes
   comments, an unrelated label and the other module's unreferenced
   stylesheet. Go to Declaration lists applicable light and dark variants.
5. **Project wizard and launch.** Use the same starter in IDE tests and
   command-line CI. Run the generated Gradle wrapper outside either IDE,
   including on Windows. From both IDEs, check that JVM run
   increments the counter and JVM debug hits a breakpoint in the action.
   Launch the fresh native executable and check its button updates the label.
   Smoke-test native launch on supported hosts.
6. **Preview and release.** In both IDEs, check that unsaved CSS changes
   update the screen. Breaking KDL retains the last image with a source-linked
   diagnostic. Fixing it clears the error. Compare fixed-size light and dark
   renders to the same fixture in a headless test. Check that missing renderer
   dependencies name the appropriate module and classifier. Run Plugin
   Verifier for the IDEA build range and install the release ZIP in both IDEs.
   Repeat the counter workflow with optional CSS support disabled.
   [Plugin Verifier](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html) ·
   [IDE plugin plan](ide-plugin-plan.md)

### Native build console and tool events

Run `goldberryPackageTargets` with `--console=rich` and `--console=plain`.
Use `goldberryReplayBuild --build-id=<id>` to compare each run with its
[recorded events](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs).
Check transfer counts, compiler phases, installer exits, application tests,
smoke results and output sizes. Exercise cancellation during live hosted
transfers, partial collection, IDE disconnection and replay in both IDEs.

### Native distribution acceptance

The [distribution plan](gradle-plugin-plan.md#native-distributions) and
[build reporting contract](gradle-plugin-plan.md#build-progress-and-logs)
are under development. Use the standalone counter in both Gradle DSLs and a second
fixture with optional libraries. Keep the [existing plugin checks](#gradle-application-and-ide-plugin-acceptance).

1. **Release inputs.** Use Gradle TestKit with a local release fixture.
   Check target and module selection, cold and cached downloads, offline
   builds, local snapshots and invalid checksums, ABIs and archive paths.
   Build outside the checkout with GraalVM 25 and the host linker, without
   the superbuild sources. Confirm JVM and tracing tasks keep working.
2. **Linkage and resources.** Exercise each linkage with embedded, external
   and hybrid assets. Inspect dependencies and image resources for duplicates.
   Move the directory, change the working directory and run static and
   dynamic builds with an unusable temp directory. Check FFM calls, ABI
   layouts, optional modules and missing WebView runtimes. Verify nested CSS
   imports, images, fonts, KDL, localization and module isolation. Replace
   external CSS without relinking, then test missing and escaping paths.
   Compare executable, installed and compressed sizes for identical inputs.
3. **Packages.** On clean target systems install, launch, upgrade and remove
   each advertised format. Verify desktop metadata, permissions, retained
   user data, signatures, timestamps and applicable notarization tickets.
   Exercise missing credentials and tampered artifacts. Test signed macOS
   rendering on Apple Silicon. Verify hosted collection of multi-file
   outputs, failed targets and cancellation without stale results.
4. **Reporting.** Use synthetic tool output and a fake clock to compare
   step IDs, parentage, ordering and outcomes across rich and plain Gradle
   runs, file replay and [both IDEs](ide-plugin-plan.md#native-packaging-and-live-build-progress).
   Include concurrent targets, unknown totals, cache hits, skips, subprocess
   failures, cancellation and an IDE disconnect. Assert one terminal state
   per step, actionable diagnostics and links to this run's verified outputs.
   Inject fake credentials in arguments, URLs, split streams and exceptions.
   Check every destination for leaks and plain logs for terminal escapes.

#### Archive and installer checks

- Assemble the [local ZIP](gradle-plugin-progress.md#local-zip-format)
  from core, WebView, Media, Vector and HTML classifier files. Run
  `goldberryResolveNativeLibraries --offline --configuration-cache --build-cache`,
  move the output aside and repeat. Compare both trees with the ZIP.
- For a public tag, verify [all seven archives](releasing.md#native-release-archives)
  against `SHA256SUMS` in the signed plugin JAR. Resolve each in a clean
  Gradle home. Move the staged output aside, repeat with `--offline --no-build-cache`
  and compare the trees. A changed pin must reject the cached ZIP.
- Qualify static Native Image builds on Linux and macOS AArch64.
  Windows static linkage needs MSVC-compatible Media and Vector archives.
  Exercise the full linkage and resource matrix on the supported desktops,
  including Showcase and a live WebView page.
- Run `:native:gradle-plugin:test --tests '*WindowsInstallerTest'` on
  Windows x64 with WiX 4.0.6 and `--tests '*MacInstallerTest'` on macOS
  AArch64 with `hdiutil`. Run `nativeVerify` on the
  [counter](../native/gradle-plugin/src/test/fixtures/counter/README.md#native-distributions-and-packages).
  Check DEBs on both Linux architectures, signed MSI upgrades and
  Authenticode timestamps. Check notarized DMGs, Gatekeeper, Hardened
  Runtime, JIT rendering and camera and microphone prompts on Apple Silicon.

### Browser target acceptance

Review the [browser plan](web-target.md#5-decisions-for-the-owner) with the
owner before the spike. Refresh the compiler and browser compatibility
evidence before choosing an implementation.

| Phase | Check |
|---|---|
| 0. Compiler and rendering spike | Compile `:common` and the pure-Java slice of `:core` (CSS, KDL, widget and element trees, layout model) through TeaVM 0.16 Wasm GC and through Web Image if an Oracle GraalVM 25.1+ build is available. Record refusals including missing classes, bootstraps, reflection and `ServiceLoader`. Build Blend2D with `BLEND2D_NO_JIT`, HarfBuzz and Yoga with Emscripten. Render a button with text and a shadow in a C test and compare with the desktop golden under RASTER tolerance. Show pixels in the browser after the compiled Java code calls the module and reads the Blend2D buffer through a `ByteBuffer`. Measure the compiled toolkit, Wasm C libraries and fonts. Record the results before choosing the compiler and drawing path. |
| 1. Core compilation | `:core` and `:widgets` compile for the browser target in CI. |
| 2. Native bindings | The core text and paint tests that need no window pass in a headless browser. |
| 3. Browser backend | Run the counter in Chromium and Firefox. Check text input, scripted IME composition, resizing and HiDPI. |
| 4. Showcase | Capture the browser-supported screens in headless Chromium with Playwright and compare with desktop goldens under RASTER tolerance. Exercise Firefox manually initially. |
| 5. Packaging and CI | Run the browser CI lane on each push and stage the guide section. |

## Document views and UI sound checks

### Large Markdown previews

Before adopting incremental parsing, measure parsing separately from
styling and layout on the same large note. Compare sectioned, continuous
and full views. Check selection and keyboard access to distant tasks and
links. [Document views](snapshot/components/content.md)

### Engine-backed HTML

Check the optional HTML classifier in a Native Image on each supported
target. Verify the fallback when the classifier is absent. For rendering
changes, use the [probe procedure](../tooling/tools/litehtml-probe/README.md#retained-probe-limits)
and the [HTML resource contract](content-widgets.md#engine-backed-html).

### UI sound device checks

On a physical audio device, play repeated cues over audible Media
playback while keeping microphone capture active. Check device ownership
and confirm that shutdown releases all references.

## GPU

| Area | Verification |
|------|--------------|
| HDR output | On an HDR display, exercise a supported HDR10 or extended-linear swapchain. Keep toolkit UI at SDR reference white and verify that the scene can draw above it. Media tone-maps HDR for SDR. [Colour decision](../book/src/adr/0659-hdr-and-wide-gamut-video-is-tone-mapped-to-sdr.md) |
| Windows hardware ray tracing | Run `HardwareRayTracerTest` with `goldberry.raytracing.required`, `:optional:gpu:rayTraceProbe` and the ray-traced Showcase room on a Windows machine with a Vulkan ray-tracing GPU. [Ray-tracing guide](../book/src/components/gpu.md#ray-tracing) |
| macOS hardware ray tracing | Check which ray-tracing capabilities a real Metal device and MoltenVK expose. Use the existing lighting reference for any candidate tier. [Vulkan tier decision](../book/src/adr/0666-rays-are-traced-on-a-vulkan-device-of-the-toolkits-own.md) |
| In-place composition (T-30) | Run a composited window on Metal and Direct3D 12. Record the selected upload path and exercise repeated damaged frames and fallback. Measure memory and transfer costs with the upload benchmark and runtime device probe. [In-place composition](../book/src/components/gpu.md#a-composited-window-paints-in-place-too) |
| Desktop recovery | Move composited windows between displays with different scales and refresh rates. Test recovery from a GPU switch or device loss and check the CPU fallback. [Presentation decision](../book/src/adr/0480-windows-present-through-the-gpu-by-default-and-on-the-cpu-where-it-cannot.md) |
| Showcase and Media presentation | Run `:example:gpuTest` for the Showcase room and `:optional:media:gpuTest` for video parity on the target driver when changing presentation. Linux and macOS workflows run native and optional GPU tasks. [Media GPU parity](#media-gpu-parity-on-linux) |

## Media

### Media libraries and playback

- With JDK 25, run `:optional:media:check -Pgoldberry.skipNative=true` with
  `-Pgoldberry.media.libdir=<dir> -Pgoldberry.media.required=true` to require
  an existing Media library and layout file. Add
  `-Pgoldberry.platform.required=true` to require the host system-decoder lane.
  Use the superbuild's install directory for tests against a local build.
  The four-target Media lane runs codec, module and packaging checks. The
  bundled library and each classifier have separate layout and loading checks.
  [Media workflow](../.github/workflows/media.yml)
- Check exports after linking with `check_exports.cmake`, using
  `exports/goldberry-media.symbols`. Compare the generated
  `media-layout.properties` with Java layouts and the Linux x64 fixture.
  The target is 5 MB stripped and the build fails above 6 MB.
- Check virtual-clock playback, fallback between providers, and seeks against
  the fixture corpus. Use `VirtualSink` for audio timing and a manually
  advanced `MediaClock` otherwise. For CPU presentation, advance to fixed
  timestamps and compare byte-exact `BLImage` output. The software AV1 and VP9
  fixtures use FFmpeg's `framemd5` as reference. [Media scenarios](goldberry-media.md#7-key-scenarios)
- Check the Cisco OpenH264 binary's distribution terms and codec profile
  coverage before adding the proposed provider.
- On the target GPU driver, run `:optional:media:gpuTest` for CPU/GPU pixel
  parity. The SDR comparisons use `YuvConverterTest` and `VideoOnGpuTest`
  against one Java reference. The per-channel tolerance is 2 levels for 8-bit
  and 3 levels for 10-bit, where the libyuv path truncates its last shift.
  Tone-mapped CPU present is within one level of the reference. GPU present
  is within six levels of CPU present on the tone-mapped fixture.
  [Media GPU parity](#media-gpu-parity-on-linux)

### Vulkan AV1 hardware decoding

This check is open on an AV1-capable Vulkan Video device. Use a driver with
an AV1 decode queue that supports both 8- and 10-bit Main 4:2:0 and set
`JAVA_HOME` to JDK 25. On Linux, select the target driver using
`VK_DRIVER_FILES` when multiple Vulkan implementations are installed.

```sh
./gradlew :optional:media:test --rerun \
    --tests 'dev.goldberry.media.platform.vulkan.VulkanVideoDecodeTest.bitExact' \
    -Pgoldberry.skipNative=true
```

Check the two 256×144 AV1 rows in
`optional/media/build/reports/tests/test/index.html`. The 8-bit
`clip-av1-256.mkv` row uses NV12 and the 10-bit `clip-av1-256-10bit.mkv` row
uses P010. Both must execute and pass the frame count, timestamp and exact
decoded checksum assertions. A skipped row leaves the hardware check open.

[Hardware test](../optional/media/src/test/java/dev/goldberry/media/platform/vulkan/VulkanVideoDecodeTest.java) ·
[Vulkan Video decision](../book/src/adr/0663-vulkan-video-decodes-on-the-gpu-with-the-headers-read-in-java.md)

## Downstream desktop verification

| Request | Check |
|---------|-------|
| T-05 | On Linux X11 and Wayland, Windows and macOS, use the Showcase Capture screen with a USB camera and headset microphone. Unplug and replug both, select a device and mode, and record and play a clip. Check the macOS permission prompt and Linux's PipeWire selection. In a packaged Flatpak, confirm that portal permission grants access to the PipeWire remote and delivers frames. Confirm that denial leaves capture unavailable and the Showcase responsive. The pinned SDL has the D-Bus portal path. [Camera guide](../book/src/components/camera.md) · [PipeWire notes](upstream/sdl-pipewire-camera-buffers.md) |
| T-08, T-32 | Test the JavaScript bridge, user agent on the initial request, cookie deletion and jar clearing on WKWebView and WebView2. [Web view sign-in](../book/src/components/content.md#signing-in-through-a-page) |
| T-09, T-10 | Check keychain store, lookup and delete on macOS and Windows. Deliver a registered URL from macOS to the running app and verify its single-instance handoff. [Tessera handoff](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/answers-tessera.md) |
| T-16 | Resize a GPU video tile during a layout transition. Confirm the layer tracks the animated box. [GPU window model](../book/src/components/gpu.md#what-the-module-does-to-a-window) |
| T-19, T-29 | Check notification activation and badge reset on Windows. Verify an unfocused global shortcut's press and release on Windows and macOS. [Global shortcuts](../book/src/guide/input.md#global-shortcuts) |
| T-20 | Exercise outgoing and incoming native drops. [Drag-out procedure](#native-drag-out-checks) |
| T-25 | Exercise native spelling on Windows and macOS. [Spelling procedure](#native-spelling-checks) |
| T-30 | Exercise in-place composition on Metal and Direct3D 12. [GPU checks](#gpu) |

### Showcase card navigation

On Windows 11 with Direct3D 12 at 125%, open **Design system**. Click
**Accessibility baseline**, **Scroll bars** and **Keyboard conventions**
once each while the preceding highlight is visible. Check that each
click navigates, the tooltip aligns with its chip and the thumb fades
in place at the new position.

#### Tooltip wrapping and live DPI changes

With the rebuilt Windows library, change the active monitor from 100%
to 125% to 150% and back while Showcase is running. Check the layout,
pointer targets and full **States** tooltip at each step. Repeat across
two monitors at different scales.

For the X11 popup tests, set `library` to the absolute path of
`libgoldberry.so`. Limit forced scaling to the selected tests.

```sh
for scale in 1 1.25 1.5; do
    SDL_VIDEO_DRIVER=x11 SDL_VIDEO_X11_SCALING_FACTOR=$scale \
        xvfb-run -a -s "-screen 0 2560x1280x24" ./gradlew --offline \
        -Pgoldberry.skipNative=true -Dgoldberry.native.library="$library" \
        :core:test --tests '*.Sdl3PopupTest.real*' \
        --tests '*.Sdl3PopupTest.popupIsSeeThroughOnX11' --rerun
done
```

#### Live cursor scaling

On native Wayland, Windows and macOS, change the display scale with
the pointer stationary. Check that the cursor size and hot spot follow
the display and that the cursor changes when the control underneath
moves. Check the hand over **Scroll bars** while its tooltip opens.

On X11 leave `SDL_VIDEO_X11_SCALING_FACTOR` unset. Update `Xft.dpi`
and `Xcursor.size` with `xrdb -merge`, signal `Xft/DPI` through
`xsettingsd` and inspect `XFixesGetCursorImage`. Allow for discrete
theme sizes and check a fixed `XCURSOR_SIZE` override.

#### GNOME title bar scaling

On a full GNOME desktop with XWayland, change the scale in Settings
and back while maximized, then while restored. Compare the title bar
and controls to a freshly opened window. Check that the window keeps
its state and its buttons still work.

### Scaled pointer input

On Windows 11 with Direct3D 12, set the scale to 125% before launch.
Maximize Showcase and check that hover and click select the same row.
Repeat after moving between displays with different scales.

To replay [#5](https://github.com/DigitalSmile/goldberry/issues/5) on X11,
set `SDL_VIDEO_DRIVER=x11`, `SDL_VIDEO_X11_SCALING_FACTOR=1.25` and
`-Dgoldberry.gpu=off`. In a 2560 × 990 client area, send window-relative
clicks with `xdotool`. Expect Choices at (875, 568) on Home, Buttons at
(108, 495) in the sidebar and Design system at (125, 404).

### Native drag-out checks

On X11, Wayland, Windows and macOS, use the Showcase Input screen to drag a
file to a file manager and an image into an application that requests its
bytes. Repeat in the opposite direction and onto a drop target in Goldberry
from a drag that began in Goldberry. Verify cancellation, the reported
operation and the first click after the drag. After X11 INCR lands, include
an image larger than one server request and a target that declines a drop
in the XDND coverage. After the Wayland target path lands, include an
in-app offer with only a custom MIME type. Check that app-to-app drops,
incoming external drops and clipboard operations still share the same seat
and data device. [Drag-out plan](drag-out.md)

### Native spelling checks

Use JDK 25 and set `GRAALVM_HOME` to a Java 25 GraalVM distribution:

```sh
./gradlew :example:nativeImage
example/build/native/goldberry-showcase-linux-x64 -Dgoldberry.example.screen=forms
```

Use `goldberry-showcase-macos-aarch64` on macOS Arm64 and
`goldberry-showcase-windows-x64.exe` on Windows. Select **Spelling** from
the Forms screen navigation and run these checks on Windows and macOS.

1. Right-click `jorney` in the title and choose **journey**. Undo restores
   `jorney` in one step.
2. Scroll the page, then put the caret in `jorney` and press Shift+F10.
   The menu opens beside the field. Enter accepts **journey**.
3. Open the menu on `recieved` in the note. Enter accepts **received**.
   Reopen after undo, then use Down and Enter to choose **relieved**.
   Verify the surrounding words and the line break after each edit and undo.

## Design and web-view checks

### Widget accessibility and layout

Exercise keyboard focus and operation, semantic names and roles, both
themes, contrast, reduced motion and opaque materials for reduced
transparency. Check layout through 150% text scale, the reserved scroll
gutter, and 32 px targets where the control design calls for them.
[Design baseline](design-system.md#4-accessibility-baseline) ·
[Widget development checks](#widget-development-checks)

### Chart dashboard

On a desktop, exercise Add chart, Edit, Remove, Save and Cancel in
Showcase. Verify focus, keyboard and pointer operation and card layout
in both themes. [Dashboard](snapshot/charts.md#chart-dashboard)

### Comparison and schedule charts

Check the waterfall balance, bullet targets and bands, state lanes and
Gantt progress on a desktop. Compare pointer and keyboard readings in
both themes. Confirm that editing preserves the card ID.
[Chart guide](snapshot/charts.md#waterfall-chart)

### TeX formulas and Markdown

Run the Native Image and hosted desktop versions of the Showcase
Markdown screen. Check inline baselines, matrix layout, selection,
copying TeX and fallback for unsupported commands.
[Guide draft](snapshot/math.md)

### Scientific plot types and viewport

On a physical trackpad and on the remaining desktop platforms, check
the five Showcase plots. Verify pointer-anchored pinch zoom, ordinary
wheel scrolling, keyboard navigation and reset. Check clipping and
marker selection at maximum zoom. Verify the same screen in Native Image.
[Plots guide](snapshot/plots.md)

### Embedded web-view animation

Use the [web pump probe](web-pump-probe.md) to distinguish delayed
timer delivery, stalled rendering and missing animation callbacks.
