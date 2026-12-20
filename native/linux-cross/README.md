# Linux cross-builds

Use GraalVM Community Edition 25.6.5.1 (25i6) on the host, a GNU cross
compiler with a matching glibc sysroot and target zlib. The build uses a
task-private host JDK. The target JDK supplies data. Select one direction.

| Host | Gradle target | Compiler on the host | Target loader |
|---|---|---|---|
| Linux x64 | [`linux-aarch64`](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64) | `aarch64-linux-gnu-gcc` | `/lib/ld-linux-aarch64.so.1` |
| Linux ARM64 | [`linux-x64`](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64) | `x86_64-linux-gnu-gcc` | `/lib64/ld-linux-x86-64.so.2` |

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

## Verify on x64

On an ARM64 builder use `-Pgoldberry.targets=linux-x64` in both commands.
The plugin selects the x64 classifier and stages the executable in
`build/goldberry/cross/linux-x64/distribution/`. Check the report says
`linux-aarch64` for the host. Move the distribution to a Linux x64 desktop.
Run the offscreen and interactive checks there and compare them with a
native x64 build of the same application. Record the executable digests,
CPU, kernel and glibc version. See the [reverse checks](../../docs/verification.md#linux-x64-cross-build).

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
