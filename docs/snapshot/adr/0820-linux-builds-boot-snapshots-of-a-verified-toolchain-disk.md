# ADR-0820: Linux builds boot snapshots of a verified toolchain disk

- **Status:** Proposed
- **Date:** 2026-12-17
- **Relates to:** [ADR-0815](0815-each-shared-engine-runs-in-a-fresh-worker.md),
  [ADR-0818](0818-a-guest-build-uses-a-private-agent-channel.md)

## Context

The Linux counter can boot from a locally assembled RAM filesystem.
That depends on a host kernel with the right built-in drivers. The
managed build also needs an OS with a bootloader, its own kernel and a
repeatable way to install the build tools without sharing a checkout.

## Decision

Pin the Ubuntu Minimal x64 cloud image by dated URL, size and SHA-256.
Check Ubuntu's signed checksum list when updating the pin. Verify the
base before use and keep it read-only. Create a separate QCOW2 overlay
through the packaged image tool. Keep its relative backing reference and
digest with the prepared image.

Give the installer a NoCloud CD and a separate read-only tool archive.
The maintainer supplies trusted local tools. The guest has no external
network connection. Before publication, an unprivileged user must run
Native Image's version check and compile and execute a linked C program.
Require an explicit response on the provisioning port and a clean worker
exit. A console message or the presence of a disk alone proves neither.

Publish the directory atomically under a key covering the OS, tool
archive and recipe. Recheck the disk chain and boot a temporary snapshot
for each application job. Send the workspace through the existing agent
channel only after the agent confirms that boot's UUID.

## Consequences

Source edits reuse the prepared disk. A compiler, agent or recipe change
selects another entry. The complete cache can move as one directory.
The Ubuntu backing file must remain available for its overlays. This
private cache detects corruption and assumes a trusted owner. The tool
archive runs through a privileged installer and must come from trusted
inputs. Pinning the OS alone does not make local compiler packages
portable across distributions.

[Linux recipe](../../../native/guest-engine/probe/README.md#prepare-a-linux-x64-cloud-image)
· [Verification](../../verification.md#linux-x64-cloud-image)
