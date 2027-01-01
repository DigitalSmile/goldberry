# ADR-0902 — Java controls the floating-point environment

## Status

Accepted on 2027-01-01. Partially supersedes the [primitive mirror decision](0900-class-mirrors-belong-to-the-compiled-module.md).

## Context

Native callers can change rounding direction, flush subnormals to zero or
leave exception flags set. Java requires consistent results across these
callers. LLVM can also move arithmetic across a control register write
when it inlines a method. A target math helper can introduce a different
rounding error even with the correct register settings.

## Decision

Bracket the call to the Java body in each exported entry that needs
floating arithmetic. Keep that body out of line. Save the caller's
state, select nearest-even rounding with gradual underflow and masked
exceptions, then restore control and status before returning any result
or failure. On x64 save both x87 and MXCSR because a remainder helper
can use the x87 stack. On ARM64 save FPCR and FPSR.

Use LLVM operations at Java's declared precision without fast-math
flags. Only an explicit fused call requests a single rounding. Use
ordered and unordered comparisons for the two NaN biases and saturating
conversions for integer destinations. On Windows import fused operations
from the Universal CRT. The toolchain fallback returned NaN for a finite
case with a tiny product and an addend of −1.

Keep the JDK implementations of canonical NaN conversion, sign handling
and min/max. Implement the four native raw bit conversions as bitcasts.
WALA interns floating constants by boxed equality, which merges distinct
NaNs. Give noncanonical literals separate analysis-only accessors in
the input copy so each payload survives. The original class files stay
unchanged.

The target runs with assertions disabled. With assertion queries and
boolean fields available, compile the original initializers for `Float`
and `Character`. The direct `Boolean.TYPE` read remains until the
initializer can allocate boxed values.

## Consequences

Integer-only entries keep their calling convention and avoid mode
changes. Some floating kernels require platform math symbols. Additional
targets must verify their register layout and helper behavior. Future
foreign calls that change the environment must reestablish Java's mode
before resuming Java execution.

[Supported values](../../../compiler/README.md#floating-point-values) ·
[Hardware evidence](../../verification.md#floating-point-values)
