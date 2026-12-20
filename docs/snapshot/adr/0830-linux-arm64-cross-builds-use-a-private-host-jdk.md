# ADR-0830: Linux cross-builds between ARM64 and x64 use a private host JDK

- **Status:** Proposed
- **Date:** 2026-12-20
- **Relates to:** [Nightly CE measurements](0828-nightly-ce-measurements-are-candidates.md)
  and [the Apple Silicon experiment](0827-the-macos-counter-separates-the-launcher-and-application-image.md)

## Context

GraalVM CE generates AArch64 code on x64, but the builder also executes
JDK methods and chooses a foreign-function ABI during analysis. Both Linux
architectures use epoll. They disagree on two file flags that javac inlines
in callers. In a negative control an ARM64 image with x64 method bodies
opened a symlink even when the application requested `NOFOLLOW_LINKS`.

## Decision

Build on Linux x64 or ARM64 with a task-private copy of the selected CE
JDK. Use the other architecture's verified archive only for target data
and runtime archives. Verify the platform recorded in both `java.base`
module descriptors before preparing patches.
Compile the class-file transformer and image substitutions with the host
JDK, keeping the Gradle daemon compatible with Java 17. Share the method
transformer with the Apple Silicon prototype. Use the target bodies of
the affected file operations inside the image and the original host
bodies in the builder. Select the target FFM ABI and linker explicitly.
For x64, map the application ID `linux-x64` to Native Image's
`linux-amd64`, the SysV x64 FFM linker and `x86_64-linux-gnu-gcc`.

Compare each application's C queries and input digests with the measured
target export before analysis. Keep the compiler's fallback to host
measurements disabled. Use a GNU cross compiler with glibc and zlib,
embed the matching classifier, inspect the ELF and label the result
`linked`. Run the executable separately.

## Alternatives considered

Replacing `UnixConstants` alone misses the callers that contain literal
flag values. Replacing all of `java.base` exposes the host builder to
target-specific behavior. Copying target tools into the host's installed
JDK would affect unrelated projects and concurrent builds.

## Consequences

The experiment uses additional scratch space and depends on private
GraalVM details. Limit both directions to the initial CE 25i6 pair and
embedded classifiers. Recheck the affected methods and compiler assumptions
before accepting another release. Emulation provides a regression check.
Physical hardware, page sizes and deployment floors need separate evidence.

[Plan](../../cross-compilation.md#linux-arm64) ·
[ARM64 target](../../verification.md#linux-arm64-cross-build) ·
[x64 target](../../verification.md#linux-x64-cross-build)
