# Goldberry compiler

This JDK 25 tool compiles a static Java method to a native object.
WALA reads the class hierarchy, resolves static calls and builds SSA.
The emitter maps those values and control-flow edges to LLVM 21.
The compiler selects storage from the reachable Java code. Every object
supports the same native worker entry. Self-contained kernels also link
directly without a JVM or a Goldberry runtime.

[Delivery checklist](../docs/compiler-plan.md#delivery-checklist) ·
[Compiler responsibilities](../docs/compiler-plan.md#compiler-responsibilities) ·
[Java SE 25 versus LLVM 21 and effort estimates](../docs/compiler-semantics.md) ·
[Compiler target](../docs/compiler-plan.md#target-boundary) ·
[Independent compiler reuse](../docs/compiler-reuse.md) ·
[Native runtime plan](../docs/compiler-runtime-plan.md) ·
[Production kernel checks](../docs/verification.md#qr-and-managed-arrays)

The compiler entry points remain `wala.WalaMain` and `llvm.WalaLlvm.emit`
under `dev.goldberry.compiler`. The [package map](../docs/compiler-plan.md#compiler-responsibilities)
lists the internal analysis and emission classes. Code importing WALA
helpers directly should use `wala.input` for protected fields,
`wala.analysis` for storage and liveness, and `wala.exceptions` for
handler selection and throwable types.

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

The direct function is `int32_t kernel(int32_t x, int32_t y, int32_t *result)`.
Supply a writable, aligned result slot. On success the function writes
the result and returns 0. A failure leaves the slot unchanged, including
when a helper or class initializer fails. Status 2 means division or
remainder by zero, 3 means an invalid index and 6 means a null array.

To produce a native executable with the same object, follow the
[C17 runtime instructions](runtime/README.md#build-and-run).
The worker calls `gb_managed_v1(heap, parent, x, y, result)` for every
kernel. Programs that need managed arrays, persistent class state or
exception handling import the required services and omit the direct entry.
An uncaught failure returns a [status](runtime/README.md#worker-entry)
and leaves the caller's result unchanged.
Recompile objects that imported `gb_rt_v1_*` and link them with the
[current runtime ABI](runtime/README.md#runtime-abi).

## Supported inputs

The entry takes two ints and returns an int. Helpers can pass and return
all primitive types, supported arrays, throwable references and class mirrors.
They can also return `void`. Supported operations include integer and
floating-point arithmetic, shifts, bit operations, conversions, comparisons,
branches, switches and loops. Java calls must be acyclic and
resolved. Instance methods are supported on throwable subclasses.
Volatile fields, general objects, synchronization and arbitrary library
calls remain unsupported.

All arrays have checked indexing. Arrays of `int`, `byte`, `short`, `char`
and `boolean` use one 32-bit word for the length and one per element.
Constant lengths outside loops use
bounded storage up to 16 KiB across all allocation sites, including
the lengths, when the kernel is self-contained.
Dynamic or negative lengths, allocations inside loops, larger totals
and array-returning helpers select the worker heap for the whole kernel.
Before each potential collection, generated code publishes only the
references needed on normal and exceptional paths.
[Lifetime tests](../docs/verification.md#managed-reference-lifetimes)

### Foreign downcalls

The compiler follows JDK 25 `MethodHandle.invokeExact` calls to their
linker, descriptor, symbol and library. It reads the reachable bytecode
without loading the target library on the build machine. This example
returns libpng's version through the usual two-int entry.

```java
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;

class Version {
    static int run(int x, int y) throws Throwable {
        var png = SymbolLookup.libraryLookup("libpng16.so.16", Arena.global());
        var version = Linker.nativeLinker().downcallHandle(
                png.findOrThrow("png_access_version_number"),
                FunctionDescriptor.of(ValueLayout.JAVA_INT));
        return (int) version.invokeExact();
    }
}
```

Compile `Version.run(II)I` as in [Compile a kernel](#compile-a-kernel).
By default, link the resulting object with the libraries providing its
symbols. On Linux, place `-lpng16` after `kernel.o` in the link command.
The linker must be able to resolve every required export, including
addresses acquired by a holder whose call method is never reached.
For symbols with the same name in different libraries use runtime lookup.

Append `--runtime-lookup` after the output directory to select a library
on the target. Link this object to the [worker and loader](runtime/README.md#foreign-libraries).
The host may map a literal library name to a trusted file before the first
worker starts. The runtime caches each symbol for the lifetime of its
global or confined arena.

Use fixed default-ABI descriptors with `JAVA_INT`, `JAVA_LONG`,
`JAVA_FLOAT`, `JAVA_DOUBLE` and optional void returns. The descriptor
must match the actual C function. The compiler checks the Java carriers
against that descriptor. Unbound handles take the symbol's
`MemorySegment` first. Supported inputs include literal names, a
single literal passed to `Path.of`, static final handles, optional
lookups and the [Goldberry holder pattern](src/test/java/dev/goldberry/compiler/runtime/ForeignCalls.java).
Include the referenced holder classes and `Downcalls` in the input.

An address can identify a function. General segment data access,
pointer arguments and results, structs, variadic calls, linker options,
callbacks and runtime-computed signatures remain unsupported. Unknown
or unsafe bindings stop compilation before object creation.
[Checks and limitations](../docs/verification.md#automatic-ffm-downcalls)

### Narrow primitive values

Java helpers receive `byte`, `short`, `char` and `boolean` arguments as
32-bit operands. Field stores, array stores and declared narrow returns
apply the following rules. They also apply to integral field constants.

| Declared type | Bits retained | Value used in expressions |
|---|---|---|
| `byte` | Low 8 | Signed |
| `short` | Low 16 | Signed |
| `char` | Low 16 | Unsigned |
| `boolean` | Low 1 | 0 or 1 |

For example, a bytecode store of 2 in a boolean array reads back as 0.
This applies to both bounded and managed arrays. Rebuild the C runtime
before linking managed code that allocates boolean, short or char arrays.
[Worker example](src/test/java/dev/goldberry/compiler/runtime/NarrowValues.java) ·
[Hardware checks](../docs/verification.md#narrow-primitive-values)

### Floating-point values

Use `float` and `double` in expressions, helpers, static fields and
throwable fields. The entry convention stays the same. This example
accepts two floats as raw bits and returns the bits of their quotient.

```java
class Quotient {
    static int run(int left, int right) {
        float a = Float.intBitsToFloat(left);
        float b = Float.intBitsToFloat(right);
        return Float.floatToRawIntBits(a / b);
    }
}
```

Division by zero produces infinity or NaN. Remainder follows Java `%`.
Each operation rounds at its own precision. Use `Math.fma` to request a
single rounding. Conversions to int and long truncate toward zero, map
NaN to zero and saturate at the limits. Raw bit conversions preserve
quiet NaN payloads. The ordinary `floatToIntBits` and `doubleToLongBits`
methods canonicalize NaNs. The compiler also follows JDK bodies for
`compare`, `min`, `max`, `abs`, `signum` and `copySign`. Target assertions
are disabled by default.

For standalone kernels using remainder or fused multiply-add, link the
platform math library. On Linux and macOS place `-lm` after `kernel.o`.
The Windows target uses the Universal CRT for fused operations.
The [CMake host](runtime/README.md#worker-entry) handles these dependencies.
Floating-point arrays and general math library coverage remain open.
[HotSpot and hardware comparisons](../docs/verification.md#floating-point-values)

### Copying and cloning arrays

`System.arraycopy` handles overlapping ranges in either direction.
The direct entry remains available for bounded copies between matching
primitive kinds when the compiler proves the destination is private.
Other copies and array `clone()` use the [worker](runtime/README.md#managed-arrays).

The worker also supports arrays of throwable classes, `StackTraceElement[]`
and `Object[]` containing managed references. A clone has a new identity
and the same runtime component type as its source. It shares the referenced
children. Stores check the actual component type even through a wider
variable. A checked copy stops at the first incompatible element and
throws `ArrayStoreException`, leaving the successful prefix in place.
Null, primitive kind and range failures leave the destination unchanged.

String literals and class metadata have no managed object header
and cannot occupy traced slots. General object cloning, other primitive
array kinds and multidimensional allocation remain outside the subset.
[Execution examples](src/test/java/dev/goldberry/compiler/runtime/ArrayCopies.java) ·
[Hardware checks](../docs/verification.md#array-copy-and-clone)

### Static JDK calls

The JDK 25 running the compiler supplies the target `java.base` bytecode.
Select an application method as the entry. For example, this class can
replace `Score` in the [build example](#compile-a-kernel).

```java
class Score {
    static int run(int x, int distance) {
        return Integer.rotateLeft(x, distance);
    }
}
```

The compiler follows static calls and initializes the declaring classes
on first use. It compiles the original JDK bodies, including helpers
such as the comparison inside `Integer.compareUnsigned`. A JDK initializer
can look up a primitive class by literal name. JDK factories returning
general objects and arbitrary native calls remain unsupported. A method can
also fail compilation because of a dependency in its initializer.
The generated object needs no JDK native libraries.
[Graph and execution checks](../docs/verification.md#static-jdk-calls)

### Class mirrors

A class literal produces a stable `Class` reference without running the
named class's initializer. This works for application and `java.base` types,
all eight primitives, `void` and multidimensional array literals.
For example, `int[][].class.getComponentType() == int[].class` is true.
The [allocation limits](#copying-and-cloning-arrays) still apply to array values.

On the worker, `Object.getClass()` recovers the concrete class of a managed
array, throwable or stack trace element, even through a wider variable.
It also works on text, classes and modules. Compare mirrors with `==` or
`equals`. The compiler supports these queries.

| Query | Result |
|---|---|
| `getName`, `getTypeName`, `descriptorString` | Java class name, readable type name and JVM descriptor |
| `getSuperclass`, `getComponentType`, `componentType` | Another canonical mirror, or null when absent |
| `isPrimitive`, `isArray`, `isInterface` | Class kind, including primitive `void` |
| `isInstance`, `isAssignableFrom` | Runtime membership and assignment compatibility, including interfaces and array covariance |
| `getModule`, `getClassLoader` | The defining module and loader identity, inherited from the element type for arrays |

The bootstrap loader is null and its module is `java.base`. Application
classes share an opaque loader and an unnamed module. A module exposes
`getName` and `getClassLoader`. Custom loaders, lookup by name and
reflective invocation remain outside the subset.
[Example](src/test/java/dev/goldberry/compiler/runtime/ClassMirrors.java) ·
[Hardware checks](../docs/verification.md#class-mirrors)

## Class state and exceptions

Managed kernels keep static fields and initialization state across
successive workers in the [same application](runtime/README.md#embedding-contract).
Each application starts fresh and admits one active worker. The compiler
selects that storage automatically for mutable statics, shared array
writes and cyclic initializers. Self-contained kernels retain private
per-call storage. Initializers run at first use. Reentry sees partial
values. In managed code an initializer failure outside the `Error`
hierarchy becomes `ExceptionInInitializerError`. Subsequent active
use raises `NoClassDefFoundError`.

The compiler handles `throw`, ordered catches, multi-catch, rethrow,
`finally` and failures at protected static reads and writes. It compiles
application exception constructors and methods, including inherited fields
and overrides. Checked exceptions, runtime exceptions and errors retain
their concrete type. Supported `Throwable` operations include messages,
causes, suppression and reading Java stack frames. Rethrowing an object
preserves its original trace. The worker prints uncaught exceptions to
stderr. Direct `kernel` callers still receive only the status.

The [example](src/test/java/dev/goldberry/compiler/runtime/ThrowableDetails.java)
uses literal messages, `String.length` and `String.equals`. General string
construction, altering stack traces and arbitrary object fields are outside
the subset. The compiler rejects a missing handler edge when it cannot
establish which locals the catch block would see.
[Worker examples](runtime/README.md#class-state-and-exceptions) ·
[Execution checks](../docs/verification.md#throwables-and-application-state)

Run `./gradlew -Pgoldberry.skipNative=true :compiler:build`. Set
`LLVM_LIBRARY` to include emission tests. The Linux x64 execution test
also needs `cc`. [Verification](../docs/verification.md#wala-compiler)

## Survey JDK dependencies

With JDK 25 run `./gradlew -Pgoldberry.skipNative=true :compiler:surveyJdk`.
The optional task reads the full Java SE reference image in the build JDK,
including modules outside the compiler target. On success
`build/reports/jdk/` under this module contains `natives.tsv` (native
declarations) and `bodies.tsv` (invocation counts, resolved native
declarations and bootstrap owners per method). Each site contributes
one occurrence, including repeats. No LLVM library is needed.
Use the reports to identify candidates for native services. They do
not establish application reachability or successful compilation.
[Survey results](../docs/verification.md#independent-compiler-reuse)
