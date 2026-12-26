# Cross-compilation E2E

In GitHub Actions open **Cross-compilation E2E** and choose **Run workflow**.
The [workflow](../../../.github/workflows/cross-e2e.yml) is manual and read-only.
It builds the application plugin from the selected checkout and uses the
matching Goldberry snapshot libraries. If the selected commit has a
Snapshot run, planning waits for the latest run to succeed before any
builder resolves dependencies. For a commit with no Snapshot run, make
sure the published libraries are compatible before dispatching. No
plugin publication is needed.
The fixture records the checkout plugin's SHA-256 during configuration.
Replacing the JAR invalidates the fixture's cached configuration even
when its snapshot filename stays the same.

Choose the `profile` for the question you want to test.

| Profile | Build and destination checks |
|---|---|
| `counter` (default) | Compile each route independently and run the offscreen Counter. |
| `counter-batch` | Choose `target=all`. Each host compiles all three foreign targets together in a project path containing spaces. Run the same destination checks. |
| `showcase-cpu` | Compile the [Showcase](../showcase/README.md) with Media, Vector and LiteHTML. Open a desktop window, activate a link in the native HTML preview and require CPU presentation. |
| `showcase-gpu` | Run the same interaction and require a GPU composite with new pixels. A CPU fallback fails the run. |

For a full pass, choose `host=all` and `target=all`. Run the profiles
separately on the same revision and catalog digest. The default,
CPU and GPU profiles use the following job layout.

| Host | Target | Jobs after planning |
|---|---|---|
| `linux-aarch64` | `all` (default) | Three foreign builds and one comparison on each destination |
| `macos-aarch64` | `all` | One Mac job builds three targets, then each destination runs one comparison |
| One host | A different target | One foreign build and one comparison |
| `all` | One target | Three foreign builds and one shared native control |
| `all` | `all` | Nine Linux and Windows builds, one combined Mac job, then three destination jobs |

