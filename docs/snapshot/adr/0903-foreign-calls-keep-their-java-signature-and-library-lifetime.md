# ADR-0903 — Foreign calls keep their Java signature and library lifetime

## Status

Accepted on 2027-01-01. Extends [independent Java execution](0895-goldberry-owns-java-execution.md).

## Context

Goldberry and libpng both export functions taking no arguments and
returning an integer. A descriptor alone cannot select the function.
Goldberry holders keep an unbound handle in a static field and the
address in an instance field. Other code can bind the address when
creating the handle. The library on the build machine may target a
different system or be absent.

## Decision

Resolve immutable binding inputs from WALA values and field declarations.
Check each `invokeExact` descriptor against the native carriers and account
for the leading address of an unbound handle. Preserve the caller's
argument evaluation, class initialization, lookup order and failure
edges. Reject unproven bindings before emitting an object. The holder
index and generated descriptors check coverage in tests.

For fixed libraries, declare the symbol and emit a direct LLVM call.
Keep required acquisitions observable to the linker even when the program
never invokes the acquired address. For runtime selection, emit the same
call type with a pointer resolved by libuv. Share global lookups across
successive workers in one application. Confined arenas have independent
caches and reject foreign threads and stale tokens. Invalidate cached
addresses before releasing their library handles.

Publish managed roots across native calls. Keep function pointers out
of the traced slots. Preserve the [floating-point environment](0902-java-controls-the-floating-point-environment.md)
around foreign execution.

## Alternatives considered

Executing the Java initializer during compilation would run application
code and bind the build machine's libraries. A process-wide symbol cache
could retain pointers from another application or a closed arena. A
runtime signature adapter adds no capability for a fixed scalar prototype.

## Consequences

Direct objects can link without the managed runtime. Runtime selection
requires a worker and a platform loader. A loader may retain mapped
images after close, so a fresh lookup cannot promise fresh native globals.
The supported calls use the default C ABI with scalar carriers. General
segment access, aggregates, callbacks and additional linker options have
separate lifetime and ABI requirements.

[Compiler inputs](../../../compiler/README.md#foreign-downcalls) ·
[Host contract](../../../compiler/runtime/README.md#foreign-libraries) ·
[Hardware checks](../../verification.md#automatic-ffm-downcalls)
