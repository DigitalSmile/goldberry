# ADR-0839: Direct upcalls use the destination linker

- **Status:** Proposed
- **Date:** 2026-12-22
- **Relates to** [private compilers](0837-the-windows-builder-retains-its-host-runtime.md)
  and [destination testing](0838-cross-builds-run-on-their-destination.md)

## Context

GraalVM CE 25i6 uses two inputs to compile a direct foreign callback.
Its ABI helper describes the native entry point. A linker cached in
the hosted foreign functions feature arranges the Java method handle.
Calling conventions can disagree about the carriers of a structure
passed by value. Selecting only the entry point ABI can leave the two
method types incompatible.

## Decision

Derive both choices from the same destination ABI in the private
compiler. Replace the linker lookup in the hosted feature's class
initializer and require exactly one matching factory call. Export the
selected internal linker package only to the foreign image builder
module. Leave the compiler JVM's system linker alone.

The desktop and Vector bindings normally cache unbound downcall handles
at build time. Those handles retain the builder's calling convention.
Cross-builds initialize both sets of holders on the destination while
keeping their reachability metadata. Native builds retain the original
initialization policy.

The Media JAR can be built on a different platform from every image
that consumes it. Register both widths of the VPX decoder's C `long`
arguments in the same metadata. Use the running platform's layout
when creating the actual method handles.

## Alternatives considered

Changing the system linker for the whole JVM would affect native calls
that must run on the host. Removing callback metadata would drop a
declared application requirement. A successful build of a smaller
application cannot establish coverage for other callback shapes.

## Consequences

The transformation depends on the pinned compiler's class layout and
the JDK linker factories. Recheck the four factories when adopting a
new compiler. Real callback execution on each destination remains
part of qualification.

[Plan](../../cross-compilation.md#gradle-build-flow) ·
[Verification](../../verification.md#cross-compilation-qualification)
