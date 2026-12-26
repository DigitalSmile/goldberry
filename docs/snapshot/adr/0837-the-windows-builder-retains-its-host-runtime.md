# ADR-0837: The Windows builder retains its host runtime

- **Status:** Proposed
- **Date:** 2026-12-22
- **Relates to** [local linking](0832-gradle-links-windows-and-macos-executables-on-linux.md)
  and [shared compilation inputs](0834-cross-compilation-shares-inputs-and-isolates-targets.md)

## Context

A Windows Native Image process needs Windows paths, file handles,
environment variables and network providers while it analyzes a Unix
application. The destination JDK uses different methods and sometimes
different class hierarchies. CE 25i6 also chooses a C compiler invocation
from the running OS and initializes the Visual C++ environment.

## Decision

Use a private Windows JDK for each target. Check the host and target
module descriptors before merging platform methods. Keep Windows
implementations available to HotSpot. Select the Unix providers, file
flags, foreign calling convention and object format in the image.
Verify the patched JVM before analyzing the application.

Native Image discovers security services from the live compiler JVM.
Changing fields in the output image happens too late to prevent Windows
JNI registrations. Supply the target JDK's provider order at startup to
the private verification and compiler JVMs. A terminating empty slot
prevents an extra host entry from remaining active. Leave the host
entropy source and the rest of the compiler's security policy intact.
Use the target's strong random settings in the application.

For Darwin, initialize `AppleProvider` and its nested `ProviderService`
at build time. Native Image can retain both through the JCE provider
cache. The pinned JDK constructs only service descriptors here. Keep
the Keychain implementations outside this initialization rule.

Initialize `sun.net.NetHooks` in the Unix application. The Windows
branch of its merged initializer skips the Unix TCP provider. Saving
that state in the image leaves both bind and connect with a null
provider. Keeping the target initializer also preserves the code
reachable after a successful bind, including virtual thread polling.

Launch the CE executable directly with a UTF-8 argument file. This
keeps the application module path out of the Windows process command
line and avoids shell expansion. Derive output names from the target.

For Linux, probe Clang and LLD with the selected sysroot and use the
Linux compiler invocation in the private builder. For macOS, stop at the
ARM64 object and use the existing Mach-O audits, linker and ad hoc
signature check. Each direction needs independent runtime evidence.

## Alternatives considered

Changing JVM properties globally would affect the compiler's own file
and network operations. A Linux VM would require a second host JDK and
would exercise the Linux compiler path.

## Consequences

The class transformations and driver layout depend on CE 25i6. A JDK
change requires reviewing those assumptions against the target JMODs.
Windows filesystems may lose Unix execute permissions during transfer.
Record the executable digest and repeat the target checks after copying.

[Plan](../../cross-compilation.md#windows-x64-host) ·
[Verification](../../verification.md#windows-host-tcp-hooks)