The `macos_runner` input selects the [Apple Silicon image](https://github.com/actions/runner-images#available-images)
for every Mac route. It defaults to `macos-26`. Choose `macos-15` to
exercise the other image. Both use the same `macos-aarch64` classifier
and deployment target. Selections without a Mac route request no Mac runner.

Use the default [verified catalog digest](../../../docs/verification.md#nightly-ce-manifests)
or the ZIP SHA-256 from a trusted toolchain run containing CE 25.6.5.1.
The candidate is downloaded by digest. This lane never signs a catalog,
updates a registry tag or creates a release.

## What runs

Each build uses the host CE compiler and local linker. The
[tool setup](../../../.github/scripts/cross-tools.sh) selects the Linux
cross compiler and pinned zlib, Apple LLVM tools or Windows
[MSYS2](https://github.com/msys2/setup-msys2) packages for
[LLVM tools](https://packages.msys2.org/packages/mingw-w64-clang-x86_64-llvm-tools)
and [LLD](https://packages.msys2.org/packages/mingw-w64-clang-x86_64-lld).
Windows targets use the same pinned Microsoft import archives as the
[application plugin](../../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64).
Only the embedded executable, link result, dependency hashes and origin
record go into the handoff.

The Mac comparison and Mac-origin builds share one Apple Silicon
runner. The comparison builds a native Mac control and checks the
incoming executables. In the independent profiles each outgoing
[target step](../../../.github/actions/cross-target/action.yml) starts
its own Gradle invocation, uses `build/tools/<target>` and uploads
`build/handoff/<target>` immediately. A failed route leaves the job
red and lets the remaining targets run if shared setup succeeded.
The full matrix still covers twelve foreign routes and four controls.

In `counter-batch` a full run has three Linux or Windows builder jobs,
one Mac job and three additional destination jobs after planning.
The [build script](../../../.github/scripts/cross-compile.sh) prepares
the toolchain cache and resolves dependencies online. Then it runs
`goldberryCrossCompile e2eInputs --offline --continue` with all three
target IDs. A dry run must reuse the configuration cache.
The [shared fixture](../fixture.gradle) fingerprints the exact native
classifiers of each compiler alongside the Java and weaver dependencies.
Each upload includes just its own `build/e2e-inputs/<target>.sha256`
as `e2e-inputs.sha256`. A failed shared preflight can block the entire
batch. Use `counter` to isolate the failing toolchain.

The Showcase uses the desktop session on Windows and macOS. On Linux
it uses X11 under Xvfb and selects Mesa lavapipe for GPU checks. This
exercises Vulkan presentation in software. Verify physical GPUs on the
intended hardware as well. The GPU profile requires a usable device on
every selected destination. Choose an individual target to limit it.

For a failed compile, check the job output for the Native Image stack
trace. Download the `logs-<application>-<host>-to-<target>` artifact
within 14 days for the compiler logs.

If **Apple Silicon** has no steps, check its annotations for a runner
allocation failure. Affected destinations report missing Mac uploads
and still verify the other builds. In the failed run, rerun **Apple Silicon**
and its dependent comparisons while the incoming artifacts are available
(three days). To change images, start a new run with the other
`macos_runner` choice. GitHub can run out of capacity on either image.

The [download action](https://github.com/actions/download-artifact/blob/v8.0.2/src/download-artifact.ts#L980)
extracts a single matching artifact directly into `incoming/`, including
when other builds in the matrix failed. Multiple matches have separate
artifact directories. The verifier checks the recorded host before
assigning a flat download to a route. Missing builds still fail the job.

Each destination builds a native control, compares dependency hashes
and verifies the route, revision, catalog and executable digest. A changed
snapshot between jobs fails the comparison. Both binaries run after
relocation to paths with spaces and from a different working directory.
The [Counter](src/main/java/com/example/hello/CounterSmoke.java) checks
the OS, CPU, filesystem, selector, FFM linker, Unicode file operations,
virtual-thread loopback, model weaving, packaged CSS, offscreen rendering,
button press and Reset. Each run needs a zero exit and its target's
success marker. macOS also verifies the ad hoc signature.

For Windows builds targeting Unix, the first bind exercises the
destination's TCP provider. A failure in `NetHooks.beforeTcpBind` can
also surface during Mac analysis as a missing `KQueuePoller.poll` if
the compiler finds no path past bind. Check that the image command
includes `--initialize-at-run-time=sun.net.NetHooks`.

Download `counter-<host>-to-<target>` or `showcase-<host>-to-<target>`
to reproduce a run. Restore the
execute bit on Unix. For example, on a Linux x64 destination run

```sh
chmod +x distribution/counter
./distribution/counter --smoke linux-x64
```

On Windows use `.\distribution\counter.exe --smoke windows-x64`.
Each job summary shows the tested hashes. The `smoke-<target>`
artifacts record the native and foreign results.
A missing or invalid build fails that destination while the other
available directions still run. The smoke reports cover one runner
image per target. Preserve the original JSON files from both applications
for [catalog qualification](../../../docs/catalog-qualification.md).
Minimum and current OS checks, a minimal main and the remaining reviewed
tests are still required before signing.

## Local reproduction

From the checkout root, set `JAVA_HOME` and `GRAALVM_HOME` to the host
CE 25i6 JDK. Select [the tools and options for the target](../../../docs/snapshot/goldberry-gradle-plugin.md#build-several-targets-together).
For example, from a Linux ARM64 host with the x64 compiler and zlib run

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:jar
./gradlew -p native/cross/e2e goldberryCrossCompile e2eInputs \
    -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

Run the first command on the Linux x64 destination too, then build
and run the control with

```sh
./gradlew -p native/cross/e2e test nativeDistribution e2eInputs -Pgoldberry.targets=linux-x64
native/cross/e2e/build/native/nativeDistribution/linux-x64/counter --smoke linux-x64
```

Use `-Pgoldberry.repository=<absolute-path>` on both application builds
for a local Maven rehearsal repository. [Verification](../../../docs/verification.md#cross-compilation-qualification)
records the tested environments and remaining checks.
