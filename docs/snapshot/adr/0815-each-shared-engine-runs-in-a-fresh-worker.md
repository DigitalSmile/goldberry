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
exit. A restart creates another process. The
[private adapter](0817-worker-control-stays-outside-the-engine.md)
checks the ABI and compiled capabilities before one-shot entry.

For packaged checks, link the private probe module and `java.base` into
a JDK 25 application image. Relaunch the same executable for each child.
The native entry point accepts only the test profiles and version queries
selected by the worker. On Apple Silicon, sign the launcher with the
hypervisor and JIT entitlements and verify them before the boot test.
Check the initial thread before loading the engine. Require explicit HVF
selection for hardware qualification.

Keep disk preparation, firmware startup and macOS first boot separate.
Build the restore tool from a revision pointing at the same QEMU sources.
Disk preparation can run on a host without a hypervisor. Preserve the
identity and recovery checkpoints when handing off the image. Check the
firmware against a pinned digest and use empty media for the VMApple check.
Lock the identity for first boot, including any reset requested by the
finalizer. Give a fresh worker the VM's own machine identity,
configuration and writable disks. Test on an independent copy when
the original must remain unbooted. Use the same explicit accelerator
for the empty-media check and the guest. Software emulation exercises
the guest boot path. HVF qualification requires the signed Mac worker.

Exit at the first reset and let the restore tool check the Data volume.
TCG reports a guest reset through the ARM Power State Coordination
Interface (PSCI). Drain the trace concurrently with the serial port and
discard register values. Record the accelerator and completion only
after the restore tool finalizes the disk. Setup and provisioning have
separate checks.

Observe the next boot on an independently copied, finalized disk.
Limit capture to the pinned firmware layout and its fallback framebuffer.
The serial port, the boot display and a running login service each
answer different questions. Require direct evidence before claiming
that a user can interact with Setup Assistant.

## Alternatives considered

Loading in the daemon would let a native exit terminate unrelated builds.
Reusing one worker would require reliable teardown and reinitialization of
global state. Invoking a developer JDK would bypass the signature and
runtime under test. Importing UTM's thread changes wholesale would replace
startup behavior that the Linux probe already exercises in Reims.
Discarding first-boot writes would lose the Data volume. A kernel
handoff alone cannot show whether the guest created it.
Preparing another image for the boot host would repeat personalization
and replace the identity under test.
A zero exit code also accompanies a normal power-off. A Data volume
can exist while its initial contents are still being copied. Neither
observation alone establishes first-boot completion.

## Consequences

Each concurrent VM costs a process. The coordinator must handle exit,
cancellation and cleanup across process boundaries. The
[packaged probe](../../../native/guest-engine/probe/README.md#run-the-packaged-worker)
checks serial replies, guest poweroff, a fresh restart and two concurrent
workers per profile. The signature belongs to the launch executable.
Any dependency relocation must finish before signing. Darwin constructor
threading and HVF need [hardware checks](../../verification.md#packaged-guest-worker).
The [restore rehearsal](../../verification.md#local-macos-image-preparation)
requires additional disk space and contact with Apple for personalization.
The [software first boot](../../verification.md#macos-first-boot-under-tcg)
can reuse a local copy of that preparation without another request.
The restore CLI is private to this experiment.
