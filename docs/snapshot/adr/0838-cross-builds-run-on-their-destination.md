# ADR-0838: Cross-builds run on their destination

- **Status:** Proposed
- **Date:** 2026-12-22
- **Relates to** [separate build outputs](0834-cross-compilation-shares-inputs-and-isolates-targets.md)
  and [signed route evidence](0833-stable-catalogs-require-qualified-routes.md)

## Context

An ARM64 Linux JVM can generate AMD64 Windows code or ARM64 Darwin
code. Sharing a CPU with Darwin still leaves different FFM calling
conventions, pollers and filesystem defaults. A C-locale Linux compiler
produced a working Mac image that failed to open a Unicode file.
Checking the object header alone cannot detect this failure.

## Decision

Select the Linux host architecture from the running environment and
check the matching CE modules. Keep the Windows object writer on AMD64
and the Darwin image on the Apple ARM64 ABI. Set the Unix image's
filename encoding to UTF-8 when the compiler would otherwise carry
over the Linux C locale or a Windows code page.

Use one Gradle invocation per foreign direction by default. Compile and link on
the selected host. Share a runner between Mac-origin builds and the
Mac comparison to reduce demand for Apple Silicon runners. Let the
operator choose between pinned standard ARM64 images at dispatch.
Validate the label before using it to schedule a job. The image
choice must preserve the host, targets and required controls.

Isolate tools, handoffs and upload steps per target. A failed build
must remain visible while other targets can still run. Verify the
executable hash again on the target, relocate it and exercise the
same modular application as a native control. Require identical
resolved dependencies for both builds. When a Snapshot run exists for
the selected revision, require it to succeed before resolving dependencies.
Publication can replace individual modules between builds. Keep comparing
the manifests because another publication can still change the inputs.
Share a control between builds arriving at the same destination.
Identify a handoff by its recorded host and target. The number of
successful uploads can differ from the planned matrix, and the
download action chooses its directory layout from the actual count.
Verify every available handoff and report each missing route separately.

Exercise the shared Gradle graph separately. Prepare its dependencies
once and require a single offline compile for three foreign targets,
followed by configuration-cache replay. Derive each dependency manifest
from the corresponding compiler inputs. Including sibling classifiers
would make the comparison with a single-target control fail.

Keep Counter's offscreen checks and run the real Showcase as a second
application. Require the selected native libraries and a visible
interaction. Count presentations on the actual window. GPU acceptance
requires a composite with new pixels and rejects CPU fallback. An
emulated graphics driver can exercise the API while hardware coverage
still requires a device run.

## Alternatives considered

A single Gradle invocation can build multiple targets efficiently, but
a failed shared preflight would hide results for independent toolchains.
Running only under emulation would leave platform-specific runtime
behavior untested on the destination.

## Consequences

The full matrix requires twelve cross-builds and four native controls.
One Apple Silicon allocation handles the Mac destination and up to
three outgoing routes. If no runner becomes available, all six routes
involving the Mac remain unverified. Keep the incoming artifacts so
the operator can request just the missing Mac job and its dependents
without rebuilding the other nine executables.
The default selection exercises the three Linux ARM64 routes. A single
direction can be rerun independently. The reports do not confer catalog
approval. The release checks still require the remaining application,
OS and visible interaction evidence.

[Plan](../../cross-compilation.md#linux-arm64-host) ·
[Verification](../../verification.md#cross-compilation-qualification)
