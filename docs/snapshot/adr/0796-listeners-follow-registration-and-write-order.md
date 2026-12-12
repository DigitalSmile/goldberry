# ADR-0796: Listeners follow registration and write order

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0125 and ADR-0155

## Context

A callback can be registered twice. Two different callbacks can also
compare equal. Removing a callback by value can detach the wrong observer.
Separately, a model listener can write a second value before the next
listener sees the first. A view that receives the newer value first can
finish the delivery showing stale data.

## Decision

Give each registration its own identity. A subscription removes that entry
alone, including when the owner closes it again. The event source retains
its choice of list, thread and exception handling.

Give each property and each model a queue on the UI thread. Capture the
listeners for a change when the change is reported. A generated setter
passes the value and the field's restyle and repaint flags in one call.
The model queues the restyle, field and repaint snapshots before invoking
the first callback. A nested write changes the stored value immediately
and appends its notifications. The outermost delivery drains the queue
in order. If a listener throws, propagate the exception and discard pending
deliveries so they cannot escape into a later edit.

## Alternatives considered

A closed flag alone leaves the first removal vulnerable to callback
equality. Queuing only field callbacks still lets a restyle listener write
the field before the first change has reached its observers. Deferring
writes to the next frame would change what an action reads back.

## Consequences

Callbacks can rely on their argument for the value at the time of the
change. Reading the model can already return a newer value. Subscription
changes affect future snapshots. Earlier woven code can still use the
separate notification methods. Recompiling and weaving with the current
toolchain groups all phases of a write.
