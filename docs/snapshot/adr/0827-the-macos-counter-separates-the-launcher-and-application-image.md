# ADR-0827: The macOS counter separates the launcher and application image

- **Status:** Proposed
- **Date:** 2026-12-19
- **Relates to:** [Counter prototype](../../../native/macos-cross/README.md)

## Context

LLVM can emit an ARM64 Mach-O object on Linux. Native Image also resolves
platform JDK classes and builds the application's initial heap before
linking. A Linux builder can fail during that step even with target native
libraries available. Goldberry needs target-correct FFM calls and macOS
expects its UI on the initial thread.

## Decision

Keep the experiment separate from the Gradle plugin. Compile a minimal
launcher on Linux and forward its arguments directly to the shared
image's `run_main` on the original thread. Build the application library
with GraalVM on the target and use its platform linker. Package the same
woven modules and native classifier for a JVM launch. Keep the direct
cross-build probe independent of both packages.

Use a single installed GraalVM JDK for the Mac build and ABI export.
Resolve `native-image` through `GRAALVM_HOME`, `JAVA_HOME` and then `PATH`.
Take `javac` and `javap` from the same JDK to avoid mixing toolchains.
Keep provisioning outside the script so builds can run offline. Check
the Showcase CI compiler release only when explicitly requested for an
app build. A JDK 25 version alone does not identify
support for unbound FFM downcalls in build-time initializers. Check the
compiler's dispatch method when available.

The separate Linux experiment emits a relocatable application object
in executable mode. Its `_main` lets the Mac linker build a single
program without a second application library. Keep that link check
independent of execution and of the shared-image control above.
Compare the JDK, compiler and SubstrateVM source revisions of the
Community JDK 25 pair. A release number can hide different inputs,
while a change to archive packaging can leave every input unchanged.
Have the Mac exporter fingerprint the target files and generated C.
Compare the measured files, C source, keys and repetition counts in a
private preflight. A legacy export can only identify the original
measurements and archive and lacks the C source comparison.
Forbid fallback to the host compiler. Patch the writer and calling
convention in a disposable builder. Let the image select Darwin file
and channel providers. The host
JVM keeps its own filesystem and foreign linker. Initialize Goldberry
downcall holders at run time in this experiment because the builder cannot
ask x64 HotSpot to create an ARM64 stub.

Apply the same separation to JDK file and socket operations. Select the
matching Mac JMOD method body when javac has inlined different integer
constants in the common Unix filesystem code or socket option table.
Only the image sees macOS and AArch64 through the JDK platform queries.
Keep the compiler's Linux file dispatcher and route the image to the
Darwin entry points. Verify static JNI references against the target
manifests before handing off the object.

Use the Apple Silicon page size of 16 KiB for both the image layout
and the object sections. Add the macOS 14 deployment command in checked
header padding before recording the object digest. Keep all file offsets
stable. Check the linked heap's address, file offset and size against
the same page size before offering an explicit smoke run. Keep the link
output inert. Preserve quarantine information on one private copy and
recheck its digest, architecture, signature and dependencies before each
launch. Reuse that file so the user can review the same executable
across [launch attempts](../../verification.md#apple-silicon-launch-retry).
Give each process fresh working, home and temporary directories. Check
file semantics before Goldberry extracts its dylib and require the
offscreen interaction to pass before opening the window.

Keep the Apple linker as a control. For the independent Linux link,
use the target JDK as the sole source of static archives and evidence
for system library imports. Build temporary text stubs from the
two-level bindings in specific clients of the measured JDK. Each binding
identifies a library as well as a symbol. Exclude weak and flat lookups.
Reject conflicts and fail on missing symbols. Limit the linker to the
explicit inputs and strip temporary debug paths. Probe the Darwin
driver options because the ELF driver can report the same LLVM version.
Check the final library ordinals, chained imports and ad hoc signature page hashes before
offering the executable for a separate Mac run.

## Alternatives considered

Changing the linker alone cannot fix JDK class resolution during analysis.
A JVM-only kit would leave the Native Image entry point untested.
Overriding the foreign ABI process-wide also changes the host VM's native
calls. That approach crashed the x64 builder during class initialization.
Replacing `UnixConstants` alone leaves the host values embedded in its
callers. Linux's append flag has the same value as Darwin's truncate flag.

Assigning every missing name to libSystem or permitting dynamic lookup
would conceal missing providers. A general SDK would supply far more
interfaces than this experiment requires and introduce distinct licensing
and provisioning requirements.

## Consequences

The Linux control can check the entry point and movable library layout.
Only a Mac can qualify this prototype's AppKit launch, native FFM calls
and signing. The experiment adds no target to the published build plugin.
The private patches depend on JDK and compiler internals. Recheck the
method descriptors and the generated C queries when changing either.
The [compiler comparison](../../verification.md#macos-toolchain-drift)
found identical Java method selections with different C queries.
Run [local runtime inspection](../../verification.md#local-runtime-drift-inspection)
before releasing the object to either linker. Compare the patched method
bodies against both JDKs, inspect compiled substitutions and check the
analysis results, heap types and code emitted for critical operations.
The same integer may mean append or truncate on different systems.
Check its use at the branch that consumes it. Fail if a required pattern
cannot be verified. This inspection covers selected operations. It cannot
establish the correctness of every method or value in the initial heap.
The observed system imports cover a limited set of clients. They cannot
establish symbol availability on every macOS release. Local signature
hash checks cannot establish Gatekeeper acceptance or publisher identity.
