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

### WALA compiler

#### Automatic FFM downcalls

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [Delivery checklist](compiler-plan.md#compiler-and-libraries) ·
[Supported calls](../compiler/README.md#foreign-downcalls) ·
[ADR-0903](snapshot/adr/0903-foreign-calls-keep-their-java-signature-and-library-lifetime.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and [local source archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 76 tests passed with LLVM. Without LLVM, 50 passed and 26 emission
tests skipped. Build, Javadoc, native linking, Markdown, licence and
whitespace checks passed. Lottie
scaling and QR multiplication each matched 65,536 HotSpot results.
Linux x64 class-file and JAR objects matched their directory builds
byte for byte. The [compiler tests](../compiler/src/test/java/dev/goldberry/compiler/wala/ForeignCallsTest.java)
checked the generated holder index and descriptor coverage, optional
fallback, live roots and a C function with int, long, float and double
parameters. Thirteen invalid cases failed before output creation,
including incompatible carriers, incomplete layouts, unsupported options,
unknown symbol names, hidden side effects, expired arenas and segment
reads. Segment access is rejected as unsupported. These cases do not
establish general bounds and alignment checks.

**Hardware.** Compiled [ForeignCalls](../compiler/src/test/java/dev/goldberry/compiler/runtime/ForeignCalls.java)
with the original `ShimCalls` and `Downcalls` classes. Emitted `run(II)I`
with the default link path and with `--runtime-lookup`, then
`confined(II)I` with `--runtime-lookup`. The [link suite](../compiler/runtime/test/link.sh)
reproduces the three paths using local C fixtures. For the
[six target builds](#native-runtime-kernel), linked a C17 caller against
the target libraries for direct calls. Linked the [runtime driver](../compiler/runtime/test/foreign_calls_test.c)
to the other objects using the runtime's CMake link settings. Ran locally
and over SSH without emulation.

The C and JDK 25 FFM oracles and all three generated forms agreed.
The columns give the ABI version, layout count and libpng version number.

| Hardware | Target | Libraries | ABI | Layouts | PNG |
|---|---|---|---:|---:|---:|
| Local Linux x64 | GNU | Goldberry and libpng | 30 | 968 | 10657 |
| Linux ARM64 over SSH | GNU | Goldberry and libpng | 30 | 968 | 10643 |
| macOS ARM64 over SSH | Apple | Goldberry and libpng | 30 | 968 | 10658 |
| Windows x64 over SSH | MinGW | Goldberry and libpng | 30 | 968 | 10639 |
| Local Linux x64 | musl | Test libraries | 71 | 3 | 50123 |
| Linux ARM64 over SSH | musl | Test libraries | 71 | 3 | 50123 |

The two dynamic musl executables used libc-independent shared fixtures.
The matching GNU-hosted JDK on each CPU opened the same files. Production
musl libraries remain unverified.

`nm -u`, `objdump` and `otool` showed five imports and three direct call
destinations. The two extra imports come from the other holders constructed
by `ShimCalls.bind`. Omitting libpng failed every direct link on
`png_access_version_number`. Runtime objects used indirect calls on x64
and ARM64 and imported no target libraries or JDK services.

Each runtime form ran six calls across two workers in each of two
applications. Global mode resolved five symbols per application. Confined
mode closed the arena after each call and resolved 30 per application.
Substituting the wrong library returned status 12 on all targets, kept
the result unchanged and left no confined scope open.
[Loader tests](../compiler/runtime/test/libraries_test.c) covered missing
libraries, cached misses, thread ownership, stale tokens and reload.
Address, leak and undefined-behavior sanitizer checks passed on Linux x64.
On musl, closing invalidates addresses but the loader retains the native globals.

#### Floating-point values

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [N09–N15](compiler-plan.md#compiler-and-libraries) ·
[Supported operations](../compiler/README.md#floating-point-values) ·
[ADR-0902](snapshot/adr/0902-java-controls-the-floating-point-environment.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and local [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 71 compiler tests passed with LLVM. Without LLVM, 47 passed and
24 emission tests skipped. Build, Javadoc, native linking, Markdown, licence
and whitespace checks passed. [Lottie scaling](#production-kernel-baseline) and QR multiplication
each matched all 65,536 HotSpot results. The standalone class file and
managed JAR each matched the corresponding directory build byte for byte
on Linux x64.

[Literal tests](../compiler/src/test/java/dev/goldberry/compiler/wala/FloatingLiteralsTest.java)
compared 12 words from raw class-file constants with a HotSpot hidden
class. WALA originally merged distinct NaNs in one method. Isolating
the payloads in analysis-only methods retained both signs and payloads,
including negative zero and static field constants.

**Hardware.** Used `WalaLlvm.emit` to produce two objects for each
[native target](#native-runtime-kernel). The [standalone test](../compiler/src/test/java/dev/goldberry/compiler/wala/FloatingPointTest.java)
covered 34 inputs and 40 operations, reading two words per result.
A temporary C17 driver linked with `zig cc -target <target> -std=c17 -O2
direct.c kernel.o -lm` compared the 2,720 HotSpot words with every result
under nearest, upward, downward and toward-zero rounding. It checked the
return status, result slot, caller rounding mode and exception flags
after each call.

Rebuilt the C runtime using `-DKERNEL_OBJECT` with
[FloatingValues.run](../compiler/src/test/java/dev/goldberry/compiler/runtime/FloatingValues.java).
Built and ran `runtime_test`, `throwable_test` and the
[floating worker test](../compiler/runtime/test/floating_values_test.c).
Two successive workers shared one 16 KiB application heap. The caller's
upward rounding survived normal return and an integer division failure
that returned status 2 with the result untouched. Separate multiplication and addition rounded
differently from explicit `fma` at both precisions.

| Hardware | Targets | Direct calls per target | Worker calls per target | Runtime and throwable |
|---|---|---|---|---|
| Local Linux x64 | GNU, musl | 10,880 passed | 9 passed | Passed |
| Linux ARM64 over SSH | GNU, musl | 10,880 passed | 9 passed | Passed |
| macOS ARM64 over SSH | Apple | 10,880 passed | 9 passed | Passed |
| Windows x64 over SSH | MinGW | 10,880 passed | 9 passed | Passed |

Used SCP and SSH for remote execution. No emulation was used. The first
Windows run returned NaN for `StrictMath.fma(d, d, -1.0)` with
`d = Double.longBitsToDouble(1L << 32)`. The final object imported
`__imp_fma` and `__imp_fmaf` directly from the Universal CRT and passed
with the ordinary link command. Linux x64 used `fma` and `fmaf`. ARM64
used fused instructions. All six objects referenced `fmod` and `fmodf`.
Imports checked with `nm -u`, `readelf -d`, `otool -L` and `objdump -p`
contained no JDK libraries. Floating arrays remain open.
[Scalar downcalls](#automatic-ffm-downcalls) followed.

#### Compiler memory management

[Allocation and GC plan](compiler-gc-plan.md) · [Runtime checklist](compiler-plan.md#runtime)

2027-01-01, Linux x64, working tree based on `70d89f31a`, Temurin 25
and a private Gradle cache. The plan passed the Markdown and whitespace
checks below. Local links and heading anchors were checked separately.

```sh
./gradlew --offline --no-daemon --max-workers=2 -Pgoldberry.skipNative=true :checkMarkdown
git diff --check
```

The change only adds planning documents and links. Compiler tests,
native runs and benchmarks were skipped.

The [native runtime tests](#native-runtime-kernel) and [root lifetime checks](#managed-reference-lifetimes)
cover the current collector. Record baseline workloads and budgets here,
then compare each prototype with the baseline. Keep application benchmarks,
forced collections, thread and callback stress, and the six hardware runs
open until the [production checks](compiler-gc-plan.md#3-qualify-for-production) pass.

#### Narrow primitive values

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [N08](compiler-plan.md#compiler-and-libraries) ·
[Supported types](../compiler/README.md#narrow-primitive-values) ·
[ADR-0901](snapshot/adr/0901-narrow-values-use-int-operands.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and local [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 66 compiler tests passed with LLVM. Without LLVM, 45 passed and
21 emission tests skipped. Build, Javadoc, the native link suite, Markdown,
licence and whitespace checks passed. [QR multiplication](#qr-and-managed-arrays)
and [Lottie scaling](#production-kernel-baseline)
each matched 65,536 HotSpot results. On Linux x64, the raw class file
and the managed fixture JAR each produced an object identical to the
corresponding directory build.

[NarrowEmissionTest](../compiler/src/test/java/dev/goldberry/compiler/wala/NarrowEmissionTest.java)
generated bytecode without javac's conversions. HotSpot and native code
both passed 2 unchanged to a boolean parameter and read back 0 from a
boolean array store of 2. A byte parameter received 255 and a byte
return produced −1. The test also covered short and char extension,
class initializers and integral `ConstantValue` attributes.

**Hardware.** Used `WalaLlvm.emit` for both fixtures on all
[six targets](#native-runtime-kernel). A temporary C17 driver linked
with `zig cc -target` compared 20 operations on 22 integers including
both int limits, 2, 3 and values crossing byte and 16-bit boundaries.
Each call had to return zero and replace the complement of the expected
HotSpot result. The direct objects imported only `___chkstk_ms` on
Windows and nothing on the other targets.

Rebuilt the runtime with `-DKERNEL_OBJECT` set to the object for
[NarrowValues.run](../compiler/src/test/java/dev/goldberry/compiler/runtime/NarrowValues.java).
Built and ran `runtime_test`, `throwable_test` and
[`narrow_values_test`](../compiler/runtime/test/narrow_values_test.c).
Used SCP and SSH for remote executions. No emulation was used.

| Hardware | Targets | Direct cases per target | Worker calls per target | Runtime and throwable |
|---|---|---|---|---|
| Local Linux x64 | GNU, musl | 440 passed | 17 passed | Passed |
| Linux ARM64 over SSH | GNU, musl | 440 passed | 17 passed | Passed |
| macOS ARM64 over SSH | Apple | 440 passed | 17 passed | Passed |
| Windows x64 over SSH | MinGW | 440 passed | 17 passed | Passed |

Each worker fixture used two successive workers in one 16 KiB application,
collecting before every call. Checks covered static and throwable fields,
overloaded helpers, array mirrors, shallow clones, successful copies and
incompatible primitive kinds. Linking the same object against the
`fe73cf21c` runtime on each target failed on the missing
`gb_rt_alloc_narrow_array` symbol. Executable imports inspected with
`readelf -d`, `otool -L` and `objdump -p` contained no JDK libraries.
[Floating-point checks](#floating-point-values) followed. The remaining
array kinds are open.

#### Class mirrors

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [Delivery checklist](compiler-plan.md#delivery-checklist) ·
[Supported queries](../compiler/README.md#class-mirrors) ·
[ADR-0900](snapshot/adr/0900-class-mirrors-belong-to-the-compiled-module.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and local [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 64 compiler tests passed with LLVM. Without it 44 passed and 20
emission tests skipped. The build, Javadoc, native link suite, Markdown,
licence and whitespace checks passed.
[Lottie scaling](#production-kernel-baseline) and QR multiplication
each matched HotSpot for 65,536 input pairs. On Linux x64 the standalone
literal probe from a class file and the managed fixture from a JAR
matched their respective directory builds byte for byte. The literal
probe linked with `cc -shared -nostdlib -Wl,-z,defs` and had no imports.

[Emission tests](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java)
kept a referenced class's unsupported initializer out of the literal-only
graph. An unresolved array element and a mirror stored in a traced
throwable field both failed before output creation. [Root tests](../compiler/src/test/java/dev/goldberry/compiler/wala/LiveReferencesTest.java)
excluded mirrors, modules and loaders across allocation and branch joins.

**Hardware.** Emitted [ClassMirrors.run](../compiler/src/test/java/dev/goldberry/compiler/runtime/ClassMirrors.java)
for each [native target](#native-runtime-kernel) with `WalaLlvm.emit`.
Configured each CMake build with `-DKERNEL_OBJECT=<target>/kernel.o`,
then ran `cmake --build <build> --target runtime_test throwable_test class_mirrors_test`.
Ran all three executables locally or copied them with SCP and executed
them over SSH. No emulation was used.

| Hardware | Targets | Mirror calls per target | Runtime and throwable tests |
|---|---|---|---|
| Local Linux x64 | GNU, musl | 18 passed | Passed |
| Linux ARM64 over SSH | GNU, musl | 18 passed | Passed |
| macOS ARM64 over SSH | Apple | 18 passed | Passed |
| Windows x64 over SSH | MinGW | 18 passed | Passed |

The [worker driver](../compiler/runtime/test/class_mirrors_test.c) repeated
the [nine HotSpot cases](../compiler/src/test/java/dev/goldberry/compiler/runtime/ClassMirrorsTest.java)
in two isolated 16 KiB applications. Each saved a mirror on one worker,
queried it on the next and collected before every call. Covered delayed
initialization, all primitives and `void`, nested array literals, widened
arrays, throwable and stack element types, class and string receivers,
names, loader and module identity, interface and array assignability
and caught null failures. Executable imports checked with `readelf -d`,
`otool -L` and `objdump -p` contained no JDK libraries. [Dynamic class
loading and general reflection](compiler-plan.md#compiler-and-libraries)
remain open.

#### Runtime ABI guard

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [ABI and migration](../compiler/runtime/README.md#runtime-abi) ·
[ADR-0894](snapshot/adr/0894-link-native-services-through-a-small-c-abi.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and local [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 58 compiler tests passed without skips. The native link suite, build,
Javadoc, Markdown, licence and whitespace checks passed. QR multiplication
and [Lottie scaling](#production-kernel-baseline) each matched HotSpot on
65,536 input pairs. Older entries below retain the service names used
when those experiments ran.

**Mismatch checks.** On Linux the [link test](../compiler/runtime/test/link.sh)
changed just the managed object's required guard to `gb_rt_require_abi_2`
with `objcopy --redefine-sym`. The same provider then failed to link on
that symbol. A separate host compiled with a temporary header expecting
ABI 2 exited with status 1, empty stdout and `Expected runtime ABI 2, found 1`
before starting a worker.

Rebuilt the C17 library and layout checks for all six targets with the
[cross-build settings](#native-runtime-kernel). For each target, linked
the CLI and `KeepAlive.run` with the correct archive. Recompiled `heap.c`
with `-Dgb_rt_require_abi_1=gb_rt_require_abi_2`, replaced that member in
a copy of the archive with `zig ar r` and repeated the link. Every linker
reported the missing ABI 1 guard. The [heap test](../compiler/runtime/test/keep_alive_test.c)
also passed a heap with the wrong version to the generated entry. It
returned a negative status without allocating, writing the result or
clearing the previous failure.

| Hardware | Targets | Matched provider | Incompatible provider | Heap, runtime, throwable and array tests |
|---|---|---|---|---|
| Local Linux x64 | GNU, musl | Linked | Rejected | Passed |
| Linux ARM64 over SSH | GNU, musl | Linked | Rejected | Passed |
| macOS ARM64 over SSH | Apple | Linked | Rejected | Passed |
| Windows x64 over SSH | MinGW | Linked | Rejected | Passed |

All targets returned 14 for `gb_run 1 7`. The standalone copy had no
runtime imports and passed the [126 direct cases](#array-copy-and-clone)
per target. No emulation was used.

#### Direct FFM probe

2027-01-01, Linux x64 GNU, JDK 25 and LLVM 21. A temporary Java harness
called [ShimCalls](../native/libgoldberry/src/main/java/dev/goldberry/natives/calls/ShimCalls.java)
and used `Linker.nativeLinker()` with `FunctionDescriptor.of(JAVA_INT)`
for libpng. It separately declared each external symbol as `i32 ()`
using [Llvm](../compiler/src/main/java/dev/goldberry/compiler/llvm/ir/Llvm.java)
and emitted a wrapper returning the direct call result.

Linked a C17 driver with `cc -std=c17 check.c probe.o -L"$lib" -Wl,-rpath,"$lib"
-lgoldberry -lpng16 -o direct`, using the installed Linux x64 build of
`libgoldberry`. The executable and Java FFM produced identical output.

| Symbol | FFM and direct result |
|---|---:|
| `goldberry_abi_version` | 30 |
| `goldberry_layout_count` | 968 |
| `png_access_version_number` | 10657 |

`nm -u probe.o` listed those three symbols. `readelf -d direct` showed
only libgoldberry, libpng and libc as direct dependencies. This probe
supplied symbols and signatures by hand. [Automatic FFM downcalls](#automatic-ffm-downcalls)
now cover Java bytecode, library lifetimes and the six hardware targets.

#### Array copy and clone

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [Delivery checklist](compiler-plan.md#delivery-checklist) ·
[Supported arrays](../compiler/README.md#copying-and-cloning-arrays) ·
[ADR-0899](snapshot/adr/0899-arrays-retain-their-component-type.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel)
and the local [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc :core:classes
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew "${opts[@]}" :checkMarkdown :checkLicenses
git diff --check
```

All 58 compiler tests passed with LLVM. Without it, 41 passed and 17
emission tests skipped. Build, Javadoc, Markdown, licence, whitespace and
native link checks passed. [Lottie scaling](#production-kernel-baseline)
and QR multiplication each matched HotSpot on all 65,536 input pairs.
On Linux x64 the direct class file and managed fixture JAR produced
objects identical to their directory builds. The direct object also
linked with `cc -shared -nostdlib -Wl,-z,defs`. Recompiled the C runtime,
throwable and array tests with `zig cc -std=c17 -O1 -fsanitize=undefined
-fsanitize-trap=undefined`. All three passed.

**Hardware.** Emitted two objects per target with `WalaLlvm.emit` and
rebuilt [the C17 runtime](#native-runtime-kernel) for each target.
Linked [ProgramEmissionTest.copy](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramEmissionTest.java)
to a temporary C17 driver using `zig cc -target`. The HotSpot oracle used
shifts −5 through 6 and both int limits, with lengths −1 through 5 and
both limits. It checked the returned status and result slot, including
the sentinel on failures. All six direct objects had no undefined symbols.
Used `-DKERNEL_OBJECT` with [ArrayCopies.run](../compiler/src/test/java/dev/goldberry/compiler/runtime/ArrayCopies.java)
to link the [worker driver](../compiler/runtime/test/array_copies_test.c).

| Hardware | Targets | Direct cases per target | Worker cases per target | Runtime and throwable tests |
|---|---|---|---|---|
| Local Linux x64 | GNU, musl | 126 passed | 29 passed | Passed |
| Linux ARM64 over SSH | GNU, musl | 126 passed | 29 passed | Passed |
| macOS ARM64 over SSH | Apple | 126 passed | 29 passed | Passed |
| Windows x64 over SSH | MinGW | 126 passed | 29 passed | Passed |

No emulation was used. Checks covered overlap in both directions,
null and kind precedence, overflow, zero-length copies, subtype checks
after widening and cloning, and the exact prefix visible after a failed
copy. An uncaught `ArrayStoreException` returned 12 and preserved the
result slot. Under 16 KiB, cloning 1,536 ints collected scratch storage
and retained the source. Cloning 2,048 ints caught `OutOfMemoryError`.
[Handler tests](../compiler/src/test/java/dev/goldberry/compiler/wala/ExceptionHandlersTest.java)
covered a missing exceptional edge with a self-contained handler and
rejected one that needed a changed local. Other array kinds and
[non-array cloning](TODO.md#wala-compiler) remain open.

#### Static JDK calls

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2. [Delivery checklist](compiler-plan.md#delivery-checklist) ·
[Supported calls](../compiler/README.md#static-jdk-calls) ·
[ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md)

Used the [compiler environment](../compiler/README.md#compile-a-kernel),
a private Gradle cache and the [pinned archives](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc \
    :core:classes :checkMarkdown :checkLicenses
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
git diff --check
```

All 50 compiler tests passed with LLVM. Without LLVM, 35 passed and
15 emission tests skipped as intended. The build, Javadoc, Markdown,
licence, whitespace and native link checks passed. QR multiplication
and [Lottie scaling](#production-kernel-baseline) each matched 65,536
HotSpot results.

[Graph tests](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramTest.java)
kept the application entry and followed `Example.library` to the original
`Integer.rotateLeft`, then `Integer.<clinit>` to the native declaration
of `Class.getPrimitiveClass`. [Execution tests](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java)
covered unsigned comparison through an inherited static method whose
qualifying subclass would fail initialization. [Raw byte stores](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramEmissionTest.java)
narrowed signed values and preserved the output on a bounds failure.
Additional Linux x64 class and JAR probes matched HotSpot for integer
reversal, bit counts, unsigned comparison, right rotations and primitive
class identity. Unsupported calls to `System.nanoTime`, `Object.getClass`
and `System.arraycopy` identified the caller, bytecode offset and native
target. `Integer.max` reached an unsupported boolean field in
`Math.<clinit>`. Failed compilations left no object.

**Hardware.** A temporary Java harness passed the same two graphs to
`WalaLlvm.emit` for all [six targets](#native-runtime-kernel).
Linked `Example.library` directly to a C17 driver with `zig cc -target`
and linked `WorkerState.run` to [state_test.c](../compiler/runtime/test/state_test.c)
and the existing per-target runtime, rpmalloc and libuv archives. The
driver read little-endian triples of two inputs and the HotSpot result.
For indices 0–255, the first four values were 0, −1 and the two int
limits, followed by `i * 0x9e3779b9` in Java int arithmetic. Distances
were −127 through 126 and both int limits. Each call started with the
complement of the expected result and had to return status zero.

| Hardware | Targets | Matched rotations per target | Worker state |
|---|---|---|---|
| Local Linux x64 | GNU, musl | 65,536 | Passed |
| Linux ARM64 over SSH | GNU, musl | 65,536 | Passed |
| macOS ARM64 over SSH | Apple | 65,536 | Passed |
| Windows x64 over SSH | MinGW | 65,536 | Passed |

All 12 objects emitted and linked. No emulation was used. The updated
[worker fixture](../compiler/src/test/java/dev/goldberry/compiler/runtime/WorkerState.java)
preserved distinct primitive class identities across collection and
successive workers. Each application retained 588 budgeted bytes after
100 rethrows. `nm -u` found no rotation imports on Linux or macOS.
Windows required only `___chkstk_ms`. Executable imports inspected with
`readelf -d`, `otool -L` and `objdump -p` contained no JDK libraries.
Follow-up checks cover [array copy and clone](#array-copy-and-clone)
and [class mirrors](#class-mirrors).

#### Compiler emission refactor

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0 and LLVM 21.1.
[Compiler responsibilities](compiler-plan.md#compiler-responsibilities) ·
[ADR-0893](snapshot/adr/0893-emit-llvm-directly-from-wala-ssa.md)

Compared the compiler at `a7b9f9119` with the refactored emitter.
A temporary JDK 25 harness built a WALA graph for each entry below
and passed it to `WalaLlvm.emit` for each target. Both compilers used
the same fixture bytecode and LLVM library. All 60 pairs of `kernel.o`
files were byte-for-byte identical. Repeated the comparison after the
package moves using the Gradle-built compiler. The new imports in
`ProtectedFieldsTest` shifted its source lines by four. Compiling that
same updated fixture with both emitters confirmed the six differences
seen with mismatched debug metadata disappeared.

- The ten entries were `WalaMainTest.Example.run`, `GaloisField.multiply`,
  `KeepAlive.run`, `ArrayLifetime.replace`, `ArrayLifetime.swap`,
  `ArrayLifetime.Table.read`, `WorkerState.run`, `ThrowableDetails.run`,
  `ProtectedFieldsTest.Sample.run` and `WalaMainTest.Ordered.run`.
- Targets were Linux x64 and ARM64 with GNU and musl, macOS ARM64 and
  Windows x64. This comparison covered object emission on Linux x64.
  Native execution for this refactor ran locally. The earlier
  [hardware checks](#throwables-and-application-state) remain the
  execution record for the other machines.

The checks used the [compiler environment](../compiler/README.md#compile-a-kernel)
and [pinned native inputs](../compiler/runtime/README.md#build-and-run).

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" :compiler:test --rerun :compiler:build :compiler:javadoc
./gradlew "${opts[@]}" --continue :compiler:build :compiler:javadoc \
    :build-logic:test --rerun :checkMarkdown :checkLicenses
jdeps -verbose:package -filter:none compiler/build/libs/compiler.jar
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
```

All 44 compiler tests passed with LLVM. Without LLVM, 32 passed and
the 12 emission tests skipped as intended. All 502 build-logic tests,
Markdown, licence and whitespace checks passed.
[Heap analysis](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramTest.java)
now checks the combined 16 KiB limit across helpers without LLVM.
[Program emission](../compiler/src/test/java/dev/goldberry/compiler/wala/ProgramEmissionTest.java)
linked two outputs from the same graph and checked that a late helper
failure preserved the caller's result. The native link suite, Javadoc
and [Lottie comparison](#production-kernel-baseline) passed. QR and Lottie
each matched HotSpot on 65,536 input pairs.
The package dependency report shows that neither the LLVM instruction
builders nor runtime bindings depend on the method or call emitters.

#### First integer kernels

The [QR and managed array checks](#qr-and-managed-arrays) supersede the
initialization and hardware gaps in the following baseline.

2027-01-01 on Linux x64 with Temurin 25.0.5.1+2, WALA 1.9.0 and LLVM 21.1.
Set `JAVA_HOME` and `LLVM_LIBRARY` as described in the
[compiler README](../compiler/README.md). [ADR-0893](snapshot/adr/0893-emit-llvm-directly-from-wala-ssa.md)

```bash
./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true :compiler:build :compiler:javadoc
```

All four tests passed. The execution test linked `kernel.o` with
`cc -shared -nostdlib -Wl,-z,defs` and called it through JDK 25 FFM.
All 36 pairs matched Java. A zero divisor in a helper returned 2 and
left the caller's result unchanged. The graph tests cover inherited
static calls, recursion and unsupported operations.

An independent arithmetic JAR matched all 10,000 HotSpot pairs using
the Linux x64 library. No undefined symbols or dynamic library dependencies
remained. Object emission passed for x64 and ARM64 Linux with GNU and musl,
ARM64 macOS and x64 Windows. Execution on the other platforms remains open.

The first repository check reported missing package descriptions.
After adding both, 502 build-logic tests, 20 platform integration tests,
Javadoc, Markdown and licence checks passed.

```bash
./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true \
    :build-logic:test :native:libgoldberry:test --tests '*PlatformIntegrationBuildTest' \
    :checkMarkdown :checkLicenses
```

#### Production kernel baseline

2027-01-01 at `a76f4f508`, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0,
LLVM 21.1 and a private Gradle cache. This is the starting point for
the [implementation plan](compiler-plan.md).

```bash
work=$(mktemp -d)
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
scale=dev.goldberry.image.lottie.Scratch
input=core/build/classes/java/main/dev/goldberry/image/lottie/Scratch.class
./gradlew "${opts[@]}" :compiler:test --rerun :core:classes :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $scale.scale(II)I $input $work/scale"
cc -shared -nostdlib -Wl,-z,defs "$work/scale/kernel.o" -o "$work/scale.so"
nm -u "$work/scale.so"
```

All four compiler tests ran and passed. The shared library had no
undefined symbols. A temporary JDK 25 harness used `privateLookupIn` to
call [Scratch.scale](../core/src/main/java/dev/goldberry/image/lottie/Scratch.java)
and the [FFM test's calling convention](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java)
to call `kernel`. For every channel and factor in 0–255, it reset the
result to −1, required status 0 and compared the result with the Java
method. All 65,536 pairs matched.

The following probe failed at the baseline revision.

```bash
mkdir "$work/qr"
"$JAVA_HOME/bin/javac" --release 25 -d "$work/qr" \
    core/src/main/java/dev/goldberry/image/qr/encoding/GaloisField.java
entry='dev.goldberry.image.qr.encoding.GaloisField.multiply(II)I'
./gradlew "${opts[@]}" :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $entry $work/qr $work/qr-out"
```

`WalaLlvm.compile` reported `Unsupported class initialization` for
`GaloisField`. No output directory was created. In a temporary graph
probe, resolving the static fields through WALA identified the declaring
class in both inputs. Walking from the selected method alone visited
one method in each case.

| Input | Initial graph | After requesting the initializer as an additional WALA root |
|---|---|---|
| `GaloisField.multiply` | Initializer IR existed outside the walk. | Both methods had IR. WALA reported one entrypoint. |
| [`Read.run`](compiler-plan.md#1-find-the-required-initializers) | No node for `Bias.<clinit>`. | The entry, initializer and `Bias.twice` had IR. WALA reported two entrypoints. |

The second walk started from nodes found by method reference in a fresh
application-only `CHACallGraph`. Neither initializer was executed in that probe.

```bash
./gradlew "${opts[@]}" :core:test --tests '*GaloisFieldTest' --rerun
./gradlew "${opts[@]}" --continue :build-logic:test --rerun \
    :checkMarkdown :checkLicenses :compiler:build :compiler:javadoc
```

All four Java QR tests and 502 build-logic tests passed without skips.
The compiler build, Javadoc, Markdown and licence checks passed.

#### QR and managed arrays

2027-01-01, working tree based on `30ef1eb2b`. Linux x64, Temurin
25.0.5.1+2, WALA 1.9.0, LLVM 21.1, Zig 0.15.2, CMake 4.2.3 and Ninja.
Use a populated Gradle cache and the [compiler environment](../compiler/README.md#compile-a-kernel).
The archive paths below point to the [pinned downloads](../compiler/runtime/README.md#build-and-run).
[ADR-0896](snapshot/adr/0896-kernels-own-their-initialization-state.md)

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" :core:test --tests '*GaloisFieldTest' --rerun :core:classes
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" :compiler:build :compiler:javadoc
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc \
    :build-logic:test --rerun :checkMarkdown :checkLicenses
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
```

All four core QR tests and 26 compiler tests passed with LLVM enabled.
Without LLVM, 16 tests passed and the ten emission tests skipped as intended.
All 502 build-logic tests, Javadoc, Markdown and licence checks passed.
The compiler tests cover class, directory and JAR inputs. They include
field-only discovery, inherited declarations, ordered initialization,
reentry without a local initializer, deferred failure on a skipped
branch, reference aliases, bounds and null checks. The compiler rejects
ambiguous inherited declarations, missing interfaces, cyclic lazy
initialization, mutation and escaping arrays. Repeated, dynamic and
oversized allocations select the worker heap automatically.
A repeated compilation preserved the existing output directory.

The unmodified QR method matched HotSpot for all 65,536 byte pairs
through JDK FFM. Repeating the Lottie comparison from the
[baseline](#production-kernel-baseline) also matched all 65,536 pairs.
Both independent objects linked with `cc -shared -nostdlib -Wl,-z,defs`.
The optimized managed object imported only `gb_rt_v1_alloc` and
`gb_rt_v1_data` on Linux x64. `objdump -d` showed root publication
between allocations and `nm -u` showed the two imports. The missing
provider link failed as expected.

The [link script](../compiler/runtime/test/link.sh) passed on Linux x64.
Its loop case allocated 32 MiB under a 16 MiB budget and returned 44
for `32 12`. With no iterations it returned status 6. The
[C test](../compiler/runtime/test/keep_alive_test.c) forced collection on the
second allocation under a 160-byte budget. A native parent and both
arrays survived, and collection after return freed exactly three objects.
Failures in either allocation preserved the result sentinel, including
the request for `Integer.MAX_VALUE` elements. The same test passed
with the C host sources and test rebuilt using `zig cc -std=c17 -O1
-fsanitize=undefined -fsanitize-trap=undefined`
and linked to the optimized managed object and release archives.

**Hardware runs.** Emitted both objects on Linux x64 for each target.
Used the [cross-build options](#native-runtime-kernel) with `kernel.o`
in the CMake build directory for each program. Built the separate
`keep_alive_test` target with the KeepAlive object. Linked
[qr_test.c](../compiler/runtime/test/qr_test.c) directly
with the QR object using `zig cc -target "$target" -std=c17 -O2`.
Ran the native binaries locally and over SSH. All worker runs used the same
`gb_managed_v1` entry without any runtime selection options.

| Hardware | Targets | Standalone QR | Worker QR and managed execution | Forced collection |
|---|---|---|---|---|
| Linux x64 | GNU and musl | Passed | Passed | Passed |
| Linux ARM64 | GNU and musl | Passed | Passed | Passed |
| macOS ARM64 | Apple | Passed | Passed | Passed |
| Windows x64 | MinGW | Passed | Passed | Passed |

The standalone test compared all 65,536 pairs with an independent
shift-and-reduce implementation. The QR worker returned 29 for `128 2`
and 0 for `0 256`. Both `1 256` and `-1 1` returned status 3.
The managed worker returned 14 and 7 for `1 7` and `2 7`. Lengths 0,
−1 and 2,147,483,647 returned statuses 3, 4 and 5 respectively.
No emulation was used. The remote runs exercised target binaries only.
The build JVM and LLVM library ran on Linux x64.

#### Managed reference lifetimes

2027-01-01, following `36c857e4c`. Repeated the [compiler and native
commands above](#qr-and-managed-arrays) with the same toolchain.
All 30 compiler tests passed with LLVM. Without it, 20 passed and the
ten emission tests skipped as intended. The 502 build-logic tests,
Javadoc, Markdown and licence checks passed. The four new
[liveness tests](../compiler/src/test/java/dev/goldberry/compiler/wala/LiveReferencesTest.java)
cover branch joins, simultaneous loop phis, argument transfer, calls
that return arrays and reads that trigger class initialization.

Before this change a temporary kernel allocated 2,097,152 ints, passed
the array to a helper that saved its first element and then allocated
a second array of the same size. Under the 16 MiB CLI budget it returned
status 5. With the same class file, the new object returned 8 for
`2097152 7`. Only one array needed to be live at a time.

The [link test](../compiler/runtime/test/link.sh) passed on Linux x64.
Cross-compiled the [lifetime fixtures](../compiler/src/test/java/dev/goldberry/compiler/runtime/ArrayLifetime.java)
with the same four compiler arguments and worker entry as the QR kernel.
Ran all of the following checks on Linux x64 and ARM64 with GNU and musl,
macOS ARM64 and Windows x64. The QR checks, original forced collection
and worker failure cases also passed again on all six targets.

| Entry | Inputs | Result |
|---|---|---|
| `replace` | `3 7` | Three replacements returned 10 within the one-array budget. |
| `swap` | `2 7`, `3 7` | The two arrays survived pressure and returned 814 and 1608. |
| `swap` | `0 -1` | A helper returned null. Dereferencing it returned status 6. |
| `Table.read` | `1048576 7` | The static table survived temporary arrays and returned 50. |
| `Table.read` | `3145728 7` | Status 5. The live 4 MiB table, 12 MiB scratch array and headers exceed the budget. |

HotSpot matched the successful results and threw on the null access.
With a larger heap it also returned 50 for the last case. The Linux
x64 C test passed under the undefined behavior sanitizer.

#### Worker state and exception handling

2027-01-01, working tree following `3caa76c8c`. Linux x64 with the
[QR toolchain and archive paths](#qr-and-managed-arrays).
[ADR-0897](snapshot/adr/0897-managed-classes-live-on-the-worker.md)

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc \
    :build-logic:test --rerun :checkMarkdown :checkLicenses
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
```

All 36 compiler tests, 502 build-logic tests, Javadoc, Markdown and
licence checks passed. Without LLVM, 26 tests passed and the ten
emission tests skipped as intended.

The [HotSpot reference](../compiler/src/test/java/dev/goldberry/compiler/runtime/WorkerStateTest.java)
and [native harness](../compiler/runtime/test/state_test.c) matched on repeated
calls, partial initialization, catch selection, local values before and
after an assignment, rethrow identity and cleanup. Initializer failure
returned 7 on first use and 8 on the next. Uncaught failures left the
sentinel untouched. A forced zero remaining budget distinguished an
explicit allocation from the worker's reserved allocation error.

Cross-compiled the [worker fixture](../compiler/src/test/java/dev/goldberry/compiler/runtime/WorkerState.java)
and built `state_test` with the [same target settings](#native-runtime-kernel).
Ran the C tests and generated executables on physical hardware, locally
and via SSH. Each run started two workers with independent 16 KiB heaps.
The live byte count includes object headers, reference slots and payloads.

| Hardware | Target ABI | Retained per worker after each of 100 rethrows | QR, array lifetime and state checks |
|---|---|---:|---|
| Linux x64 | GNU and musl | 196 bytes | Passed |
| Linux ARM64 | GNU and musl | 196 bytes | Passed |
| macOS ARM64 | Apple | 196 bytes | Passed |
| Windows x64 | MinGW | 196 bytes | Passed |

On Linux x64 a separate test link wrapped `gb_rt_v1_alloc`,
`gb_rt_v1_state` and `gb_rt_v1_exception` with GNU ld `--wrap`.
Each wrapper called `gb_rt_v1_collect(heap, roots)` immediately before
the real service. The state, KeepAlive, replacement, swap and static
table tests passed. The debug C tests checked zero retained bytes at
shutdown, including a cycle rooted in class state. The C runtime and
state harness passed `zig cc -std=c17 -O1 -fsanitize=undefined
-fsanitize-trap=undefined` with the optimized generated object.
In `objdump -dr` the optimized KeepAlive object publishes the caller's
one live reference with a slot pointer load, an object store and a
count store before the helper. This is an instruction count only.

The next checks supersede the worker lifetime and protected field
restriction in this baseline.

#### Throwables and application state

2027-01-01, following `e23c291e6`. Used JDK 25, WALA 1.9.0, LLVM 21.1
and Zig 0.15.2 on Linux x64 with the [pinned runtime inputs](../compiler/runtime/README.md#build-and-run).
[ADR-0898](snapshot/adr/0898-applications-own-state-and-java-failures.md)

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
env -u LLVM_LIBRARY ./gradlew "${opts[@]}" :compiler:test --rerun
./gradlew "${opts[@]}" --continue :compiler:test --rerun :compiler:build :compiler:javadoc \
    :build-logic:test --rerun :checkMarkdown :checkLicenses
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
```

All 42 compiler tests and 502 build-logic tests passed with LLVM enabled.
Without LLVM, 31 tests passed and the 11 emission tests skipped as
intended. Javadoc, Markdown, licence and whitespace checks passed.

The [Java fixture](../compiler/src/test/java/dev/goldberry/compiler/runtime/ThrowableDetails.java)
and [native harness](../compiler/runtime/test/details_test.c) preserved
inherited fields, checked exceptions and overridden methods. The first
worker saved a custom failure. The second collected, read its fields
and rethrew it. The reported frames still began with `fail`, `capture`
and `run`. Cause and suppression remained intact. Protected reads
and writes reached their respective handlers for first and subsequent
initialization failures. A custom error caught at a static read showed
the original Java caller without an analysis accessor.
The [JAR test](../compiler/src/test/java/dev/goldberry/compiler/wala/ProtectedFieldsTest.java)
verified unchanged input bytes, inherited field resolution and distinct
locals entering the same handler.

Emitted each object on Linux x64 using the [cross-build settings](#native-runtime-kernel).
Built `runtime_test`, `throwable_test`, `keep_alive_test`, `state_test`,
`details_test` and the CLI. Executed the binaries on physical hardware,
locally and over SSH. The tests preserved independent application state
and rejected nested and overlapping calls. Every application retained
360 budgeted bytes after each of 100 rethrows in the state fixture,
including the saved exception's trace.

| Hardware | ABI | Shared state and custom exceptions | CLI traces and earlier QR and array checks |
|---|---|---|---|
| Linux x64 | GNU and musl | Passed | Passed |
| Linux ARM64 | GNU and musl | Passed | Passed |
| macOS ARM64 | Apple | Passed | Passed |
| Windows x64 | MinGW | Passed | Passed |

On Linux x64 the CLI also reported `Unknown Source` after compiling
the fixture with `javac --release 25 -g:none`. The independent scalar
object still linked with `cc -shared -nostdlib -Wl,-z,defs` and the
worker reported both the dividing helper and its caller. The
[forced collection procedure](#worker-state-and-exception-handling)
passed for the details and state tests. With the release dependency
archives, the C runtime, throwable, details and state harnesses passed
`zig cc -std=c17 -O1 -fsanitize=undefined -fsanitize-trap=undefined`.
The host contention test passed with `cc -std=c17 -O1 -g -fsanitize=thread`.
Concurrent mutation and general string lifetimes remain [open](TODO.md#wala-compiler).

#### Semantic inventory

2027-01-01, Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0 and LLVM 21.1.
The [work estimates](compiler-semantics.md) use the compiler and C ABI
at `ba85e1e29`. Use the [compiler environment](../compiler/README.md#compile-a-kernel)
with a private Gradle cache.

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" :compiler:test --rerun :core:classes :example:classes
./gradlew "${opts[@]}" :compiler:test --rerun :core:test --tests '*GaloisFieldTest' --rerun
./gradlew "${opts[@]}" :compiler:build :compiler:javadoc :checkMarkdown :checkLicenses
```

All eight compiler tests (including LLVM execution) and four Java QR
tests passed without skips. The compiler build, Javadoc, Markdown and
licence checks passed. [SemanticInventoryTest](../compiler/src/test/java/dev/goldberry/compiler/wala/SemanticInventoryTest.java)
checks the [coverage tables](compiler-jvm.md) against WALA's visitor
and the JDK 25 class-file API. It also checks the [list of changes](compiler-changes.md)
against the work estimates. Support classifications come from reviewing
[the emitter](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java),
[numeric operations](../compiler/src/main/java/dev/goldberry/compiler/llvm/ir/JavaNumbers.java)
and [runtime ABI](../compiler/runtime/include/gb_runtime.h).
These checks do not prove implementation or Java SE conformance.

**Specification counts.** Compared the 201 ordinary JDK enum names and
bytes plus the `wide` prefix with [JVMS chapter 7](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-7.html).
All matched. The 12 prefixed forms share one opcode. The three reserved
bytes stay out of the count. The tables include 17 constant tags, 30
standard attributes, six additional JDK attribute names and all 23 WALA
visitor families.

An independent check of the tables found 139 distinct checklist IDs
including ten retained cases and three optional interfaces. All opcode
and metadata references resolve. Verified the local documentation links,
recomputed the opcode group sizes, compared every module row against a
second census and ran `git diff --check`. All passed. The duration
ranges in the report are estimates. No implementation times were measured.

**Module census.** To reproduce the [module totals](compiler-jvm.md#java-se-modules),
save the following as `Census.java` and run `"$JAVA_HOME/bin/java" Census.java`.
Each row gives the module, class files, methods, methods with code,
native declarations and classes that own native declarations. The
counts depend on the JDK implementation, build and operating system.

```java
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.module.ModuleFinder;
import java.lang.reflect.AccessFlag;

void main() throws IOException {
    var modules = ModuleFinder.ofSystem();
    var api = modules.find("java.se").orElseThrow().descriptor();
    var parser = ClassFile.of();
    for (var dependency : api.requires().stream().sorted().toList()) {
        var name = dependency.name();
        int classes = 0, methods = 0, natives = 0, owners = 0, bodies = 0;
        try (var reader = modules.find(name).orElseThrow().open(); var files = reader.list()) {
            for (var path : files.filter(p -> p.endsWith(".class") && !p.equals("module-info.class")).toList()) {
                try (var stream = reader.open(path).orElseThrow()) {
                    var model = parser.parse(stream.readAllBytes());
                    classes++;
                    int count = 0;
                    for (var method : model.methods()) {
                        methods++;
                        if (method.flags().has(AccessFlag.NATIVE)) count++;
                        if (method.code().isPresent()) bodies++;
                    }
                    if (count > 0) owners++;
                    natives += count;
                }
            }
        }
        System.out.printf("%s %d %d %d %d %d%n", name, classes, methods, bodies, natives, owners);
    }
}
```

Across the 20 modules required by `java.se`, the local image had
17,285 class files, 160,969 methods, 147,268 bodies and 1,425 native
declarations in 259 classes. The census reads class metadata without
loading those classes. Reachability and provider selection remain open.

**Graph survey.** A temporary JDK 25 probe used the same `java.base`
scope and application-only `CHACallGraph` as [WalaMain](../compiler/src/main/java/dev/goldberry/compiler/wala/WalaMain.java).
It requested each entry directly by method reference so the two Java
`main` methods could be measured without the CLI's signature and recursion
checks. Starting at `graph.getNodes(reference)`, traverse successors once
with `DFS.iterateDiscoverTime`. For each node visit `IR.iterateAllInstructions()`,
including phis, catch values and Pi nodes. Count each visitor callback
once per instruction. For QR add the declaring class's initializer by
reference because the entry walk omits it.

| Input | Methods counted | SSA instructions | Families | Current result |
|---|---:|---:|---:|---|
| [Example.run and Base.mix](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java) | 2 | 31 | 8 | Linked and executed in the existing FFM test. |
| [Read.run](compiler-plan.md#1-find-the-required-initializers) | 1 | 6 | 6 | Static read rejected at bytecode offset 9. |
| [GaloisField.multiply and initializer](../core/src/main/java/dev/goldberry/image/qr/encoding/GaloisField.java) | 2 | 39 | 10 | Class initialization rejected. |
| [KeepAlive.run and helper](compiler-plan.md#first-managed-call) | 2 | 11 | 6 | Array allocation rejected at offset 1. |
| [Counter main](../native/gradle-plugin/src/test/fixtures/counter/src/main/java/com/example/hello/Hello.java) | 11,635 | 120,713 | 22 | Two action methods missing from the graph. |
| [Showcase main](../example/src/main/java/dev/goldberry/example/Showcase.java) | 3,104 | 16,509 | 22 | Two startup callbacks outside the entry walk. |

Compiled the two plan snippets and the QR source with `javac --release 25`.
The three expected rejections left no output directory. The two QR bodies
contained seven static reads, two static writes, two allocations, four
array loads, three array stores and one void return. The managed helper
case keeps the first array live across the call at bytecode offset 10.

For the applications use the following class directories. The counter
uses the original fixture sources before model weaving. No dependency
JARs, additional JDK modules or explicit service roots were supplied to
the application loader.

```bash
work=$(mktemp -d)
shared=({common,core,widgets,native/libgoldberry}/build/classes/java/main)
fixture=native/gradle-plugin/src/test/fixtures/counter/src/main/java/com/example/hello
"$JAVA_HOME/bin/javac" --release 25 -d "$work/hello" -cp "$(IFS=:; echo "${shared[*]}")" \
    "$fixture"/{Hello,Counter}.java
counter=("$work/hello" "${shared[@]}")
showcase=(example/build/classes/java/main "${shared[@]}" optional/*/build/classes/java/main)
```

Count dynamic invokes first. For other invokes group by the size of
`graph.getPossibleTargets(node, call.getCallSite())`. Both walks found
every visitor family except Pi. Counts were stable on repeat.

| Entry | All invoke sites | Dynamic | Zero application targets | One | Multiple |
|---|---:|---:|---:|---:|---:|
| Counter | 42,312 | 4,091 | 15,641 | 22,008 | 572 |
| Showcase | 6,156 | 2,094 | 2,070 | 1,913 | 79 |

Zero includes ordinary JDK calls excluded by scope. Dynamic sites used
lambda, string concatenation, record and switch bootstraps. The counter
walk also reached `Widgets.catalogs → ServiceLoader.load` and
`MeasureCallback.upcallStub → Linker.upcallStub`. The Showcase walk
reached `SingleInstance.<init> → Thread.ofVirtual`.

The [KDL actions](../native/gradle-plugin/src/test/fixtures/counter/src/main/resources/com/example/hello/hello.kdl)
name [Counter.Commands.press and reset](../native/gradle-plugin/src/test/fixtures/counter/src/main/java/com/example/hello/Counter.java).
Both had declarations and zero graph nodes. `Showcase.start` and
`ShowcaseSmoke.start` each had one node outside the walk. Class hierarchy
analysis can also include alternatives that never execute. These counts
cannot rank application complexity or establish smoke coverage. Woven
inputs, complete callback and JDK coverage, generated QR and managed
execution, and other target runs remain open.

#### Independent compiler reuse

2027-01-01 on Linux x64, Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1.
[ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md) ·
[All reuse decisions](compiler-reuse.md). The baseline is `ba85e1e29`.
The scope is the independent compiler. The [host comparison](#compiler-host-reuse)
remains separate.

**JDK survey.** Use a JDK 25 with the Java SE modules. No LLVM setup is
required. The [opt-in task](../compiler/src/test/java/dev/goldberry/compiler/wala/JdkSurvey.java)
reports original method descriptors, preserving multiple calls to one
target. It reads classes from the local JDK, without running JDK method
bodies as part of the target program.

```bash
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true)
./gradlew "${opts[@]}" :compiler:surveyJdk
reports=compiler/build/reports/jdk
wc -l "$reports"/{bodies,natives}.tsv
awk -F '\t' 'NR>1 {print $5}' "$reports/bodies.tsv" | tr ' ' '\n' | \
    sed '/^$/d' | sort | uniq -c | sort -rn | head
awk -F '\t' 'NR>1 {print $6}' "$reports/bodies.tsv" | tr ' ' '\n' | \
    sed '/^$/d' | sort | uniq -c | sort -rn
readelf -d "$JAVA_HOME/lib/libjava.so" | grep NEEDED
nm -D --undefined-only "$JAVA_HOME/lib/libjava.so" | grep -c ' JVM_'
```

An initial standalone scan and the Gradle task agreed on every body,
native declaration and per-method invoke count. Across 20 modules, all
147,268 bodies yielded IR, def-use and type-inference results. Of these,
25,593 had no invoke, 7,123 had a call resolving to a native declaration
and 6,225 had an invokedynamic site. The latter groups intersected in
632 bodies. There were 9,743 native sites with 1,275 distinct target
signatures, 9,969 dynamic sites and 1,425 native declarations in the
image. See [service ranking](compiler-reuse.md#which-services-to-implement-first).
The TSV files each have one header line. Unknown receiver implementations
and runtime reachability are outside this count.

The installed `libjava.so` imported 153 `JVM_*` symbols and needed
`libjvm.so`. The native network, ZIP, AWT and management libraries also
listed `libjvm.so`. The NIO library needed `libjava.so` and `libnet.so`.
These observations apply to the inspected Temurin image only.

**JDK bodies through the emitter.** A temporary JDK 25 probe added
`java.base` to a WALA Java scope, resolved each original static `(II)I`
method on the primordial loader and initialized a separate
`CHACallGraph(hierarchy, false)` from that method. It checked the sole
entry by reference before passing the graph to the existing
[WalaLlvm.emit](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java)
with `x86_64-linux-gnu`. No class was rewritten. The probe set aside
`Integer.rotateLeft` because its owner needs initialization. The CLI
rejected JDK calls at that revision. [Static JDK calls](#static-jdk-calls)
now cover that initializer.

Linked each object using `cc -shared -nostdlib -Wl,-z,defs` and verified
that `nm -u` listed no imports. JDK 25 FFM called each result with a
sentinel slot. The Java oracle used `privateLookupIn` with
`--add-opens java.base/<package>=ALL-UNNAMED` for `java.util`,
`java.lang` and `sun.util.calendar` in the test process only.

| Methods | Inputs | Outcome |
|---|---|---|
| `ArrayDeque.inc`, `ArrayDeque.dec`, `ThreadLocal$ThreadLocalMap.nextIndex` | All indices 0 through length − 1 for lengths 1–256 | 32,896 matches each |
| `sun.util.calendar.CalendarUtils.floorDivide` | −128 through 127 and both int limits, divided by 1–256 | 66,048 matches |
| Same division helper | −17, 0 and 42 divided by zero | Java threw, status 2 left the sentinel unchanged |

Built the [existing C runtime](../compiler/runtime/README.md) with Zig
0.15.2 and the pinned rpmalloc 2.0.1 and libuv 1.53.0 archives. With
`division` pointing to the emitted division object and `archives` to the
two verified downloads, ran the following.

```bash
work=$(mktemp -d)
cmake -S compiler/runtime -B "$work/native" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DKERNEL_OBJECT="$division" -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
cmake --build "$work/native" --parallel 2
ctest --test-dir "$work/native" --output-on-failure
"$work/native/gb_run" -17 5
readelf -d "$work/native/gb_run" | grep NEEDED
```

CTest passed. The worker returned −4 and needed only libc. With
`100 0` it exited with status 2 and empty stdout. A temporary C17 test
linked that object with system libffi 3.5.2 via `cc -std=c17 -O2
-Wall -Wextra -Werror` and `-lffi`. Both `ffi_call` and a closure
prepared by `ffi_prep_closure_loc` preserved the result and status
on success and failure. The closure was a C callback.

**Optimized LLVM to C heap.** A temporary handwritten LLVM module used
`LLVMParseIRInContext`, the target machine layout, verification on both
sides of `default<O3>` and object emission. A parent frame held one
reference to a four-byte payload containing 42. A non-inlined helper
linked an empty child frame, allocated an unrooted object and forced
collection. Exactly one object died. The parent retrieved 42, cleared
its root and collected exactly one more object. A 4,096-byte budget
passed, and a zero budget left the result untouched. This tests the ABI
in isolation. No WALA root generation is claimed.

The same module passed NaN, infinity, truncation and overflow checks
with `llvm.fptosi.sat.i32.f64`, unsigned multiply and add overflow,
negative and zero-divisor floating remainder, signed zero and overlapping
copies in both directions. `nm -u` showed `fmod`, `memmove` and three
`gb_rt_v1_*` imports. Object emission passed for x64 and ARM64 Linux
GNU and musl, Windows x64 and macOS ARM64. Only Linux x64 GNU executed.

**Repository checks.** With `LLVM_LIBRARY` set as in the compiler README,
ran the following using the same Gradle options.

```bash
./gradlew "${opts[@]}" :compiler:test --rerun :compiler:build :compiler:javadoc \
    :checkMarkdown :checkLicenses
git diff --check
```

All ten compiler tests passed without skips, including duplicate native
sites, bootstrap separation and coverage of the original 126 open IDs. Build,
Javadoc, Markdown, licence and whitespace checks passed. Full JDK
execution, class initialization, generated managed frames, shared heaps,
late class loading, real Java callbacks, provider distribution and the
remaining hardware runs are open.

#### Native call options

2027-01-01, Linux x64 GNU, LLVM 21.1, GCC 15.2 and libffi 3.5.2.
[Target scope](compiler-plan.md#target-boundary) ·
[Proposed lowering](compiler-runtime-plan.md#native-calls).
The original Java SE census remains a reference. The current scope
removes F06, H07, P11 and P12, leaving 122 items. For service priorities,
rerun the [survey](#independent-compiler-reuse) and restrict the input to
`java.base` callers.

```bash
report=compiler/build/reports/jdk/bodies.tsv
for column in 5 6; do
    awk -F '\t' -v col="$column" '$1=="java.base" {print $col}' "$report" \
        | tr ' ' '\n' | sed '/^$/d' | sort | uniq -c | sort -rn | head
done
```

This gives 5,090 native sites, 632 distinct native targets and 2,347
dynamic sites. Counts describe declarations and call sites, not a list
of libraries to link. Deduplicating the complete JSON records in the
existing generated foreign metadata for libgoldberry, Media and Vector
gave 228 downcall and 33 upcall descriptors. Two downcalls specified
`firstVariadicArg`. This inventory does not prove every possible descriptor
is known at build time.

**Temporary comparison.** Three callers used the same shared object from
the division probe above. A handwritten LLVM module emitted a direct
symbol call and a typed call through a pointer looked up once with
`dlsym`. Both used the same `i32 (i32, i32, ptr)` signature. The third
caller used `ffi_call` with its call interface and argument pointers
prepared before timing. Used LLVM `default<O3>`, C17 `-O3` and no LTO.
The loop consumed status and result. In each batch it divided inputs
0 through 1,999,999 by 5 and checked the sum 399,999,000,000.

| Call path | Median ns per iteration | Observed range |
|---|---:|---:|
| Linked symbol | 3.86 | 3.75–4.13 |
| Cached address, known type | 3.90 | 3.73–4.36 |
| Prepared libffi | 43.82 | 42.60–45.09 |

Pinned the process with `taskset -c 3` on an i7-4790K. Used
`CLOCK_MONOTONIC_RAW`, three warm-up rounds and 15 measured rounds,
rotating the order. The numbers include loop and target work. They
do not estimate end-to-end performance or include managed transitions.

Separate assertions without libffi covered direct, cached and context
callback paths, both status outcomes and two variadic shapes with zero
or one trailing int. `objdump -dr` showed a linked jump and register
jumps. `readelf -d` showed only the test kernel and libc. This was an
ABI probe. Compiler-generated foreign adapters, real callback lifetimes,
other ABIs and application performance remain open.

#### AsmJit adapter comparison

[R4 evaluation](compiler-runtime-plan.md#optional-asmjit-adapters) ·
[Runtime checklist](compiler-plan.md#runtime)

2027-01-01, Linux x64, Temurin 25, working tree based on `038d24045`.
The plan passed `./gradlew --offline --no-daemon --max-workers=2
-Pgoldberry.skipNative=true :checkMarkdown` and `git diff --check`.
No runtime changes or new timings.

The [earlier four-platform benchmark](https://github.com/DigitalSmile/goldberry/blob/56d951db520b6d44a9171e10cf4cb27646838807/docs/compiler/verification.md#asmjit-call-adapters)
used two integer arguments. Direct downcalls won on all four machines.
Only Linux x64 consistently favoured the generated tail call over a
precompiled C adapter. The runs excluded managed transitions.

**Open.** Compare the same binding through precompiled C or LLVM and
cached AsmJit adapters on all six targets. Include first use, cache lookup,
steady-state cost, calls to recover setup cost and code size. Check two
live callback contexts, forced collection, unregister during a call,
library reload and execution with JIT disabled.

#### Compiler host reuse

2027-01-01, Linux x64, Temurin 25.0.5.1+2, GraalVM CE 25.4.4.1.1,
WALA 1.9.0 and LLVM 21.1. Temporary Java callers tested the
[reuse options](compiler-semantics.md#reuse-options) against the
[existing test kernel](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java).
No application build settings changed.

| Caller | Result |
|---|---|
| HotSpot and a `jlink --add-modules java.base` runtime | FFM library lookup and downcall passed in both. The reduced runtime only covers this fixture. |
| Native Image with a shared library | The same FFM caller passed with the downcall descriptor registered at build time. |
| Native Image with the object linked into the executable | A direct binding passed from an empty directory with a cleared environment. `readelf -d` showed only `libc.so.6` under NEEDED. |

Each variant ran a virtual thread, iterated over records, obtained 7 for
`(5, 4)`, caught a Java exception translated from status 2 for `(1, 0)`
with the result still 123, then obtained 5 for `(-1, 4)`. The host
handled the Java behavior. The kernel received no Java object.
A separate JDK 25 `ClassFile.verify` probe accepted the two fixture
classes and the FFM caller and record, and rejected a generated int
method containing a void return at offset zero.

**Reproduce the direct link.** Set `JAVA_HOME` and `LLVM_LIBRARY` as in
the [compiler README](../compiler/README.md) and `GRAALVM_HOME` to
GraalVM for JDK 25. Run from the repository root.

```bash
work=$(mktemp -d)
entry='dev.goldberry.compiler.wala.WalaMainTest$Example.run(II)I'
./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true \
    :compiler:testClasses :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu $entry compiler/build/classes/java/test $work/object"
```

Save this self-check as `$work/StaticHost.java`. The binding follows
[StaticLink](../native/gradle-plugin/src/main/java/dev/goldberry/gradle/application/nativeimage/StaticLink.java).
In the first probe, exporting the symbol with a linker flag still left
`defaultLookup()` unable to find it. Direct binding fixed lookup.
[StackValue](https://www.graalvm.org/sdk/javadoc/org/graalvm/nativeimage/StackValue.html)
failed on a virtual thread. An arena keeps the slot valid for the call.

```java
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.util.List;
import java.util.concurrent.Executors;

import org.graalvm.nativeimage.c.function.CFunction;
import org.graalvm.nativeimage.c.type.CIntPointer;
import org.graalvm.word.WordFactory;

public class StaticHost {
    @CFunction("kernel")
    private static native int kernel(int x, int y, CIntPointer result);

    record Call(int x, int y, int expected) {}

    static String check() {
        if (!Thread.currentThread().isVirtual()) throw new AssertionError();
        try (var arena = Arena.ofConfined()) {
            var result = arena.allocate(JAVA_INT);
            int successes = 0, failures = 0;
            for (var c : List.of(new Call(5, 4, 7), new Call(1, 0, 123), new Call(-1, 4, 5))) {
                result.set(JAVA_INT, 0, 123);
                int status = kernel(c.x(), c.y(), WordFactory.pointer(result.address()));
                if (result.get(JAVA_INT, 0) != c.expected()) throw new AssertionError(c);
                try {
                    if (status == 2) throw new ArithmeticException();
                    if (status != 0 || c.y() == 0) throw new AssertionError(status);
                    successes++;
                } catch (ArithmeticException e) {
                    if (c.y() != 0) throw e;
                    failures++;
                }
            }
            return "success=" + successes + " caught=" + failures;
        }
    }

    public static void main(String[] args) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            System.out.println(pool.submit(StaticHost::check).get());
        }
    }
}
```

```bash
cd "$work"
"$GRAALVM_HOME/bin/javac" --add-modules org.graalvm.nativeimage -d static-classes StaticHost.java
"$GRAALVM_HOME/bin/native-image" -Ob --parallelism=3 -J-Xmx3g -cp static-classes \
    -H:+UnlockExperimentalVMOptions "-H:NativeLinkerOption=$PWD/object/kernel.o" \
    -H:-UnlockExperimentalVMOptions -o static-host StaticHost
mkdir moved
cp static-host moved/
cd moved
readelf -d static-host
env -i ./static-host
```

Expect `success=2 caught=1`. For the shared variant, link the same
`object/kernel.o` with `cc -shared -nostdlib -Wl,-z,defs`, use the
[FFM test](../compiler/src/test/java/dev/goldberry/compiler/wala/WalaMainTest.java)
descriptor and [register](https://www.graalvm.org/jdk25/reference-manual/native-image/native-code-interoperability/ffm-api/)
a downcall returning `int` with parameters `int`, `int`, `void*`.
The actual counter, other targets, managed reference transfer and
arbitrary class loading were outside this probe.

### Native runtime kernel

2027-01-01 on Linux x64 with Temurin 25.0.5.1+2, WALA 1.9.0, LLVM 21.1,
Zig 0.15.2, CMake 4.2.3 and Ninja. [Runtime build](../compiler/runtime/README.md)
· [Integration plan](compiler-runtime-plan.md) · [ADR-0894](snapshot/adr/0894-link-native-services-through-a-small-c-abi.md)

Set `JAVA_HOME`, `LLVM_LIBRARY` and `PATH` as in the build instructions.
The release archives downloaded from the two tags matched the SHA-256
pins. Ran the link test with local archive paths.

```bash
bash compiler/runtime/test/link.sh \
    -DRPMALLOC_URL="$archives/rpmalloc-tag.tar.gz" \
    -DLIBUV_URL="$archives/libuv-tag.tar.gz"
./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true --continue \
    :compiler:test --rerun :compiler:javadoc :build-logic:test --rerun :checkMarkdown :checkLicenses
```

The test compiles `WalaMainTest$Example.run(II)I` and links its object
to the C17 host. Inputs `5 4` and `-1 4` returned 7 and 5. A zero
divisor returned status 2. Missing, malformed and out-of-range inputs
returned 1. All failures left stdout empty. The README's Score example
gave 162 and Lottie scaling gave 123 for `255 123`. All four compiler
and 502 build-logic tests passed without skips, along with Javadoc,
Markdown and licence checks.

The [native tests](../compiler/runtime/test/runtime_test.c) check the
64-bit frame layout, separate worker thread, nested launch rejection,
repeat initialization, byte budget, overflow, zero filling and shutdown.
Collection preserved a rooted cycle, reclaimed both objects after the
last root was cleared, and reclaimed 16,383 objects when a 16,384-node
chain was cut. A separate Linux x64 run compiled the runtime sources and
test with `zig cc -std=c17 -O1 -fsanitize=undefined -fsanitize-trap=undefined`
against the release archives. It passed.

For each profile, emitted a matching WALA object and configured the
runtime with `-DCMAKE_SYSTEM_NAME`, `-DCMAKE_SYSTEM_PROCESSOR` and
`-DCMAKE_C_COMPILER_TARGET`. Appended `.2.28` to both GNU Linux triples.
The build uses Zig's archiver so the archive format matches the destination.
The Windows build uses MinGW's synchronization import library and
`intsafe.h`. The macOS build supplies rpmalloc's two VM macros through
Zig's `vm_statistics.h`. Initially the host archiver and missing platform
headers and imports prevented those links.

| Platform | Result |
|---|---|
| Linux x64, GNU and musl | Native tests and both kernel status paths passed on hardware. |
| Linux ARM64, GNU and musl | Same checks passed under QEMU with a glibc 2.28 sysroot for GNU. |
| macOS ARM64 and Windows x64 | Both the test executable and host linked. No execution on those systems. |

The [subsequent managed checks](#qr-and-managed-arrays) cover generated
frames, primitive array allocation and physical runs on all six targets.
Shared heaps and Java thread semantics remain open.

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

Eight Showcase tests and four frame listener tests passed, as did
Spotless, PMD, Markdown and the three-frame module-path launch.
Ran the rebuilt Showcase JAR with the snapshot modules and all four
Linux x64 classifiers under `xvfb-run -a`. Both `--smoke linux-x64 cpu`
and `--smoke linux-x64 gpu` passed. The first presented six CPU frames.
The second used Mesa lavapipe for five Vulkan frames with no CPU fallback.

### Media and Vector build inputs

2026-12-27, Linux x64, Temurin 25.0.5.1+2, Gradle 9.9.3 and CMake 4.2.3.
[Decision](snapshot/adr/0862-native-build-tasks-consume-the-generated-configuration.md) ·
[Source caches](testing.md#media-and-vector-caches)

**Reproduced with Vector.** In an isolated project build directory,
selected cache A and built the pinned ThorVG library. Changed only the
dependency path to B. Before the change, Gradle updated `CMakeCache.txt`
to B, skipped `nativesBuild` and left B without an archive. Gradle
already tracked the directory in the configuration command arguments.
The installation task consumed neither generated file.

After the change, switched between two more fresh directories. Gradle's
`--info` output identified both changed inputs. Each selected cache
contained `stage/lib/libthorvg-1.a`. Repeating either selection unchanged
marked both tasks `UP-TO-DATE`. All 15 native target tests passed,
including both optional modules. Used a local Git source at the pinned
ThorVG commit `47658a80842f`. Inspected both ordinary and sanitizer
task inputs for Media and Vector. All four now consume both files.
Markdown, license and whitespace checks passed.

The old Vector cache rejected the Meson option `engines`. Selecting a
fresh directory with `-Pgoldberry.vector.depsDir` restored the normal
installation. Its library matched the independent build
byte for byte. Gradle's `--offline` applies to Gradle dependencies.
The CMake projects still need their pinned Git sources.

```bash
./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test --tests '*NativeTargetTest'
work=$(mktemp -d)
for dir in A A B B; do
    ./gradlew --offline --info --max-workers=1 -Pgoldberry.vector.depsDir="$work/$dir" \
        :optional:vector:nativesBuild
    test -f "$work/$dir/stage/lib/libthorvg-1.a"
done
```

This checks a dependency switch on Linux. Other targets and sanitizer
variants share the configuration code. Their builds were not repeated.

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

Passed 301 plugin tests and 503 build-logic tests. Thirty-eight
conditional plugin checks skipped. Plugin validation and Javadoc
passed. The module-path launch painted three CPU frames.
The Markdown and staged whitespace checks passed.

**Open.** Confirm both manylinux architectures and the full Qodana scan
on a fresh hosted run. This Mac has no Docker runtime for those images.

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

### Repository benchmarks in December

2026-12-27–28, Linux x64 i7-4790K, Temurin 25.0.5.1+2, Gradle 9.9.3.
The Gradle suites had no saved matching
baseline for most workloads.

```bash
opts=(--offline --max-workers=3 -Pgoldberry.skipNative=true
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
    -Pgoldberry.media.libdir="$PWD/optional/media/build/media-natives/linux-x64/install/lib"
    -Pgoldberry.vector.libdir="$PWD/optional/vector/build/vector-natives/linux-x64/install/lib")
./gradlew "${opts[@]}" benchmarkClasses
SDL_VIDEO_DRIVER=dummy ./gradlew "${opts[@]}" benchmark --continue
./gradlew "${opts[@]}" :core:jmh
icd=/usr/share/vulkan/icd.d/lvp_icd.json
VK_DRIVER_FILES="$icd" VK_ICD_FILENAMES="$icd" ./gradlew "${opts[@]}" \
    :optional:gpu:uploadPathProbe -q -Dgoldberry.gpu.videoDriver=offscreen
SDL_VIDEO_DRIVER=dummy ./gradlew "${opts[@]}" -Dgoldberry.native.required=true \
    -Dgoldberry.litehtml.probe.library="$probe" :optional:html:benchmark --rerun --tests '*Litehtml*'
```

Compilation passed. Of 61 benchmark tests, 56 passed in the initial
run, four required opt-in libraries and one failed. Both HTML benchmarks
passed after setting `probe` to the standalone litehtml v0.10 probe.
The Vulkan probe passed both upload checks on Mesa llvmpipe 26.0.8.
At 4K the in-place stage took 0.01 times the packed staging time.
Painting to mapped memory cost at most 0.7% more.

The first JMH fork measured 0.939 ± 0.973 µs per cascade resolution.
Two more invocations of `:core:jmh --rerun` measured 0.716 ± 0.017
and 0.827 ± 0.378 µs. The [guide example](../book/src/performance/measuring.md#jmh-on-core)
uses a different run with no machine details. It is insufficient
to establish a regression here.

**Media failure.** [PlaneCopyBenchmark](../optional/media/src/benchmark/java/dev/goldberry/media/engine/PlaneCopyBenchmark.java)
copied NV12, I420, P010 and I010 in 2.74, 2.59, 4.55 and 5.48 ms
respectively at 3840×2160. Its next call asked for an I420A plane
copy. [FrameQueue](../optional/media/src/main/java/dev/goldberry/media/engine/FrameQueue.java)
chooses a converted slot for alpha, so `Slot.copyPlanes` rejected the
picture. A separate JDK 25 harness reused the benchmark's frame
generator, five warmups and 30 samples. Calling `YuvConverter.toBgra`
on the tight I420A frame took 7.857 ms at the median. The
[repaired benchmark](#4k-media-frame-preparation) now covers that case.

### Repository benchmark repeat

2026-12-28, Linux x64, JDK 25. All **62 benchmark tests passed**
with no skips. The [earlier run](#repository-benchmarks-in-december)
had one Media failure. This run includes the repaired alpha case and
both HTML probes. Concurrent checks and the dummy display make this a
functional comparison. Use the dedicated traces for timing.

Use the options and litehtml library above.

```bash
SDL_VIDEO_DRIVER=dummy SDL_AUDIO_DRIVER=dummy \
    ./gradlew "${opts[@]}" -Dgoldberry.native.required=true \
    -Dgoldberry.litehtml.probe.library="$probe" benchmark --rerun --continue
```

The XML reports contained seven Core, 18 Showcase, four native
bindings, 12 Weaver, seven HTML, two Media and 12 Widgets cases.
The separate GPU upload probe and JMH results above were not repeated.

### 4K media frame preparation

2026-12-28, Linux x64 i7-4790K shared desktop, Temurin 25.0.5.1+2,
Gradle 9.9.3, installed `libgoldberry-media.so`. Used the
[options above](#repository-benchmarks-in-december) without the Vector library.

```bash
SDL_VIDEO_DRIVER=dummy ./gradlew "${opts[@]}" :optional:media:test \
    --tests '*FrameQueueTest' --tests '*YuvConverterTest' :optional:media:benchmark --rerun
./gradlew "${opts[@]}" :optional:media:spotlessJavaCheck
```

Formatting, all 79 tests and both benchmarks passed with no skips. The queue test
now checks that requesting planes for I420A yields a converted slot.
The benchmark follows that choice and times libyuv conversion for
every format. Only opaque formats have plane copies to compare.
The [full Media checks](media-frame-checks.md) also cover the installed
providers, no-GPU class path, classifier JAR and two offscreen drivers.

| 3840×2160 format | Tight copy (ms) | 32-byte row padding (ms) | BGRA conversion (ms) |
|---|---:|---:|---:|
| NV12 | 2.43 | 3.28 | 10.91 |
| I420 | 3.39 | 3.70 | 9.38 |
| P010 | 7.04 | 6.35 | 11.87 |
| I010 | 7.18 | 7.02 | 10.40 |
| I420A | — | — | 11.83 |

Each cell gives the upper median of 30 timings after five warmups.
These timings cover preparation alone. The earlier standalone I420A
measurement had no paired run here.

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
| Java-only | [Linux](../.github/workflows/linux.yml) | Build, licences and Markdown, then woven tests and aggregate coverage |
| Per-platform | [Linux](../.github/workflows/linux.yml), [macOS](../.github/workflows/macos.yml), [Windows](../.github/workflows/windows.yml) | Native build and verification, ABI probes, widget and raster tests. Linux verifies WebView pages on Xvfb, Wayland through Weston and GPU on lavapipe. macOS runs Metal GPU and DMG tests. Windows runs the live tray suite and builds an MSI with WiX. |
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

### Linux PipeWire headers

Rechecked on `a985f80a` with the PipeWire changes, JDK 25 and the
offline Gradle cache. All 514 build-logic tests, 29 focused native
tests and the Markdown check passed.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown \
    :native:libgoldberry:test --tests '*PipeWireHeadersTest' --tests '*SdlPatchTest' \
    --tests '*PlatformIntegrationBuildTest'
```

2026-12-26, Ubuntu 26.04 x64, `ed13dab1` with local changes, Temurin 25
and Gradle 9.9.3. The system runtime was installed. The default
`pkg-config` search missed the locally unpacked development packages.
With `PKG_CONFIG_PATH` unset, the toolchain check failed as expected and
printed both `sudo apt install libpipewire-0.3-dev` and the local path hint.
Adding the directory containing both `.pc` files exposed PipeWire 1.6.2
and SPA. SDL enabled both [required drivers](../book/src/adr/0724-linux-builds-pipewire-in-and-patches-sdl-s-pipewire-camera.md).

```sh
pkg-config --modversion libpipewire-0.3
./gradlew :native:libgoldberry:checkToolchain
./gradlew -p tooling/build-logic test
./gradlew -Pgoldberry.skipNative=true build checkLicenses checkMarkdown
./gradlew -Pgoldberry.skipNative=true :native:libgoldberry:test \
    --tests '*PipeWireHeadersTest' --tests '*SdlPatchTest' --tests '*PlatformIntegrationBuildTest'
./gradlew :native:libgoldberry:cmakeBuild
VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json \
    ./gradlew build checkMarkdown -Pgoldberry.gpu.videoDriver=offscreen
```

The toolchain check, 513 build-logic tests, Java-only build, license and
Markdown checks passed. The Java-only build skipped renderer tests.
All 29 focused tests passed with the SDL sources present. The cache moved
from `natives/` still referenced the old absolute paths. After moving that
cache aside, a fresh native build produced both Linux shared libraries.

Without a display, six GPU tests failed to initialize SDL. The full build
passed with offscreen video and Mesa lavapipe. The optional GPU suite
reported 186 successful tests, one aborted and zero failures. Live camera
and microphone checks and tests requiring separate Media or Vector
libraries were skipped. The toolchain also reported missing optional
headers for KMS/DRM, device hotplug and X11 input methods.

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

### Gradle compiler settings

2026-12-29, Linux x64, Temurin 25.0.5.1, Gradle 9.9.3, private Gradle
cache. Tested the [optional compiler block](snapshot/goldberry-gradle-plugin.md#goldberry-settings)
in Groovy and Kotlin. Used a temporary Maven repository with the local
plugin and weaver, cached 2026.4-SNAPSHOT toolkit and all four classifiers.
TestKit used a read-only copy of the Gradle dependency cache.

```sh
./gradlew --offline -Pgoldberry.skipNative=true -Dmaven.repo.local="$repo" \
    :native:gradle-plugin:publishToMavenLocal
./gradlew --offline -Pgoldberry.skipNative=true --max-workers=4 \
    -Pgoldberry.consumer.repository="$repo" -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.portableRepository="$repo" :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:jar \
    :native:gradle-plugin:javadoc :build-logic:test checkMarkdown --continue
./gradlew --offline -Pgoldberry.skipNative=true :example:run -Pgoldberry.example.frames=3 \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so" \
    -Dgoldberry.backend.videoDriver=dummy
```

**Results.** Passed 241 plugin tests and 503 build-logic tests, plugin
validation, Javadoc and Markdown. Six conditional plugin checks skipped
the macOS and Windows installers, two Portal checks, the release ZIPs
and the full native metadata rebuild. The host smoke check below covers
a real executable. Live hosted dispatch remains [open](#gradle-application-and-ide-plugin-acceptance).

The first source archive retained an empty directory. Removed it,
ran `:native:gradle-plugin:sourcesJar --rerun` and repeated the local
plugin publication. Inspected all three JARs in both locations for
`CompilerOptions` and the absence of the old cross-compilation package.
The remaining workflows parsed and their local references resolved.

**Host build.** Used GraalVM CE 25.4.4.1.1 with a temporary copy of the
[Groovy Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md).
Set `compiler.type = "graalvm"`, `compiler.targets = ["windows-x64"]`
and `compiler.nativeImageArgs = ["-Ob", "--parallelism=4", "-J-Xmx4g"]`.
Ran twice from the repository root.

```sh
./gradlew --offline -p "$counter" -Pgoldberry.repository="$repo" \
    -Pgoldberry.version=2026.4-SNAPSHOT --configuration-cache nativeRun --args=--smoke
```

The output was a Linux x86-64 ELF executable. The smoke check passed
twice. The second invocation reused the configuration cache and reported
`nativeCompile` up to date. The module-path launch painted three CPU
frames.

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

**2026-12-19 · Linux x64.** All probes ran locally.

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

### Native library descriptors

Compare the [local library](snapshot/goldberry-gradle-plugin.md#load-a-local-native-library)
and a classifier archive using one logical name. Check
the same layout on the JVM and in a moved native executable. Reject
collisions, missing files, escaping links and target mismatches. Check
other desktop loaders, installer layouts and ZIP extraction with file
modes and links. Keep build provenance separate from the runtime descriptor.

### Single plugin JAR

2026-12-29, Linux x64, Temurin 25, Gradle 9.1.0 and 9.9.3.
Used private Gradle caches and a temporary Maven repository with the
current plugin, marker, BOM and cached 2026.4-SNAPSHOT toolkit classifiers.
The repository contained no standalone weaver. Checked the Gradle 9.1.0
distribution against the [fixture checksum](../native/gradle-plugin/src/test/fixtures/native-tools/README.md).

```sh
./gradlew --offline -Pgoldberry.skipNative=true -Dmaven.repo.local="$repo" \
    :native:gradle-plugin:publishToMavenLocal :tooling:bom:publishToMavenLocal
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check \
    :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc \
    -Pgoldberry.consumer.repository="$repo" -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.portableRepository="$repo" :build-logic:test checkMarkdown
./gradlew --offline -Pgoldberry.skipNative=true :example:run -Pgoldberry.example.frames=3 \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so" \
    -Dgoldberry.backend.videoDriver=dummy
"$gradle91" --offline -p "$counter" -Pgoldberry.repository="$repo" \
    -Pgoldberry.version=2026.4-SNAPSHOT --configuration-cache \
    goldberryNativeApplicationJar run --args=--smoke
"$gradle91" --offline -p "$kotlinCounter" -Pgoldberry.repository="$repo" \
    -Pgoldberry.version=2026.4-SNAPSHOT --configuration-cache nativeRun --args=--smoke
```

Gradle 9.1.0 ran both weaving tasks in a library with no project
repositories. The Groovy Counter passed twice and reused the configuration
cache. Ran `java -jar "$plugin" "$classes"` on a copy of the compiled Counter.
`javap` confirmed that the CLI output and private native JAR implement
`BoundModel`. The JVM JAR retained the original class. The Kotlin Counter
passed the Linux x64 native smoke with `GRAALVM_HOME` set to GraalVM CE
25.4.4.1.1 and `compiler.nativeImageArgs = listOf("-Ob", "--parallelism=4", "-J-Xmx4g")`.

Passed 359 plugin and weaver tests, plugin validation, Javadoc, benchmark
compilation and Markdown. Eight focused tests passed after adding direct
class-file checks for both Counter JARs in Groovy and Kotlin.
The first build-logic run found a coverage test
that still expected only the library projects and Showcase. With the
plugin included, all 502 build-logic tests passed. The module-path launch
painted three frames. Six conditional checks skipped the two platform
installers, two Portal checks, release ZIPs and the full native metadata
rebuild. The [Portal rehearsal](#gradle-plugin-portal-rehearsal) still
requires the release inputs.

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
    :native:gradle-plugin:publishToMavenLocal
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
  Tone-mapped CPU present is within one level of the reference.
  The [HDR comparison](../optional/media/src/test/java/dev/goldberry/media/view/gpu/VideoOnGpuTest.java)
  applies a six-level channel tolerance when the difference in
  normalized light is greater than 0.004. Dark values within that
  light threshold can differ by more channel levels.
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

### Text alignment

Use the JDK 25 and local library setup in [default theme acceptance](#default-theme-acceptance).
Build the native desktop library before testing mixed-size baselines.
The Linux x64 build and classifier passed with
`./gradlew --offline :native:libgoldberry:stageHostArtifact :native:libgoldberry:nativeJarLinuxX64`.
The resulting shared library exports `YGNodeSetBaselineFunc`. Linux ARM64,
Windows x64 and macOS ARM64 builds require their platform lanes.

| Alignment check | What to verify |
|---|---|
| `LineHeightTest` | A two-line label paints the second line exactly 48 px below the first at a 48 px line height. A tighter line shares the same face and uses its own baseline. Scaling applies once to ratios and lengths. |
| `YogaMeasureTest`, `RenderTreeTest`, `ContentBoxTest` | Check the baseline callback, including failures and replacement. Align the first lines of different sizes. Resize a parent around a percentage-padded leaf and container. Compare pointer content bounds and rendered pixels to equivalent fixed insets. |
| `ButtonLabelTest`, `TextScaleLayoutTest` | Check a 48 px icon button, 160 px choice column and a 240 px multiline icon button. Keep count digits centred, wrapped choices readable and chip heights stable across selection. |
| `TextInputPreeditTest` | Place composition below the baseline. Select a 30 px value, click into the word and check the caret, including an initially empty field. |
| `StepsTest`, `FormsChapterTest`, `MarkupPreviewTest` | Centre the step label and Docs link, keep the required marker beside Palantír and separate adjacent preview controls. |

#### Alignment results on 29 December 2026

With the local properties below, run the following tasks with golden
updates disabled after reviewing the refreshed reference images.

```sh
./gradlew --offline --max-workers=3 -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$desktop" -Dgoldberry.native.required=true \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  -Dgoldberry.litehtml.probe.library="$probe" \
  :native:libgoldberry:test :core:test :widgets:test :example:test :optional:html:test \
  :optional:media:test --tests '*PicturesTest*' --tests '*GoldenTest*' \
  :optional:mic:test --tests '*GoldenTest*' :optional:camera:test --tests '*GoldenTest*' \
  :optional:vector:test --tests '*SvgViewGoldenTest*' --continue
```

Across the final suite results, 12,945 tests passed and 53 skipped.

| Suite | Passed | Skipped |
|---|---:|---|
| Desktop native bindings | 862 | 47 platform, device and desktop integration checks |
| Core | 6,432 | 4 real-driver SDL popup checks |
| Widgets | 3,474 | 0 |
| Showcase | 1,147 | 2 live capture checks |
| HTML including litehtml | 495 | 0 |
| Media, microphone, camera and vector picture tests | 32 | 0 |
| Build logic | 503 | 0 |

The message specimen needed 292 px at its natural size. Its old 260 px
viewport compressed the banners differently at 1× and 2×. After resizing
the fixture, all four message images passed the original scale tolerance.
The final rerun covered every widget test and 76 Showcase cases from
`GalleryTextScaleTest`, `ScreenPicturesTest` and `NavigationChapterTest`.
These reruns are counted only once above. The three-frame module-path
launch with `-Pgoldberry.example.screen=navigation` and SDL's dummy driver
passed. Core, widget and native Javadoc, Java formatting, Markdown and
`git diff --check` passed.

The native ABI, layout and callback tests passed. An older ABI 30 library
without the new export still opened and painted with its fallback baseline.
The local SDL build lacked the optional DRM, GBM, udev and IBus development
headers. Composition tests used routed preedit events. No physical input
method, GPU or other operating system was exercised.

The Linux x64 offscreen audit repeated 4,212 control cases. Both themes
and densities used 100%, 125% and 150% text at 1×, 1.25× and 2× display
scale. No layout overruns were reported. No ink at half coverage or more
escaped the tested top, bottom and right edges of the 3,744 controls
without deliberate outer selection strokes. All 468 chip pairs retained
their label position and size through selection. In the stock 48 ms
specimen, the unit and number were within 0.46 logical pixels at both
100% and 150% text at 1× and 2×. Percentage padding and equivalent
fixed padding painted the same pixels.

A separate JUnit launcher with
`-Dgoldberry.native.library=/nonexistent/libgoldberry.so` ran 24 tests
and skipped 72 renderer cases across the line, render tree, content box,
button, scaled control, input and step suites.

### Default theme acceptance

The [theme review](goldberry-default-theme-design-review.md#implementation)
covers the two Nord themes on Linux x64 with JDK 25, the local CPU renderer
and the bundled Inter and JetBrains Mono font book. Use the installed
libraries from a matching desktop build. Omit `-Dgoldberry.golden.update=true`
on verification runs. Use it only when retaking affected reference images.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
desktop="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/optional/media/build/media-natives/linux-x64/install/lib"
vector="$PWD/optional/vector/build/vector-natives/linux-x64/install/lib"
probe="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so"
./gradlew --offline --max-workers=3 -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$desktop" -Dgoldberry.native.required=true \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  -Dgoldberry.litehtml.probe.library="$probe" \
  :core:test :widgets:test :optional:html:test :example:test :build-logic:test \
  :core:spotlessJavaCheck :widgets:spotlessJavaCheck :example:spotlessJavaCheck \
  :widgets:javadoc checkMarkdown --continue
./gradlew --offline -Pgoldberry.skipNative=true -Dgoldberry.native.library="$desktop" \
  :example:run -Pgoldberry.example.screen=journey -Pgoldberry.example.frames=3 \
  -Dgoldberry.backend.videoDriver=dummy
```

| Check | Acceptance |
|---|---|
| `ContrastTest`, `BackdropContrastTest` | Check token pairs and sample rendered backgrounds separately. Normal labels on five surfaces, including the pressed link and outlined variants, need 4.5:1. |
| `ComposedThemeTest`, `LegendIsolationTest`, `TimePickerPopupTest` | Resolve the mounted controls, route pointer clicks and hover, and open the time popup with Alt+Down. Confirm that the inner ring moves between selected wheels. Check required state marks at 3:1. |
| `ButtonLabelTest`, `OverflowWatchTest`, `TextScaleAuditTest` | Constrain the action to 160 px, check its full name, one-line flow, icon and multiline final measure. Detect a centred overrun on either edge. Keep intentional clipping and decoration exempt. |
| `FieldGeometryTest` | Compare accented and Cyrillic ink with a taller control at 150%. Check first baselines within one logical pixel at 100%, 125% and 150% in both densities, including a 1.25× display spot check. |
| `GalleryTextScaleTest` | Compare 100% and 150% layouts with the font book. Sweep every chapter in dark regular and repeat Buttons, Forms, Collections and Journey in the other theme and density combinations. |
| `JourneyChapterTest`, `ScreenPicturesTest`, `BookPicturesTest` | Check filter and selection, validation, save and discard. Inspect the working screens at 1× and guide pictures at 2×. The faster gallery goldens use one font for most chapters and cannot assess the whole type scale. |
| `ShowcaseCardTest` | Resolve a stock example with the application styles in both themes. Check that its opaque fill differs from the canvas, the edge is visible and the card has no resting shadow. |

Review the [dark](../widgets/src/test/resources/golden/control-surfaces-dark.png)
and [light](../widgets/src/test/resources/golden/control-surfaces-light.png)
surfaces and [three workflows](snapshot/guide/default-theme.md#journey-planner).
Compare default and ghost buttons, the off rail, selected chip, tab,
table header, editor edges and modal. Matching image bytes alone cannot
establish visual quality.

#### Linux x64 results on 29 December 2026

The normal comparison run after the picture refresh passed 12,030 tests
with six skips and no failures. Markdown, Java formatting, widget Javadoc
and `git diff --check` passed.

| Suite | Passed | Skipped |
|---|---:|---|
| Core | 6,426 | 4 real-driver SDL popup checks |
| Widgets | 3,463 | 0 |
| Showcase | 1,144 | 2 live camera and microphone checks |
| HTML including litehtml | 495 | 0 |
| Build logic | 502 | 0 |

The renderer exposed two additional regressions during review. A pressed
unselected segment measured 3.81:1 on the new dark plate. It now uses
the darker ink wash. The 91 focused theme, contrast and segmented-control
cases passed with the new pressed-state test. Two Diagnostics groups swapped columns between
1× and 2× when their first cards tied in height. Presenting the timing
cards together fixed the order. The scale tolerance and the gallery's
empty overrun exception list are unchanged.

Reviewed the paired surface renders, Buttons and Collections, the form
baselines and errors, the action row, and the three Journey screens.
The Leagues header now fits, the table body has one frame, and the save
dialog separates Cancel, outlined Discard and primary Save. The dummy
video launch painted three CPU frames. The [litehtml probe](../tooling/tools/litehtml-probe/README.md)
used the existing v0.10 build.

With `-Dgoldberry.native.library=/nonexistent/libgoldberry.so`, the widget
filters `*ButtonLabelTest*`, `*ComposedThemeTest*`, `*TimePickerPopupTest*`,
`*FieldGeometryTest*`, `*LegendIsolationTest*` and `*DialogSessionTest*`
ran four resolver cases and skipped 28 renderer cases. No physical desktop,
GPU or cross-platform visual approval was performed.

#### Showcase card follow-up

The gallery now inherits the stock card fill, edge and padding. The
1200 × 900 offscreen Buttons screen reported no overruns before or after
clicking **Show notes** in either theme. Reviewed the refreshed
[dark](../book/src/images/screen-buttons-dark.webp) and
[light](../book/src/images/screen-buttons-light.webp) captures along with
Forms, Panels and Collections. The picture refresh and text-scale run
passed 120 cases. Regenerated the search index for the new card order
with `:example:test --tests '*SearchIndexTest*' -Dgoldberry.golden.update=true`.
With updates off, `:example:test` passed 1,146 tests, including both
`ShowcaseCardTest.visibleAtRest` cases. Two live capture tests skipped.
The module-path launch above also painted three frames with
`-Pgoldberry.example.screen=buttons`. Showcase formatting, build logic
and Markdown checks passed.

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
