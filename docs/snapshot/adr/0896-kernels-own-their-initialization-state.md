# ADR-0896 — Kernels own their initialization state

## Status

Accepted on 2027-01-01. Extends [WALA emission](0893-emit-llvm-directly-from-wala-ssa.md)
and [the native ABI](0894-link-native-services-through-a-small-c-abi.md).
The invocation lifetime remains in force for independent kernels.
[Worker-owned state](0897-managed-classes-live-on-the-worker.md)
supersedes it for managed programs and extends root tracking to handlers.

## Context

An integer kernel can read tables built by a Java class initializer.
Running the initializer during compilation would execute application code
on the build JVM. Process globals would couple callers and require an
owner for synchronization, failure and shutdown.

## Decision

Give each invocation its own prepared fields, initialization state and
bounded tables. WALA discovers dependencies independently of the exported
method. Generated code marks a class started before initializing its
parents. Recursive use sees the values already written. Restrict writes
to the declaring initializer and reject shared table mutation and cycles
whose first use may depend on the inputs.

Determine storage from the reachable allocation sites. This keeps the
compiler and host from making inconsistent choices. Every object provides
one worker entry accepting the heap and the caller's root frame.
Self-contained kernels retain their direct entry. At each potential
collection point, publish the references live across that operation
and set the frame count to the number of published slots. The callee
owns its live arguments before it can collect. A static array field
serves as a root slot throughout the invocation. Both entries commit
the caller's result only on success.

## Consequences

An independent caller can run concurrently with other invocations.
Rebuilding tables on each call costs time and stack space. Persistent
Java class state and failed initialization across calls need an
application lifetime. The current liveness analysis follows normal
edges. Adding handlers requires preserving their inputs at every throw.

[Compiler plan](../../compiler-plan.md) · [Verification](../../verification.md#managed-reference-lifetimes)
