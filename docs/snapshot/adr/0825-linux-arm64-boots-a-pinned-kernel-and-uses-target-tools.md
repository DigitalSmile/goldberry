# ADR-0825: Linux ARM64 boots a pinned kernel and uses target tools

- **Status:** Proposed
- **Date:** 2026-12-19
- **Relates to:** [ADR-0820](0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md),
  [ADR-0822](0822-a-managed-build-runs-one-project-task-in-a-disposable-guest.md),
  [ADR-0824](0824-linux-guest-builds-check-the-staged-and-returned-elf-files.md)

## Context

An x64 compiler and the host's resolved native artifacts cannot stand in
for ARM64 inputs. Emulating ARM64 also changes how long device discovery
takes. An ordinary firmware boot can exhaust the guest's device timeout
before Ubuntu finds the boot partitions.

## Decision

Boot the pinned Ubuntu Minimal ARM64 image with its matching kernel on
QEMU's `virt` machine. Pass the boot UUID and device timeouts on the
kernel command line. Verify the kernel alongside the base and disk on
reuse. Prepare a private archive from ARM64 GraalVM, verified target
packages, the agent and the project's cached Wrapper distribution.
Leave the installed host compiler and the guest's system loader alone.

Run a project-selected task with an explicit workspace. The guest
announces its own JVM architecture. Check that identity before sending
sources, then match the job, target and task in its receipt. Check ELF
machine IDs and loader names against the requested guest.

## Consequences

Changing the kernel, compiler or agent changes the image identity.
Application changes reuse the disk. ARM64 builds supply their own
offline dependencies until the automatic repository can resolve target
variants independently of the host. Other accelerators and host
architectures require separate qualification.

[Guide](../goldberry-gradle-plugin.md#build-in-a-linux-arm64-guest) ·
[Verification](../../verification.md#linux-arm64-guest-builds)
