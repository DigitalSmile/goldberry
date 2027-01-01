# Goldberry compiler

This JDK 25 tool compiles a static Java method to a native object.
WALA reads the class hierarchy, resolves static calls and builds SSA.
The emitter maps those values and control-flow edges to LLVM 21.
The object has no dependency on a JVM or a Goldberry runtime.

[Implementation plan](../docs/compiler-plan.md) ·
[Native runtime plan](../docs/compiler-runtime-plan.md) ·
[Production kernel checks](../docs/verification.md#production-kernel-baseline)

## Compile a kernel

From the repository root on Linux x64, set `JAVA_HOME` to a JDK 25
installation and `LLVM_LIBRARY` to a trusted LLVM 21 shared library.

```bash
set -eu
work=$(mktemp -d)
echo 'class Score { static int run(int x, int y) { return x * 31 + y; } }' > "$work/Score.java"
"$JAVA_HOME/bin/javac" --release 25 "$work/Score.java"
./gradlew -Pgoldberry.skipNative=true :compiler:walaOnlyCompile \
    --args="x86_64-linux-gnu Score.run(II)I $work/Score.class $work/out"
cc -shared -nostdlib -Wl,-z,defs "$work/out/kernel.o" -o "$work/score.so"
```

The input can be a trusted class file, directory or ordinary JAR.
Use a fresh output directory. Link `kernel.o` with the calling program
or expose it as a shared library as above.

The exported function is `int32_t kernel(int32_t x, int32_t y, int32_t *result)`.
Supply a writable, aligned result slot. On success the function writes
the result and returns 0. Division or remainder by zero returns 2 and
leaves the slot unchanged, including when a helper fails.

To produce a native executable with the same object, follow the
[C17 runtime instructions](runtime/README.md#build-and-run). The host uses
a libuv worker and a private rpmalloc heap. Generated code currently
uses only the scalar entry.

## Supported inputs

The entry takes two ints and returns an int. Helpers can use int and
long parameters and results. Supported operations include integer
arithmetic, shifts, bit operations, narrowing conversions, comparisons,
branches, switches and loops. Calls must be static, acyclic and resolved
in the application. Unsupported operations stop compilation. Fields,
class initialization, objects, exception handlers, synchronization and
library calls remain outside the subset.

Run `./gradlew -Pgoldberry.skipNative=true :compiler:build`. Set
`LLVM_LIBRARY` to include emission tests. The Linux x64 execution test
also needs `cc`. [Verification](../docs/verification.md#wala-compiler)
