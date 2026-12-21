# ADR-0831: The Linux to Windows compiler hands checked COFF objects to a separate linker

- **Status:** Proposed. [ADR-0832](0832-gradle-links-windows-and-macos-executables-on-linux.md)
  updates the Gradle integration.
- **Date:** 2026-12-20
- **Relates to:** [Nightly measurements](0828-nightly-ce-measurements-are-candidates.md)
  and [private Linux builders](0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)

## Context

Both machines use x86-64. The Linux JDK lacks Windows filesystem and
channel implementations. It also uses a different FFM calling convention
and caches Linux separators. Replacing shared classes wholesale breaks
the compiler's own file and process operations. A successful object write
can still leave Linux code or omit the application's DLL resources.

## Decision

Limit the prototype to the pinned CE 25i6 pair. Use a private Linux
builder and the matching Windows JMODs, JNI symbol manifests and measured
C queries. Preserve Linux execution in shared filesystem and process
methods. Select Windows methods, Win64 FFM and the COFF writer for the
image. Keep temporary module patch paths out of the runtime module layer.

Use the pinned Windows `jdk.crypto.mscapi` service descriptor and
implementation. Check the target platform before removing its constraint
from the builder's private copy so Linux can resolve it. The builder
discovers services without loading the Windows DLL. Keep Linux's strong
random setting in the builder and take the image's setting and provider
order from the Windows JDK. Native Image also computes foreign call error
masks during compilation, so select the Windows layout and error capture
code together. A Win64 linker selection alone leaves out Winsock errors.

Check the object structure, symbols, relocations and unwind records.
Check foreign registrations and embedded Counter resources before
copying the object to the output directory. Check for woven models in
both the application JAR and generated Counter object. A JVM smoke
test alone can pass with runtime binding and miss an unwoven JAR.
Link separately using the target JDK, MSVC runtime and Windows SDK.
Linux LLD can consume the import libraries directly. Keep filename
aliases in a private directory because Linux library lookup is
case-sensitive. Require Windows controls and relocated applications
to pass on target systems before qualifying the route.

Package the two objects, the checker and the same application inputs in
a private ZIP. The recipient supplies the Windows JDK and development
tools. Verify the ZIP digest separately and check the objects again
before linking. Keep native control builds independent of the Linux
patches and measurement cache. Inspect and run the resulting programs
from a fresh directory.

Allow a local, private Wine container with no network for MSVC and
the Windows reference builds. Mount the JDK read-only and keep the
compiler, SDK and application out of published images. Run the resulting
executables separately without the toolchain. Require actual Windows
execution before marking the direction qualified.

## Alternatives considered

Requiring a Windows linker for the object stage would couple the first
compiler test to SDK provisioning and library distribution rights. Reporting a
successful executable build after the object pass would hide missing
link inputs and runtime checks.

## Consequences

Local inspection catches known host dependencies but cannot prove the
target ABI or application behavior. The builder depends on private
JDK and GraalVM details. Recheck them before changing versions.
The experiment covers the probe and Counter only.

[Plan](../../cross-compilation.md#windows-x64) ·
[Objects](../../verification.md#windows-x64-objects) ·
[Windows checks](../../verification.md#windows-link-and-control-kit) ·
[Provider comparison](../../verification.md#windows-provider-and-call-state) ·
[MSVC and Wine](../../verification.md#windows-msvc-link-under-wine) ·
[Linux LLD](../../verification.md#windows-link-without-docker)
