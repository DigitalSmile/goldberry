# ADR-0836: The Windows object writer uses the target CPU

- **Status:** Proposed
- **Date:** 2026-12-21
- **Relates to:** [Windows objects](0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)
  and [local linkers](0832-gradle-links-windows-and-macos-executables-on-linux.md)

## Context

On Linux x64 the host and Windows target have the same CPU. On Apple
Silicon, GraalVM CE 25i6 generates AMD64 code for `windows-amd64` but
its COFF writer independently reads the JVM's saved `os.arch`. The
writer rejects AArch64. The Mac JDK also caches a network interface
and searches for alternate Darwin library names.

## Decision

Select `X86_64` in the private COFF writer for the verified Windows
x64 JDK. Check the patched method before compilation and the actual
object machine, relocations and unwind records before linking.
Read the compiler host from the running JDK's module descriptor.
Retain that host's filesystem, class loading and network behavior
in HotSpot. Use the Windows JDK's methods and Win64 foreign linker in
the image. Exclude Mac-only initializers from the Windows branch.

The object check rejects known host providers in every application.
Require Windows poller and environment symbols when their callers
survive analysis. A minimal application can omit both subsystems.
Keep the checks unconditional in the standalone probe and Counter.

Use the same pinned Microsoft import archives on both hosts. Probe
the Mac toolchain by compiling a small AMD64 object and linking a PE
before preparing the application. Resolve alternate case spellings
of CRT filenames to the same regular file. Create hard links only
where the filesystem treats them as different names.

## Alternatives considered

Changing `os.arch` for the JVM would affect the host compiler and its
own foreign calls. Using a case-sensitive volume just for the linker
would require extra setup on a typical Mac.

## Consequences

The Mac route depends on private CE implementation details. Recheck the
writer and host dispatch for each compiler update. Both Unix hosts can
share Windows ABI measurements and import libraries. Their runtime
qualification and signed approvals remain separate.

[Plan](../../cross-compilation.md#windows-x64) ·
[Verification](../../verification.md#apple-silicon-to-windows-x64)
