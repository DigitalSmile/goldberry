# ADR-0817: Worker control stays outside the engine

- **Status:** Proposed
- **Date:** 2026-12-16
- **Relates to:** [ADR-0815](0815-each-shared-engine-runs-in-a-fresh-worker.md)

## Context

A native shutdown can terminate the whole process. A controller in that
process cannot reliably report its own exit. The test guests use the
serial port for both readiness and shutdown. Forwarding arbitrary serial
output as worker events would give the guest control of the protocol.

## Decision

Use a private, versioned C adapter with three functions. Check the ABI,
inspect compiled capabilities and enter one selected tool once. The
worker constructs a bounded UTF-8 argument vector from a fixed profile.
The native library owns its main loop. All arguments remain alive for
the lifetime of the worker. No QEMU structures cross the boundary.

Run the control loop in the supervisor. Give it a versioned pipe with
one job ID and independently sequenced requests and events. Inspect
capabilities before boot. Only the supervisor writes control events.
Forward diagnostics separately and close the native process on client
loss. Reap it before reporting the final status. The supervisor retains
an independent hang guard for clients that stop reading.

The test guests require a known serial reply and a clean process exit.
Cancellation discards only the owned process. The first protocol covers
the two test payloads. A guest agent must independently prove readiness
to run a build and return artifacts.

## Consequences

The supervisor can report a crash even when the native entry point never
returns. Changing the C contract requires a matching worker and a rebuilt
set of libraries. Serial readiness and compiled features cannot establish
hardware acceleration, successful OS provisioning or build support.
The [Linux job](0818-a-guest-build-uses-a-private-agent-channel.md)
has its own agent and shutdown contract. Persistent disks require recovery
checks.

[Native ABI](../../../native/guest-engine/README.md#private-worker-abi) ·
[Control records](../../../native/guest-engine/probe/README.md#control-one-test-guest) ·
[Verification](../../verification.md#guest-worker-control)
