# ADR-0835: The Mac to Linux link check is independent of Native Image

- **Status:** Proposed
- **Date:** 2026-12-21
- **Relates to:** [Linux cross-builds](0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)

## Context

Apple Clang can emit AArch64 and x86-64 ELF objects on an ARM64 Mac even when
the machine has no Linux headers, startup objects or ELF linker. A
successful C link still leaves the builder's Darwin-specific JDK
providers and calling conventions to address.

## Decision

For macOS ARM64 targeting Linux ARM64 or x64, let `goldberryCrossCheck` link
a glibc and zlib probe with Apple Clang, LLVM LLD and an explicit target
sysroot. Check the resolved headers and link inputs, then apply the
Linux executable checks with LLVM's ELF reader. Keep JDK preparation
independent of these tools. Require a successful check for application
compilation.

Build with a private copy of the Mac CE JDK and the matching Linux
archive as data. Select ELF and the Linux AArch64 or System V x86-64
FFM ABI. HotSpot retains Mac filesystem and selector behavior while
the image uses Linux providers, flags and poller policy. The Linux JNI feature
needs the target SCTP classes even for a minimal application. Cover that
additional module with the pinned archive digest and check its module
descriptor. Continue checking all generated C queries against the
measured target ABI.

Bind each Linux target to its own sysroot property. Use the same target
for the probe and the compiler, including the Clang triple, JMOD platform,
inlined file flags, foreign linker and ELF interpreter. For example,
`linux-x64` uses `x86_64-linux-gnu` for Clang and `linux-amd64` for
Native Image. A single shared sysroot setting would make it ambiguous
which headers and startup objects to use when building both targets.

## Alternatives considered

An object-only test misses a wrong loader or missing runtime library.
Checking for `-lz` on the command line can miss a discarded dependency.
The probe calls `zlibVersion` and requires the shared library in the ELF.

## Consequences

The probe runs on every check, including configuration-cache reuse.
Tool changes are visible immediately. The check relies on Clang and
LLD trace formats and cannot establish Linux runtime compatibility.
The adapter also depends on internal JDK method bodies. Recheck them
when changing compiler versions, and test the linked bytes on Linux.

[Plan](../../cross-compilation.md#adding-another-host) ·
[C link](../../verification.md#mac-to-linux-arm64-link-check) ·
[ARM64 build](../../verification.md#apple-silicon-to-linux-arm64) ·
[x64 and combined builds](../../verification.md#apple-silicon-to-linux-x64)
