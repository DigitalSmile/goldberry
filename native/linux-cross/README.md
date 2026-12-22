# Linux cross-builds

Use GraalVM Community Edition 25.6.5.1 (25i6) on the host, a cross
compiler with a matching glibc sysroot and target zlib. The build uses a
task-private host JDK. The target JDK supplies data.

| Host | Gradle target | Compiler on the host | Target loader |
|---|---|---|---|
| Linux x64 | [`linux-aarch64`](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64) | `aarch64-linux-gnu-gcc` | `/lib/ld-linux-aarch64.so.1` |
| Linux ARM64 | [`linux-x64`](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64) | `x86_64-linux-gnu-gcc` | `/lib64/ld-linux-x86-64.so.2` |
| macOS ARM64 | [`linux-aarch64`](#build-for-linux-arm64-on-apple-silicon) | Apple Clang and LLVM LLD | `/lib/ld-linux-aarch64.so.1` |
| macOS ARM64 | [`linux-x64`](#build-for-linux-x64-on-apple-silicon) | Apple Clang and LLVM LLD | `/lib64/ld-linux-x86-64.so.2` |
| Windows x64 | [`linux-x64`](#build-for-linux-on-windows-x64) | Clang and LLVM LLD | `/lib64/ld-linux-x86-64.so.2` |
| Windows x64 | [`linux-aarch64`](#build-for-linux-on-windows-x64) | Clang and LLVM LLD | `/lib/ld-linux-aarch64.so.1` |

For example, on Linux x64 run

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

Use the SHA-256 of a trusted candidate ZIP. For a signed catalog also
supply the trusted public key. Keep the whole
`build/goldberry/cross/linux-aarch64/distribution/` directory together.
Read `result.json` beside it for the executable digest and direct ELF
requirements. Run the Counter with `--smoke` on the target.

## Build for Linux on Windows x64

Use an x64 Developer PowerShell with `cl.exe` available for the Windows
Native Image launcher. Put `clang.exe`, `ld.lld.exe`, `llvm-readelf.exe`
and the Windows `tar.exe` (bsdtar) on `PATH`. The private CE compiler
uses Clang's Linux command line and LLD's ELF driver. Each target needs
its own glibc sysroot. Preflight checks the compiler's header and link
traces, the ELF loader, segment alignment and dynamic dependencies.

To prepare both sysroots from the toolkit checkout use Python 3.14 or
newer with Zstandard support, Windows `tar.exe` and `curl.exe`. Choose
new destination directories under an existing parent.

```powershell
$x64 = Join-Path $env:TEMP 'Ubuntu Linux x64'
$arm64 = Join-Path $env:TEMP 'Ubuntu Linux ARM64'
py -3.14 native/linux-cross/prepare-windows-sysroot.py x64 $x64
py -3.14 native/linux-cross/prepare-windows-sysroot.py arm64 $arm64
```

The [Windows helper](prepare-windows-sysroot.py) verifies the same
[x64](sysroot-x64.sha256) or [ARM64](sysroot-arm64.sha256) packages as
the Mac helper. It copies library and loader aliases into ordinary
files, so it works without symlink privileges. It omits the netfilter
headers that collide on case-insensitive filesystems. For offline
assembly append a directory containing the seven pinned packages.
Check a package directory with
`py -3.14 native/linux-cross/test-windows-sysroot.py x64 $cache`
or substitute `arm64`.

In the application project, set `$pin` to the trusted candidate digest
and run the following commands. To build one target, select its ID
and omit the other sysroot.

```powershell
$linux = @('-Pgoldberry.targets=linux-x64,linux-aarch64',
           "-Pgoldberry.linuxX64Sysroot=$x64", "-Pgoldberry.linuxArm64Sysroot=$arm64")
.\gradlew.bat goldberryCrossCheck @linux
.\gradlew.bat goldberryCrossCompile @linux "-Pgoldberry.crossCatalogSha256=$pin"
```

For each target copy its `distribution` to the matching Linux system.
Restore execute permission there with `chmod +x` and check the hash
against `result.json` before running the probe and Counter. Compare
results with a native Linux build on the same system.

To check compiler selection separately, compile and run
`WindowsLinuxCompiler.java` and its test from the toolkit checkout.
The test reads the Windows CE builder and rejects an altered factory.

```powershell
javac --release 25 -d build/driver native/linux-cross/WindowsLinuxCompiler.java native/linux-cross/WindowsLinuxCompilerTest.java
java -Xverify:all -cp build/driver dev.goldberry.prototype.WindowsLinuxCompilerTest "$env:GRAALVM_HOME/lib/svm/builder/svm.jar"
```

## Build for Linux ARM64 on Apple Silicon

An Apple Silicon Mac can check the C link independently of Native Image.
Use GraalVM CE 25, Apple Command Line Tools and LLVM's `ld.lld` and
`llvm-readelf` on `PATH`. The [sysroot helper](prepare-arm64-sysroot.sh)
requires Bash, `curl`, `shasum`, `bsdtar` and `zstd`. From the toolkit
checkout choose a new directory with an existing parent and run

```sh
export SYSROOT="$PWD/build/ubuntu-arm64"
mkdir -p build
native/linux-cross/prepare-arm64-sysroot.sh "$SYSROOT"
```

The helper verifies seven pinned Ubuntu 24.04 ARM64 packages before
extracting their payloads. It creates the relative `lib` link used by
glibc's linker script. No package scripts run. To use cached packages,
pass their directory as a second argument. Test the offline path with
`native/linux-cross/test-arm64-sysroot.sh "$DEB_DIRECTORY"`.

In a project using the application plugin run

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$SYSROOT"
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$SYSROOT" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The check compiles a small program that calls `puts(zlibVersion())`.
It checks included headers, linker inputs, the ARM64 ELF executable,
loader, 64 KiB segment alignment and dynamic dependencies. The probe is
never executed. `goldberryCrossPrepare` can still stage the foreign JDK
without a sysroot. Compilation repeats the check, patches only a private
Mac builder and checks the generated C against the Linux ABI. Use
embedded linkage. The resulting ELF needs Linux ARM64 for execution.
[C link](../../docs/verification.md#mac-to-linux-arm64-link-check) ·
[Java and Counter runs](../../docs/verification.md#apple-silicon-to-linux-arm64)

## Build for Linux x64 on Apple Silicon

Use the same Mac compiler and LLVM tools as for ARM64. From the toolkit
checkout, create a separate Linux x64 sysroot. The [helper](prepare-sysroot.sh)
checks the [Ubuntu 24.04 package digests](sysroot-x64.sha256), extracts
the payloads and creates relative links for both `lib` and `lib64`.
The x64 glibc linker script needs the latter for the loader.

```sh
export X64_SYSROOT="$PWD/build/ubuntu-x64"
mkdir -p build
native/linux-cross/prepare-sysroot.sh x64 "$X64_SYSROOT"
```

For offline assembly, append the directory containing the seven pinned
packages. Run `native/linux-cross/test-sysroot.sh x64 "$DEB_DIRECTORY"`
to check that cache. The helper also accepts `arm64` with its own
[package list](sysroot-arm64.sha256).

In the application project run

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT"
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The [combined build](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64-on-apple-silicon)
accepts both sysroots in one invocation. Each target gets its own
probe, compiler, ABI cache and distribution.

## Check the private Mac builder

Set `TARGET` to `linux-aarch64` or `linux-x64`. Set `JMODS` to the
corresponding Linux CE 25i6 `jmods` directory. Include `java.base`, `jdk.net`
and `jdk.sctp`. Run these commands from the toolkit checkout with
the matching Mac JDK on `PATH`.

```sh
work=$(mktemp -d)
javac --release 25 -d "$work/tools" native/cross/UnixBuilder.java \
    native/linux-cross/MacLinuxBuilder.java native/linux-cross/MacLinuxBuilderTest.java
java -cp "$work/tools" dev.goldberry.prototype.MacLinuxBuilderTest "$work/patch" "$JMODS" "$TARGET"
```

## Verify on x64

The plugin selects the x64 classifier and stages the executable in
`build/goldberry/cross/linux-x64/distribution/`. Check the report says
`linux-aarch64`, `windows-x64` or `macos-aarch64` for the host, as appropriate.
Move the distribution to a Linux x64 desktop. Run the
[runtime probe](probe/ArmProbe.java) with `--x64-control` to check
the System V x64 linker, epoll, file flags and virtual-thread sockets.
Run the offscreen and interactive checks there and compare them with a
native x64 build of the same application. Record the executable digests,
CPU, kernel and glibc version. See the [Linux](../../docs/verification.md#linux-x64-cross-build)
and [Mac](../../docs/verification.md#apple-silicon-to-linux-x64) checks.

## Verify on ARM64

Use an ARM64 Linux desktop with glibc, zlib, libstdc++ and libgcc.
The initial testing sysroot uses Ubuntu 24.04. Record the machine and
the actual binaries under test. In the extracted private test kit run

```sh
uname -m
uname -r
getconf PAGESIZE
getconf GNU_LIBC_VERSION
sha256sum -c SHA256SUMS
./check && ./counter --smoke
./counter
```

Verify the counter increases when you click **Press me** and returns
to zero on **Reset**. The command-line probe checks Linux's ARM64 FFM
linker, epoll, symlink refusal, memory-mapped atomics, a virtual-thread
loopback connection and a callback from the C library's `qsort`.
The probe and Counter in the kit run without a JDK.

## Native reference

For a comparison on an ARM64 developer machine, set `JAVA_HOME` and
`PATH` to the same CE release for Linux ARM64. From the repository root
build and run the [probe](probe/ArmProbe.java) with native tools.

```sh
mkdir -p build/arm-control/classes
javac -d build/arm-control/classes native/linux-cross/probe/ArmProbe.java
native-image -Ob --enable-native-access=ALL-UNNAMED \
    -H:ConfigurationFileDirectories="$PWD/native/linux-cross/probe" \
    -cp build/arm-control/classes -o build/arm-control/check dev.goldberry.prototype.linux.probe.ArmProbe
build/arm-control/check
```

On Linux x64 the same probe accepts `--x64-control` for a local reference.
For a native Counter, use the [standalone project](../gradle-plugin/src/test/fixtures/counter/README.md)
with `nativeRun --args=--smoke`. Compare actual results on each target
machine. [Verification](../../docs/verification.md#linux-arm64-cross-build)
records the checks and limitations of the initial builds.
