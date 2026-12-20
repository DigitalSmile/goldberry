# ADR-0831: The Linux to Windows build stops at a checked COFF object

- **Status:** Proposed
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

Check the object structure, symbols, relocations and unwind records.
Check foreign registrations and embedded Counter resources before
copying the object to the output directory. Leave the first link to a
Windows machine with the target JDK, MSVC and SDK. Keep the application
plugin's existing target selection until a Windows control and a
relocated application both pass.

Package the two objects, the checker and the same application inputs in
a private ZIP. The recipient supplies the Windows JDK and development
tools. Verify the ZIP digest separately and check the objects again
before linking. Keep native control builds independent of the Linux
patches and measurement cache. Inspect and run the resulting programs
from a fresh directory.

## Alternatives considered

Running a Windows linker on Linux would couple the first compiler test
to SDK provisioning and library distribution rights. Reporting a
successful executable build after the object pass would hide missing
link inputs and runtime checks.

## Consequences

Local inspection catches known host dependencies but cannot prove the
target ABI or application behavior. The builder depends on private
JDK and GraalVM details. Recheck them before changing versions.
The experiment covers the probe and Counter only.

[Plan](../../cross-compilation.md#windows-x64) ·
[Objects](../../verification.md#windows-x64-objects) ·
[Windows checks](../../verification.md#windows-link-and-control-kit)
