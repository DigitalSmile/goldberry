# ADR-0818: A guest build uses a private agent channel

- **Status:** Proposed
- **Date:** 2026-12-17
- **Relates to:** [ADR-0813](0813-guest-plans-keep-host-tasks-independent.md),
  [ADR-0817](0817-worker-control-stays-outside-the-engine.md)

## Context

An engine can start before the OS has a toolchain. A guest can print
arbitrary text on its console. Both Gradle and the project Wrapper own
their own diagnostics and exit codes. A shared host checkout would let a
guest change existing build outputs.

## Decision

Use one Java agent per disposable build instance. Keep the VM console,
worker supervision and build protocol independent. For the offline Linux
probe, dedicate a virtio serial port to a single ordered job. Check the
agent version, platform and per-boot identifier before transferring files.
Run the project's own Wrapper under an unprivileged guest account.
Send the task as data, invoke the Wrapper with an argument list and
stream bounded logs. Transfer only an explicitly staged workspace and
the job's declared results. Verify paths, sizes and digests in both
directions. Publish the received directory only after the application
check, result validation and clean VM exit.

Keep the build agent and coordinator in Java 25. Source patching, package
assembly and platform qualification can use the maintainer toolchain.
Developers invoking a packaged build should have no Python prerequisite.

For the Linux counter, keep the reusable compiler image independent of
the application. Select a fixed Wrapper task and result layout for each
job. Cache the read-only initramfs by the contents of the recipe, agent,
JDK, Gradle distribution and selected system inputs. Check its digest
before reuse. Boot a fresh RAM filesystem for each job. This keeps build
outputs and the guest's Gradle state private to that job.

Exercise the native result in a clean guest. Resolve the primary library
relative to the running executable and the supporting library relative
to its caller. Check that a missing dependency breaks the call and that
restoring it recovers the application.

## Alternatives considered

A forwarded TCP listener would require a configured guest network and a
separate authentication mechanism. Parsing console lines as build events
would confuse application output with control messages. Porting every
source preparation script to Java would leave the upstream QEMU build's
Python dependency in place.

## Consequences

The [Linux job](../../../native/guest-engine/probe/README.md#run-an-offline-linux-application-job)
requires a kernel with a virtio console driver. The private pipe provides
isolation. A boot ID only correlates an instance. This protocol assumes
trusted provisioning, one job and an immutable input tree during transfer.
The [JVM job](../../verification.md#linux-guest-application-job) and
[native counter](../../verification.md#linux-native-guest-counter) use
trusted local inputs. The cache digest detects damage. It cannot
authenticate an image from an untrusted source. Other transports,
persistent guest disks and general Gradle task integration still need
separate qualification.
