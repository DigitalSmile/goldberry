# Shared QEMU guest engine

This maintainer experiment builds private QEMU system and image libraries
for the [isolated JDK 25 probe](probe/README.md). The
[Linux job](probe/README.md#run-an-offline-linux-application-job) uses
a Java agent inside a disposable VM to build a small application. The
[native counter](probe/README.md#build-a-native-linux-counter) uses an
offline GraalVM and GCC image and a second minimal VM for relocation.
The [NoCloud recipe](probe/README.md#prepare-a-linux-x64-cloud-image)
installs the same tools on a pinned Ubuntu base for disposable disk boots.

## Who runs the engine

Application developers can currently [check a guest plan](../gradle-plugin/README.md#check-a-guest-plan)
with `goldberryDoctor`. The explicit `goldberryResolveGuestEngine` task
can install a [verified worker archive](#verify-a-release-archive).
On Linux x64, [`goldberryBuildLinuxX64`](../../docs/snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest)
uses a verified worker and a reusable Ubuntu disk to run the project's
build and tests offline. It depends on `goldberryPrepareLinuxX64`, which
can provision the image or select an existing one.
The Linux x64 build enables KVM for the x86 engine alongside TCG.
The [managed counter](probe/README.md#run-the-managed-counter) describes
how to test each backend with the same x64 disk format.
On the same host, [`goldberryBuildLinuxArm64`](probe/README.md#build-the-counter-for-linux-arm64)
uses the AArch64 engine, a separate kernel and disk, and an application
task with an explicit offline workspace.
Ordinary host tasks and the installed desktop application run independently
of the engine.

The [planned workflow](../../docs/gradle-plugin-building-plan.md#5-gradle-task-model-and-execution-lifecycle)
also covers other guest targets.
The worker loads the shared engine
with Java FFM. A separate agent in the guest runs the project's Wrapper
and returns the application and reports. Only the developer doing the
build needs the runtime and image cache. A desktop user receives the
application and its runtime dependencies.

Maintainers use Python to prepare pinned source trees, build the restore
tool, stage the Mac worker and exercise firmware and restore checks.
QEMU itself uses Python and Meson during compilation. Keep these scripts
in the toolchain build. Implement job execution and any provisioning steps
that ship to application developers in the packaged runtime. The Linux
job needs no Python interpreter on either side of the job channel.

## Verify a release archive

The [engine workflow](../../.github/workflows/guest-engine-release.yml) has
its own [version and ABI](release/engine.properties). It stages a draft
for the matching `guest-engine-*` tag. See the
[release runbook](../../docs/releasing.md#guest-engine-releases) for
the three hosts, review steps and adoption in the Gradle plugin.

Use a [prepared source tree](#prepare-the-source-and-output-directories)
and the [packaged worker](probe/README.md#package-the-worker) built from
that tree. Set `app` to the worker directory including `.app` on macOS.
Run from the repository root.

```sh
out=$(mktemp -d)
REIMS_SOURCE="$reims" native/guest-engine/release/package.sh "$app" "$out"
archive=$(find "$out" -name 'goldberry-engine-*.tar.gz')
digest=$(shasum -a 256 "$archive" | cut -d' ' -f1)
```

The packager includes notices and metadata and tests the relocated worker
with TCG. On Linux, `linux-libraries.txt` records shared library requirements.
The Mac worker needs a separate signing and hardware check.

In a consumer using the matching development plugin, use the paths and
digest from the trusted local build above. For a downloaded archive use
the independently verified release digest.

```sh
./gradlew --offline --configuration-cache goldberryResolveGuestEngine \
    -Pgoldberry.guestEngine.archive="$archive" \
    -Pgoldberry.guestEngine.sha256="$digest"
```

Repeat the command to check reuse. The task prints the verified launcher.
The first public release still needs [qualification](../../docs/verification.md#guest-engine-releases).

## Source and patch selection

[The lock](sources.ini) pins [Reims 11.1.90](https://github.com/steelbrain/qemu-reims-vgpu/tree/6770eb3195623444f7624ec2c86f2d998f54af14)
as the build input. [UTM 10.0.12](https://github.com/utmapp/qemu/tree/8ab298bc52158e52bbaf91b7f91b75d46d7384c9)
is the reference for the [local Meson port](shared-engine.patch).
The versions have different build graphs. The port reuses Reims's system
objects, target stubs, entry points and dependencies. The ordinary
executables keep their original link rules.

| UTM change | Goldberry choice |
|---|---|
| [Shared system library](https://github.com/utmapp/qemu/commit/e034ab0b4dd9ba3a5a70d9910ad5b863ef256616) | Build a position-independent library per system target with an explicit Ninja request. Include `system/main.c` so Reims owns startup, lock transfer, the event loop and shutdown. |
| [Disable plugins](https://github.com/utmapp/qemu/commit/3428101c02857456a68a59c93d195e4d89f1e845) | Disable plugins and modules. Restrict exports to the private worker ABI. |
| [Shared qemu-img](https://github.com/utmapp/qemu/commit/cc24c9b7cbeae33b651e17819e447b9280119b19) | Build the image tool separately. Run each invocation in its own worker. |
| [Move RCU thread registration](https://github.com/utmapp/qemu/commit/fc43b65e0613ea629b64571db63fc17975fa173e) | Keep Reims's constructor registration. The same platform thread loads the library and invokes `main`. Verify the constructor thread on Darwin during qualification. |

The process is the lifetime boundary. Keep the library loaded until the
worker exits. Never re-enter `main` or load a second engine into the same
worker. This entry point is private to the probe. The
[Ambrosia check](probe/README.md#boot-ambrosia) runs on empty media.
The [restore rehearsal](probe/README.md#create-a-macos-vm) can prepare
disks on Linux or macOS. Use a separate writable copy for each
[first-boot test](probe/README.md#boot-a-prepared-vm). The engine builds
with compiler optimization enabled for software emulation. Hardware
qualification needs a signed launcher on Apple Silicon.

## Private worker ABI

The [patch](shared-engine.patch) supplies `goldberry-engine.h`. Each library
exports three functions. Only a disposable worker loads the library. The
[JDK 25 binding](probe/src/main/java/dev/goldberry/guest/probe/ffm/SharedEngine.java)
checks the version and requested features before entering QEMU.

| Function | Contract |
|---|---|
| `uint32_t gb_engine_abi_version(void)` | Require exactly 1 before using the other calls. |
| `uint32_t gb_engine_capabilities(void)` | Bit mask with image tool (1), x86_64 (2), AArch64 (4), TCG (8), HVF (16) and VMApple (32). Exactly one of the first three bits identifies the tool. |
| `int32_t gb_engine_run(int32_t argc, char **argv)` | Enter the private Reims `main` once. Block until it returns or terminates the process. Invalid input returns −1 and a repeated call returns −2. |

Capabilities come from the selected target and device headers. An HVF bit
reports compiled support. Run a signed boot probe to check the machine and
entitlements. Discard the worker on a failed bind or any return from
`gb_engine_run`, including an argument error.

Use the same platform thread for binding, inspection and execution. Keep
the initial thread on macOS. The worker owns a writable vector of 1–256
NUL-terminated UTF-8 strings, including the library name in `argv[0]`.
Together they may occupy at most 65,536 bytes including terminators.
`argv[argc]` must be null. The global arena retains these allocations
until process exit. The adapter exposes no callbacks or owned allocations
to release. Output and termination travel through the worker process.

The Python suite compiles the patched adapter with a stand-in entry point
and checks the byte and count limits, UTF-8 validation and re-entry. The
Java probe checks the other direction with a small native fixture.

## Prepare the source and output directories

Run from the repository root with Git, Bash, a C toolchain, pkg-config,
GLib, zlib and Nettle (3.7.3 or newer) development files, Ninja and Python with venv, pip,
setuptools and wheel. QEMU carries Meson and its Python support wheels.
The full probe also needs JDK 25 and NASM.
VMApple checks its AES ciphers at machine startup. The build selects
Nettle explicitly and checks the generated host and AArch64 device headers.

```sh
python3 -B -m unittest discover -s native/guest-engine -v
work=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-engine.XXXXXXXX")
reims="$work/reims"
build="$work/build"
python3 -B native/guest-engine/prepare.py "$reims"
```

Source preparation fetches the exact Reims commit, applies the patch to
a new checkout and compares the resulting Git tree with the lock. It
then reads the pinned `dtc` and `keycodemapdb` commits from that tree's
Meson wraps. To repeat offline, use
`python3 -B native/guest-engine/prepare.py --local "$reims" "$work/copy"`
with a complete checkout and both subproject repositories. Local edits
are ignored. A pre-existing destination is refused.

[The build script](build.sh) runs
`python3 -B native/guest-engine/prepare.py --check "$reims"` before
configuring offline. It verifies the staged port, the two subproject
revisions and local changes. Choose an empty build directory outside the
source tree or reuse a previous build of that checkout. QEMU rejects
whitespace and colons in these paths. Set `JOBS` to change the default
of four Ninja jobs.

## Build on Linux

Use an x64 or arm64 shell. Both system targets support TCG. Only the
x86 engine built on Linux x64 also includes KVM. HVF and the Reims
virtual GPU are disabled. The script checks the target headers and the
complete export list of each shared object.

```sh
native/guest-engine/build.sh "$reims" "$build"
native/guest-engine/probe/run.sh "$build" "$reims/pc-bios"
```

The probe checks all three versions and boots the x86 guest. To boot
the [AArch64 guest](probe/README.md#optional-aarch64-guest) as well,
supply its assembled image as the third argument.

## Build on Apple Silicon

Use a native arm64 shell, Xcode command line tools with the macOS SDK,
and arm64 dependencies. Use the same prepared inputs as on Linux.

```sh
native/guest-engine/build.sh "$reims" "$build"
```

The script requires TCG for both targets and HVF for AArch64 only. It
checks the generated target headers, the arm64 slice of each dylib, its
three adapter exports and the AArch64 engine's link to
`Hypervisor.framework`. Review the printed `otool -L` output before
packaging. Check GLib and its transitive dependencies for references to
the build machine. The linker reserves space to rewrite install names in
staged copies. The script leaves the libraries in the build directory.

Use the [worker probe](probe/README.md) for execution. The
[Reims entry point](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/system/main.c)
keeps the Core Foundation run loop on the initial thread and hands the
emulator loop to a separate thread. Check that
[`rcu_init`](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/util/rcu.c#L488)
runs on the same thread as the entry point. Exercise the signed worker
with the [Hypervisor entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.hypervisor)
for HVF and [JIT entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.allow-jit)
for executable memory under the hardened runtime. A successful link alone
leaves these runtime checks open.

## Rebase the port

1. Match the restore checkout's `vendor/qemu` gitlink to the new Reims
   revision. Review its [firmware pins](https://github.com/steelbrain/reims-vgpu/blob/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-ctl/src/ambrosia.rs),
   restore outputs, first-boot transitions and serial assertions.
   Inspect the new Reims and UTM commits, including the dependency lists,
   PIC flags, plugin settings, RCU registration and thread handoff. Record
   full commit IDs in the lock and check each UTM reference with
   `git merge-base --is-ancestor <change> <utm-revision>` in the donor clone.
2. Reapply the port in a disposable Reims checkout. Review the staged
   changes with `git diff --cached --check` and `git diff --cached`.
   Regenerate the patch with `git diff --cached --full-index`, preserving
   its attribution, and update `port.tree` from `git write-tree`.
3. Repeat preparation in a fresh directory. Build both engines and the
   image tool, check exports, and rerun the process and boot probes.
   Record the tested host and outstanding platforms in
   [verification](../../docs/verification.md).

The patch header records its license and attribution. See the
[QEMU license and firmware notes](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/LICENSE)
in the pinned source. Review the [distribution inputs](../../docs/releasing.md#guest-engine-releases)
before publishing a draft.
