# Shared engine probe

This test runs a trusted shared engine in a fresh JDK 25 process. Each
child uses FFM to load one library, check the [private ABI](../README.md#private-worker-abi)
and call its entry point on the same platform thread. QEMU may call
`exit` itself. The library and UTF-8
arguments live until the child exits. The parent checks serial responses
and exit status without loading QEMU.

QEMU's Tiny Code Generator (TCG) emulates the guest CPU in software.
On Apple Silicon, [Hypervisor.framework (HVF)](https://developer.apple.com/documentation/hypervisor)
can run an ARM guest on the host CPU with hardware virtualization.
The [packaged check](#run-the-packaged-worker) selects just one of these.
For Linux x64 hardware virtualization, use the [managed counter](#run-the-managed-counter)
with KVM on an x64 host.

## Development checks

Run the fixture with a C compiler and Bash from the repository root.
On Linux x64 the ISO tests also need `libarchive.so.13` (`libarchive13t64`
on Ubuntu 24.04 and 26.04).

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"  # JDK 25
python3 -B -m unittest discover -s native/guest-engine/probe/macos -v
native/guest-engine/probe/run.sh
```

The fixture checks ABI and capability mismatches, bounded UTF-8 arguments,
the final null pointer, one-shot entry and both ways of exiting. A synthetic
worker tests malformed messages, disconnects, a crash, missing serial
evidence and cancellation. The application tests run a separate Java
agent with a stand-in Wrapper. They check the workspace, boot identity,
output contract, cancellation, malformed records and Wrapper failures.
These checks need no engine build.

For the PC test, install NASM and pass the [engine build](../README.md)
and the matching Reims PC firmware directory.

```sh
native/guest-engine/probe/run.sh "$build" "$reims/pc-bios"
```

The test also reads `--version` from the shared `qemu-img`, `qemu-system-x86_64`
and `qemu-system-aarch64` tools. It boots a read-only x86 floppy image with
TCG, checks the serial handshake and waits for the guest to power off via
ACPI. It starts two fresh workers, waits for both guests to announce
readiness and then checks a different echo from each. The second guest must
still respond after the first worker has exited. Each child has a 60-second
hang guard. The script removes the temporary classes, fixture and disk image.

## Optional AArch64 guest

Assemble [virt.S](virt.S) with an AArch64 assembler and extract its raw
text section. For example, with LLVM tools run the following commands.

```sh
probe=native/guest-engine/probe
llvm-mc -triple=aarch64-none-elf -filetype=obj "$probe/virt.S" -o "$build/virt.o"
llvm-objcopy -O binary -j .text "$build/virt.o" "$build/virt.bin"
"$probe/run.sh" "$build" "$reims/pc-bios" "$build/virt.bin"
```

The third argument repeats the lifecycle checks with AArch64 after x86. The
`virt` machine loads the 44-byte guest directly under TCG. It announces
readiness through the PL011 serial port, echoes a token and requests
power-off through PSCI. Success requires both the echo and a zero exit.

## Package the worker

Build the [three private libraries](../README.md) for the current host.
Assemble `virt.bin` as above. On Apple Silicon, use a native arm64 JDK
and the LLVM tools from `$(brew --prefix llvm)/bin` if needed. Use a new
output directory. The probe includes the engine libraries, test payloads,
PC firmware and a minimal Java runtime. Keep this local experiment private.

```sh
probe=native/guest-engine/probe
"$probe/package.sh" "$build" "$reims/pc-bios" "$build/virt.bin" "$work/image"
```

On Linux, keep the system libraries used by the build, including GLib,
available. On macOS the [staging script](macos/stage.py) copies the
non-system dylibs, replaces paths to the build machine with
`@loader_path` references and rechecks the resulting dependency graph.
It rejects ambiguous paths, name collisions and unsupported layouts.

On macOS the default is a local ad hoc signature. For a Developer ID
rehearsal, use a separate output directory and append
`--sign "<team or user name>"` to the command. This opts into
[jpackage signing](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html)
using the local keychain. Neither mode signs your installed JDK.
Record which signature you tested. Ad hoc testing leaves distribution
signing, notarization and validation on a clean Mac open.

## Run the packaged worker

Move the whole image out of its build directory. Run from the repository
root, substituting the path to the moved image. The verifier supplies an
empty working directory and a minimal environment without `JAVA_HOME`.
Each child starts through the same packaged launcher as its parent.

```sh
# Linux x64 or ARM64
"$probe/verify.sh" "/path/to/GoldberryProbe" tcg

# Apple Silicon
"$probe/verify.sh" "/path/to/GoldberryProbe.app" tcg
"$probe/verify.sh" "/path/to/GoldberryProbe.app" hvf
```

On the Mac, the verifier checks the signature and the actual launcher's
[hypervisor and JIT entitlements](macos/entitlements.plist). The worker
checks that the thread loading the library is the initial native thread.
For HVF, `sysctl -n kern.hv_support` must return `1`. The AArch64 profile
uses the host CPU and a userspace interrupt controller. A missing or
unusable hypervisor fails the check. There is no fallback to TCG.

Expect a version banner for each library and a successful restart and
concurrent run for `pc-tcg` and `arm-tcg` in software mode or `arm-hvf`
in hardware mode. These small guests exercise the entry point and worker
lifetime. Application builds require a provisioned image and a guest agent.

## Control one test guest

Run `GoldberryProbe session <job> <profile>` through the packaged launcher.
The supervisor relaunches the same binary as an isolated native child.
Select `pc-tcg`, `arm-tcg` or `arm-hvf`. A job ID contains 1–64 ASCII
letters, digits, underscores or hyphens. The following command inspects the
x86 library and exits before boot. Use the launcher under `Contents/MacOS`
on a Mac.

```sh
printf 'GBW/1 check 1 STOP\n' | "$app/bin/GoldberryProbe" session check pc-tcg
```

Standard input and output each carry printable ASCII records of up to 128
bytes plus LF. Each direction counts from one independently. Standard error
carries diagnostics. After the initial capability record the client can
start the selected profile. Wait for `STATE READY` before requesting a
guest shutdown. The following transcript uses arrows to show direction.

```text
← GBW/1 demo 1 CAPABILITIES 1 X86_64,TCG
→ GBW/1 demo 1 START
← GBW/1 demo 2 STATE STARTING
← GBW/1 demo 3 STATE READY
→ GBW/1 demo 2 PING
← GBW/1 demo 4 PONG READY
→ GBW/1 demo 3 STOP
← GBW/1 demo 5 STATE STOPPING
← GBW/1 demo 6 EXIT 0
```

The first number after `CAPABILITIES` identifies the C ABI. The list
describes the compiled library. The test guest signals readiness with
its serial byte. A successful run requires its shutdown echo, a clean
child exit and a successful supervisor exit. `PING` reports supervisor
state. `STOP` before `START` reports `STATE CLOSING` and exits without
entering the engine. `CANCEL` forcibly stops this worker and reports
`FAILURE CANCELLED`. An input disconnect before a stop request also
terminates the worker. A failure always fails the supervisor, even when
the child exits with zero. Treat a missing terminal record as a lost
session. The test has a 60-second hang guard. These commands have no
access to operating system images, application code or arbitrary arguments.

## Run an offline Linux application job

This private Linux x64 rehearsal boots a disposable OS with a JDK 25
agent. It builds and runs a JVM counter using the Goldberry application
plugin. The VM has two emulated CPUs, 4 GiB of RAM and no network device,
writable host mount or persistent disk. Allow space for a roughly 405 MiB
uncompressed initramfs. The fixture uses the project's Gradle Wrapper.
These fixed jobs run through the packaged probe directly. For project
task selection see the [managed counter](#run-the-managed-counter).

Use a trusted Ubuntu x64 host with a standalone JDK 25, static BusyBox,
GNU cpio, the Ubuntu glibc layout and the repository's cached Wrapper
distribution. Build the [Linux application image](#package-the-worker)
first. Supply a readable, trusted x64 kernel with initramfs, devtmpfs,
8250 console, virtio PCI and virtio console built in. Use the matching PC
boot ROMs. The example uses the Ubuntu `qemu-system-data` copies.
Run from the repository root with `JAVA_HOME`, `app` (the absolute
GoldberryProbe image path) and `kernel` set.

```sh
probe=native/guest-engine/probe
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:jar :native:weaver:jar \
    :core:jar :tooling:bom:generatePomFileForMavenPublication
mkdir -p build/guest-engine
job=$(mktemp -d "$PWD/build/guest-engine/linux.XXXXXXXX")
"$probe/linux/fixture.sh" "$job/workspace"
"$probe/linux/image.sh" "$app/lib/app/agent.jar" "$job/initramfs"
cp "$kernel" "$job/vmlinuz"
cp /usr/share/qemu/linuxboot.bin /usr/share/qemu/linuxboot_dma.bin "$job/"
(cd "$job" && env -i PATH=/usr/bin:/bin HOME="$job" LC_ALL=C.UTF-8 \
    "$app/bin/GoldberryProbe" linux-job)
cat "$job/result/report.txt"
```

Use a fresh private job directory each time. The
[fixture](linux/fixture.sh) copies only its Wrapper, build scripts, source
and required local artifacts. Keep credentials, unrelated project files
and Gradle user state out of this directory. The
[image recipe](linux/image.sh) copies the selected distribution and its
completion marker from the Wrapper cache. The agent runs as `build` and
invokes `:app:guestCheck` offline. Look in `console.log` for boot and
agent errors and `gradle.log` for the combined Wrapper output. The
30-minute guard covers boot through shutdown.

The private `GBA/3` port carries a single job. Automatic application
builds require this agent to pass the staged repository init script
to the Wrapper. Custom jobs can use a `GBA/2` agent. The two fixed
probes also accept a `GBA/1` agent. The agent echoes the
per-boot UUID and target before receiving a workspace. This correlates
the dedicated pipe with the launched instance. It provides no protection
against an untrusted kernel or agent. The console uses a separate UART.
The host sends either a fixed task or `PROJECT`, a fresh job UUID and
an absolute Gradle task path, followed by a directory tree. After the Wrapper starts,
the agent sends bounded log chunks (16 MiB total), exit status and, on
success, the result tree. An acknowledgement lets the guest power off.
Cancellation during the build requests process termination before the
supervisor discards the VM.

Each tree has a 512 MiB and 16,384-entry limit. Only stable POSIX
directories and regular files are supported. Transfer preserves the
owner execute bit, checks SHA-256 and rejects links, unsafe paths and
duplicate entries. Git and Gradle state directories are excluded.
For the JVM probe the host checks the two JARs and the smoke report, waits for clean poweroff
and atomically renames `incoming` to `result`. Discard failed jobs and
partial files. The bundled JDK, distribution and engine are for private
testing only.

## Build a native Linux counter

This private probe exercises Native Image, a downcall, an upcall and a
supporting library. Start with the [Linux JVM prerequisites](#run-an-offline-linux-application-job)
and build the same project artifacts and worker. On Ubuntu x64, add
`build-essential`, `zlib1g-dev`, GNU tar and `flock`. Set `graal` to a
trusted GraalVM Community 25.4.4.1.1 Linux x64 installation. The recipe
checks its release metadata. It assumes that the local JDK, OS packages
and Gradle distribution have already been verified.

```sh
probe=native/guest-engine/probe
cache="$PWD/build/guest-engine/linux-toolchains"
ramfs=$(JAVA_HOME="$graal" "$probe/linux/image.sh" "$app/lib/app/agent.jar" "$cache" --native)
job=$(mktemp -d "$PWD/build/guest-engine/native.XXXXXXXX")
"$probe/linux/fixture.sh" "$job/workspace" --native
ln -s "$ramfs" "$job/initramfs"
cp "$kernel" "$job/vmlinuz"
cp /usr/share/qemu/linuxboot.bin /usr/share/qemu/linuxboot_dma.bin "$job/"
(cd "$job" && env -i PATH=/usr/bin:/bin HOME="$job" LC_ALL=C.UTF-8 \
    "$app/bin/GoldberryProbe" linux-job --native)
cat "$job/result/report.txt"
"$probe/linux/check-result.sh" "$app" "$job"
```

`image.sh` prints the absolute path to a read-only initramfs in the
supplied private cache. It fingerprints the recipe, agent, JDK, Wrapper
distribution and selected system tools, libraries and headers. Leave
those files stable during preparation. A cache hit checks the image
against its saved SHA-256. A changed compiler or agent selects a new
entry. Move a damaged entry aside while idle before retrying. The
kernel and boot ROMs remain explicit, trusted inputs for each launch.

The native profile uses two emulated CPUs, 8 GiB of guest RAM and a
90-minute hang guard. Each job boots a fresh copy in RAM. To check reuse,
create another job directory, stage the fixture again and change the
Java source under its `workspace` before launch. The application edit
does not require a new image. Only the toolchain and Wrapper distribution
persist between jobs.

The [fixture tasks](linux/fixture/native.gradle) run through the project's
Wrapper. Gradle compiles the Goldberry counter, weaves the catalogue
and builds two shared libraries with GCC. `goldberryStageNativeLibraries`
stages both files and a descriptor. The JVM test supplies the staging
root explicitly. Gradle then invokes the guest JDK's `native-image`
directly and places the executable beside the same files.
`GoldberryNativeLibraries.path("counter")` resolves `libcounter.so`.
That library resolves `libsupport.so` via `$ORIGIN` and calls back into
Java. Both tests check 41. The staged executable checks 1 by default.
The agent verifies the descriptor contents and returns it with the
executable, both libraries and the report.

The [relocation check](linux/check-result.sh) boots another Linux VM
with BusyBox, the system loader, libc, zlib and the four application
files. It runs from a different directory, checks failure when only
the working directory has the descriptor and checks failure without
the supporting library. Restoring each file must restore the counter.
Keep these locally assembled Linux images private.

## Prepare a Linux x64 cloud image

This private probe uses a full Ubuntu disk. Use Ubuntu 26.04 x64 with
`libarchive.so.13`, the [packaged worker](#package-the-worker), the
[counter's Gradle artifacts](#run-an-offline-linux-application-job) and
the [native compiler prerequisites](#build-a-native-linux-counter).
Ubuntu supplies the guest kernel and bootloader. Set `app` to the absolute
path of the packaged GoldberryProbe and `graal` to the verified GraalVM
Community 25.4.4.1.1 installation. Use a private local cache.

```sh
probe=native/guest-engine/probe
cache="$PWD/build/guest-engine/cloud"
tools=$(JAVA_HOME="$graal" "$probe/linux/image.sh" "$app/lib/app/agent.jar" "$cache/tools" --cloud)
image=$("$app/bin/GoldberryProbe" linux-prepare "$cache/images" "$tools")
job=$(mktemp -d "$cache/job.XXXXXXXX")
"$probe/linux/fixture.sh" "$job/workspace"
(cd "$job" && env -i PATH=/usr/bin:/bin HOME="$job" LC_ALL=C.UTF-8 \
    "$app/bin/GoldberryProbe" linux-cloud-job "$image")
cat "$job/result/report.txt"
```

The host downloads the [20261215 Ubuntu Minimal image](https://cloud-images.ubuntu.com/minimal/releases/resolute/release-20261215/)
once. For offline preparation, place the verified
`ubuntu-26.04-minimal-cloudimg-amd64.img` in `$cache/images` first. The
worker checks the pinned SHA-256 before use. When changing the pin,
verify the dated release's `SHA256SUMS.gpg` over `SHA256SUMS` with the
Ubuntu cloud image keyring. Use a fresh cache for a new Ubuntu release.

Only supply a trusted tool archive from the [image script](linux/image.sh).
The guest installs it as root from a read-only disk. The NoCloud CD
contains the [provisioning script](linux/provision.sh). It sets up the
unprivileged build account, checks Native Image and compiles and runs
a C program against zlib. No guest network, SSH login, host mount or
application checkout is needed. Inspect `console.log` in the printed
staging directory if preparation fails.

Keep the Ubuntu file and its prepared subdirectories together. Each
application run gets a temporary writable snapshot. Repeat the commands
with a fresh job directory to reuse the disk. For the Native Image
fixture, append `--native` to both `fixture.sh` and `linux-cloud-job`.
The compiler and headers still come from the host. Use matching trusted
Ubuntu packages and keep the image private.

## Run the managed counter

For an ordinary application, follow the [Gradle guest build](../../../docs/snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest).
Gradle can prepare the image, stage the plugin and dependencies, run
tests and assemble a JVM or Native Image distribution. The fixture
below exercises a custom task with its own compiler command and reports.

Use the [prepared Ubuntu image](#prepare-a-linux-x64-cloud-image) and
the [worker archive](../README.md#verify-a-release-archive) built with
the current agent. Set `image` to the directory printed by `linux-prepare`,
`archive` to the absolute archive path and `digest` to its trusted SHA-256.
Run from the checkout with JDK 25 and the same cached Wrapper distribution
as the image.

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:jar :native:weaver:jar \
    :core:jar :tooling:bom:generatePomFileForMavenPublication
job=$(mktemp -d "$PWD/build/guest-engine/managed.XXXXXXXX")
native/guest-engine/probe/linux/fixture.sh "$job/project" --managed
(cd "$job/project" && ./gradlew --offline --configuration-cache \
    -Pgoldberry.guestEngine.archive="$archive" -Pgoldberry.guestEngine.sha256="$digest" \
    -Pgoldberry.linux.image="$image" :app:goldberryBuildLinuxX64)
```

The host schedules only the managed build. The guest runs the project's
`:app:packageCounter`. Its `:app:installCounter` task gathers the two C
libraries. The JVM test, Native Image compilation, native test and packaged
smoke check must succeed before the guest exports the distribution and
reports. The agent creates a separate job receipt after the Wrapper exits
successfully. Check the printed job directory for `gradle.log`,
`linux-elf.txt` and `result/{distribution,reports,report.txt}`. The
[ELF report](../../../docs/snapshot/goldberry-gradle-plugin.md#check-linux-library-dependencies)
should show `libcounter.so` resolving `libsupport.so` via `$ORIGIN`.
Compare the files with `readelf -dV` and `sha256sum`. A failed boot can also leave
a private `console.log`. The native job has a 90-minute hang guard.

To check relocation in a second VM, use the kernel and ROM files from
[the native probe](#build-a-native-linux-counter). Set `result` to the
printed result directory.

```sh
mkdir "$job/smoke"
cp "$kernel" "$job/smoke/vmlinuz"
cp /usr/share/qemu/linuxboot.bin /usr/share/qemu/linuxboot_dma.bin "$job/smoke/"
cp -R "$result/distribution" "$job/smoke/result"
native/guest-engine/probe/linux/check-result.sh "$app" "$job/smoke"
```

For a separate Linux x64 hardware run, check read and write access to
`/dev/kvm`. Use a fresh image cache with `linux-kvm-prepare` to exercise
installation. Add `-Pgoldberry.linux.accelerator=kvm` to the managed build
and append `--kvm` to the relocation check. The worker selects
`linux-kvm-cloud-build` and requests only `-accel kvm -cpu host`. Inspect
`gradle.log` for the launch and verify the guest reports and relocated
counter. Repeat with a fresh job to check disk reuse. Keep TCG results
separate even when the two runs use the same verified disk.

## Build the counter for Linux ARM64

Use the [managed counter](#run-the-managed-counter) on Linux x64. Build
the plugin and fixture artifacts, package the current worker and set
`app`, `archive` and `digest` as above. The worker and the agent JAR
must come from the same build. The host needs Bash, curl, GNU coreutils,
tar, dpkg-deb, zstd, flock, libarchive and JDK 25. Keep the Wrapper
distribution in the Gradle user home used to prepare the tools.

Download the [Linux AArch64 GraalVM Community archive](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.4.4.1.1/graalvm-community-jdk-25i4-25.0.4.1.1_linux-aarch64_bin.tar.gz).
Check its SHA-256 against
`e5f5e2f59643cf96765c741dc00b206f86c69c8c1bf843fe26050c871e0e2dbc`
before unpacking it. Set `armGraal` to its absolute installation path.
The builder copies this JDK without running any ARM64 programs on the
host. Keep the host's `JAVA_HOME` set to its own JDK 25.

```sh
probe=native/guest-engine/probe
cache="$PWD/build/guest-engine/ubuntu-arm64"
tools=$(JAVA_HOME="$armGraal" "$probe/linux/arm64-tools.sh" "$app/lib/app/agent.jar" "$cache")
job=$(mktemp -d "$PWD/build/guest-engine/managed-arm64.XXXXXXXX")
"$probe/linux/fixture.sh" "$job/project" --managed
(cd "$job/project" && ./gradlew --configuration-cache \
    -Pgoldberry.guestEngine.archive="$archive" -Pgoldberry.guestEngine.sha256="$digest" \
    -Pgoldberry.linuxArm64.cache="$cache" -Pgoldberry.linuxArm64.tools="$tools" \
    :app:goldberryBuildLinuxArm64)
```

The [tool builder](linux/arm64-tools.sh) verifies the pinned Ubuntu
26.04 ARM64 packages and kernel before extracting them into the private
cache. It writes the uncompressed kernel to `Image` and prints the
content-addressed tool archive path. The worker verifies the matching
[Ubuntu Minimal base](https://cloud-images.ubuntu.com/minimal/releases/resolute/release-20261215/)
and prepares the disk with NoCloud. No host packages are installed.
For offline use, keep the downloaded packages, `Image` and
`ubuntu-26.04-minimal-cloudimg-arm64.img` in that directory. Pass
`--offline` separately to the builder and Gradle.

The guest runs `:app:packageCounter` from the project's Wrapper. Check
the `linux-arm64` receipt and the `linux-elf.txt` report in the printed
job directory. To run the [relocation check](linux/check-result.sh),
copy the returned `distribution` to `$job/smoke/result` and the cached
`Image` to `$job/smoke/Image`. Supply the target's static `busybox`,
`ld-linux-aarch64.so.1`, `libc.so.6` and `libz.so.1` as regular files
in `$job/smoke/runtime`. Use verified Ubuntu ARM64 files. Run
`"$probe/linux/check-result.sh" "$app" "$job/smoke"` on the Linux x64
host. The descriptor selects the guest architecture.

## Boot Ambrosia

Run the packaged worker with a local [Ambrosia 0.1.3 release](https://github.com/steelbrain/ambrosia/releases/tag/v0.1.3).
The [stager](ambrosia.py) checks the [pinned](../sources.ini) SHA-256 of
both the ZIP and the firmware before starting the worker. The release stays
outside the app. Use Python 3 and set `app` to the moved image from above.

```sh
firmware="$work/ambrosia-0.1.3.zip"
curl --fail --location -o "$firmware" \
  https://github.com/steelbrain/ambrosia/releases/download/v0.1.3/ambrosia-0.1.3.zip
"$probe/verify.sh" "$app" tcg "$firmware"
```

On Apple Silicon, also run `"$probe/verify.sh" "$app" hvf "$firmware"`.
VMApple uses four CPUs and 8 GiB RAM. Its HVF profile uses the in-kernel
interrupt controller and needs [macOS 15 or later](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/target/arm/hvf/hvf.c#L1364).
TCG uses software emulation. The firmware must report its version, CPU count,
RAM range and test machine ID, then read the blank root disk and report
the missing partition table. The parent sends Ctrl-A x to QEMU and
checks its exit. This check uses no Apple software.

## Create a macOS VM

This private rehearsal separates writing the disk from booting it.
Before creating or running a VM, review the
[terms for your macOS release](https://www.apple.com/legal/sla/).
Apple's standard virtualization terms require an eligible Apple-branded
computer running macOS, including for testing. Use a local filesystem with
space for the IPSW, a 64 GiB sparse disk and restore checkpoints. Filesystems
without cloning may need a second copy of the allocated disk data.
Keep the VM, logs and download cache private and outside version control.

Build the [restore tool](https://github.com/steelbrain/reims-vgpu/tree/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-restore)
once with Git, Cargo and Rust 1.98.1 or newer. The helper verifies that
the upstream QEMU commit matches the shared build and uses the upstream
Cargo lock. Use a new checkout directory. A repeat build can use
`--local <previous-checkout>` and a populated Cargo cache.

```sh
python3 -B native/guest-engine/build_restore.py "$work/restore-source"
restore="$work/restore-source/crates/reims-restore/target/release/reims-restore"
private=$(mktemp -d "$HOME/GoldberryGuest.XXXXXXXX")
```

### Prepare the disks

The standalone command can run on Linux or macOS. It warns before
creating an image. Use a new VM directory and a trusted local
UniversalMac IPSW for macOS 14 or later. A local IPSW is an installer.
A prebuilt VM already contains disks and an identity.

```sh
python3 -B "$probe/macos/restore.py" "$restore" "$private/vm" \
  --ipsw "/path/to/UniversalMac_Restore.ipsw"
```

To download the current IPSW from Apple, replace the last line with
`--download "$private/ipsw"`. In both cases the
[restore process](https://github.com/steelbrain/reims-vgpu/blob/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-restore/docs/design.md)
contacts Apple for personalized tickets and, for encrypted images, keys.
The command checks the resulting files and stops before launching a VM.
The Data volume and first boot remain pending.

In an application that registers `macosArm64()`, check the prebuilt
directory with the [Gradle doctor](../../../docs/snapshot/goldberry-gradle-plugin.md#check-a-prebuilt-macos-image).
This only checks the four runtime files. The first boot also needs the
original auxiliary image and restore checkpoints.

```sh
./gradlew goldberryDoctor --targets=macos-arm64 -Pgoldberry.macos.image="$private/vm"
```

### Boot a prepared VM

Use the packaged worker, matching native restore tool and
[firmware](#boot-ambrosia) under the applicable authorization for the host
and guest. First boot writes to the disks and consumes recovery checkpoints.
Keep the entire prepared directory together, including the three
`*.pre-eacs` backups. To preserve the original, make an independent private
copy with sparse files or filesystem clones and compare file checksums.
Hard links to either writable disk are rejected.

Choose one accelerator. Use HVF on an eligible Apple Silicon Mac with
macOS 15 or later to test the signed launcher and hardware virtualization.
For a software-emulation test, select TCG explicitly. Neither path falls
back to the other.

```sh
"$probe/verify.sh" "$app" hvf "$firmware" --first-boot "$restore" "$private/hvf-copy"

# Separate software-emulation test on a fresh copy
"$probe/verify.sh" "$app" tcg "$firmware" --first-boot "$restore" "$private/tcg-copy"
```

Both commands skip acquisition and personalization. Only a VM waiting for
first boot can enter this step. The combined restore and boot command
requires HVF and a fresh destination.

```sh
"$probe/verify.sh" "$app" hvf "$firmware" --restore "$restore" "$private/new-vm" \
  --download "$private/ipsw"
```

Each path checks the selected accelerator on blank media before opening
prepared disks. On macOS the signature and entitlement checks apply to
both modes. The combined command also accepts `--ipsw <file>`.

The restore creates the disk, auxiliary storage, machine identity and
Ambrosia configuration together. The worker uses the saved ECID, the
machine's numeric identifier. It attaches the same writable disks for
firmware and macOS. The first boot creates the Data volume and resets.
The hang guard allows 15 minutes for HVF or 60 minutes for TCG per boot.
On TCG the worker checks the stream of ARM power-management calls for a
guest reset. A power-off also returns a zero exit code. The worker drops
the register values and forwards other engine diagnostics.
The coordinator calls `finish-eacs` to validate the disk and complete
the restore. It runs another boot only when the pinned tool advances a
first-boot counter and prepares the disk for that boot.

Check for `first-boot-complete` in the directory you booted. It records
the restore revision and accelerator. Failures leave the VM for inspection.
After a timeout, make another copy from the unbooted original. A partial
Data volume can exist before the guest completes migration.
Keep [hardware results](../../../docs/verification.md#ambrosia-firmware-and-macos-restore)
separate from the firmware and fixture checks.

### Observe the next boot

Use an idle, finalized VM and a new private output directory outside it.
Allow space for another sparse copy. The observer locks the original
identity, copies the disks and configuration and compares every byte.
It starts only the disposable copy with networking disabled.

```sh
"$probe/verify.sh" "$app" tcg "$firmware" --second-boot "$private/tcg-copy" "$private/observation"
```

Choose `hvf` for a separate signed Apple Silicon test. The sample delay
defaults to 600 seconds under TCG and 90 under HVF. Append `--seconds N`
to sample after 1–3,600 seconds. The worker quits after a single capture.
The observer removes its temporary disks. Keep `frame.ppm`, `serial.log`
and `engine.log` private. The serial log contains the machine identity.

The observer checks the pinned Ambrosia 0.1.3 handoff and its exact
640 × 1136 fallback framebuffer layout on the 8 GiB VMApple profile.
It refuses other layouts. Inspect the frame before drawing conclusions.
A boot progress bar establishes no graphical login or Setup Assistant
readiness. Account creation and agent provisioning are separate checks.
