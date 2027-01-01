# ADR-0895 — Goldberry owns Java execution

## Status

Accepted on 2027-01-01 for the independent compiler. Extends
[direct WALA emission](0893-emit-llvm-directly-from-wala-ssa.md) and
[the native service ABI](0894-link-native-services-through-a-small-c-abi.md).
Extended by [class mirrors](0900-class-mirrors-belong-to-the-compiled-module.md)
and [foreign downcalls](0903-foreign-calls-keep-their-java-signature-and-library-lifetime.md).

## Context

An existing Java runtime can call a compiled function over the scalar
ABI. That arrangement leaves managed Java code, object identity, class
initialization and exception propagation with the host. The compiler
needs a path to run application and library bytecode in its own native
program without installing a JVM or delegating compilation to Native Image.

## Decision

Use WALA to analyze the selected Java program and its required target
library bodies. Apply Java semantics in Goldberry and emit LLVM IR
directly. The build JVM may supply tools and class files. The target
program uses Goldberry's runtime and explicit native services. Every
managed reference belongs to that runtime. Admit a library method only
when its initialization, dependencies, effects and failure paths are
supported. Diagnose missing capabilities without invoking a host VM.

Keep the selected application entry separate from initializer roots in
WALA's explicit call graph. Resolve a static call to its declaration and
follow the original Java body. A static field alone can require its
declaring initializer. Discover these dependencies together and run the
initializer at first active use in the target. Restricting the graph to
application classes would lose library helpers. Following every JDK
instance method would also bring in implementations of services already
owned by the runtime.

Keep native declarations visible as leaves. For example, the primitive
class lookup in a JDK initializer takes a literal primitive name. Give
each primitive a unique address in the module. Keep those addresses
separate from interned strings and collected references. This preserves
identity across workers without executing the JDK's VM bootstrap code.
Other native operations need their own implementation or a diagnostic
at the call site.

The target excludes JDK native library linkage, Java desktop APIs and
legacy compatibility. For foreign calls with known signatures generate
typed LLVM calls, including when the address is resolved at runtime.
Keep the library alive through the last use. Unsupported signatures
require a diagnostic. The compiler's use of JDK FFM to drive LLVM
ends at build time.

## Alternatives considered

HotSpot and Native Image can own an application that calls individual
LLVM functions. Both remain useful for comparison and the existing
application plugin. Neither exercises the independent compiler for the
Java methods that remain with the host. Linking stock JDK native libraries
also imports services specific to their VM. A collector or a native
calling library alone supplies only one part of that contract.

## Consequences

Goldberry owns class lifetime, dispatch, its memory model, exception and
thread services, and the ABI between compiled methods and the runtime.
Start with a known set of classes. Unseen code needs its own verification,
compilation and dispatch update path before that capability can be claimed.
The existing application packaging pipeline and the scalar ABI stay intact.

[Reuse assessment](../../compiler-reuse.md) ·
[Native call comparison](../../verification.md#native-call-options) ·
[Static JDK calls](../../verification.md#static-jdk-calls) ·
[Evidence](../../verification.md#independent-compiler-reuse)
