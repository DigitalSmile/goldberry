# ADR-0815: Each shared engine runs in a fresh worker

- **Status:** Proposed
- **Date:** 2026-12-16
- **Relates to:** [ADR-0813](0813-guest-plans-keep-host-tasks-independent.md)

## Context

QEMU and its disk tool own process-wide state and may call `exit`. Reims
initializes thread-local state when its library loads. A long-lived Gradle
daemon may serve several applications and must survive a guest shutdown.
The UTM build changes target an older QEMU tree.

## Decision

Pin Reims as the source and UTM as the reference for a small, opt-in Meson
port. Check the patched tree before configuring. Start a fresh JDK 25
worker per invocation. Load one library and call its entry point on the same
platform thread. Keep the library and argument storage alive until process
exit. A restart creates another process. The feasibility probe uses a
private `main` export. A public worker protocol and versioned adapter
require their own contracts.

## Alternatives considered

Loading in the daemon would let a native exit terminate unrelated builds.
Reusing one worker would require reliable teardown and reinitialization of
global state. Importing UTM's thread changes wholesale would replace
startup behavior that the Linux probe already exercises in Reims.

## Consequences

Each concurrent VM costs a process. The coordinator must handle exit,
cancellation and cleanup across process boundaries. The
[probe](../../../native/guest-engine/probe/README.md) checks serial replies,
guest poweroff, a fresh restart and two concurrent workers under TCG.
Darwin constructor threading, HVF entitlements and the Ambrosia boot remain
[separate checks](../../verification.md#managed-guest-toolchain-and-engine).
