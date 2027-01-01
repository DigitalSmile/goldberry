# ADR-0897 — Managed classes live on the worker

## Status

Accepted on 2027-01-01. Supersedes the invocation lifetime in
[ADR-0896](0896-kernels-own-their-initialization-state.md) for managed programs.
[ADR-0898](0898-applications-own-state-and-java-failures.md) supersedes
the worker lifetime and fixed set of throwable types.

## Context

Repeated Java calls observe static writes and the outcome of earlier
initialization. An exception may also carry the only remaining reference
to an object through a cleanup path. A status code can describe a failure
to a native caller but cannot establish throwable identity in a handler.

## Decision

Host one compiled program on each worker. Keep its class state in a
single rooted heap object. Store references in traced slots and scalar
values and initialization markers in the payload. Record failed
initialization before returning to the active use. Drop the state root
when the worker finishes. Independent kernels keep their existing ABI.

Use the Java exception table to select the first assignable handler
at the throwing instruction. WALA supplies its incoming SSA values.
Reject a missing edge because a different predecessor may have different
locals. Protect the pending throwable and references needed by the
handler across collection. Clear the pending slot on entry to a catch.
The current single mutator needs no inter-thread handoff.

## Consequences

A fresh worker starts with fresh classes. The state consumes its heap
budget. A reserved allocation error can be reported even if that budget
is exhausted. The current throwable representation supports identity
and dispatch for a fixed set of runtime failures. Full throwable data
and shared class initialization will require further work.

[Runtime contract](../../../compiler/runtime/README.md#class-state-and-exceptions) ·
[Verification](../../verification.md#worker-state-and-exception-handling)
