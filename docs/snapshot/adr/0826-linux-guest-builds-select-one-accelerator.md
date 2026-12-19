# ADR-0826: Linux guest builds select one accelerator

- **Status:** Proposed
- **Date:** 2026-12-19
- **Relates to:** [ADR-0820](0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md),
  [ADR-0825](0825-linux-arm64-boots-a-pinned-kernel-and-uses-target-tools.md)

## Context

Matching host and guest architectures do not establish that a VM uses
hardware acceleration. The x64 worker can emulate x64, and a readable
KVM device alone cannot establish that a particular kernel will boot.

## Decision

Keep TCG as the default. Require explicit permission for every emulated
build. On Linux x64, allow projects to select KVM for x64 guests. Use a
distinct worker command for KVM so an older worker rejects the request.
Pass exactly one accelerator to QEMU for installation and execution.
Never retry a KVM failure with TCG.

Report the selection and policy before starting the worker. Record
qualification by host, target and backend. Verify provisioning, reuse,
application tests, relocation and recovery separately for each.

## Consequences

Both x64 profiles use the same image recipe and verified disk format.
A cache hit avoids provisioning. Use a fresh cache to qualify installation.
The adapter ABI is unchanged. QEMU checks KVM support when it starts.
An x64 run cannot qualify an ARM64 host or Apple Silicon.

[Guide](../goldberry-gradle-plugin.md#use-kvm-for-a-linux-x64-guest) ·
[Verification](../../verification.md#linux-guest-accelerators)
