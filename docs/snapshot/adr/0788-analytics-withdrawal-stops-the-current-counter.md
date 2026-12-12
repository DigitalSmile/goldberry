# ADR-0788: Analytics withdrawal stops the current counter

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0519

## Context

The site and guide share a saved analytics choice. A browser can reject
a write while retaining a readable grant. Reloading then starts the counter
again. Other open tabs can also keep their own counters running.

## Decision

On withdrawal, cancel pending startup, stop the running counter with
[Metrika's shutdown command](https://yandex.com/support/metrica/en/code/counter-spa-setup)
and clear its site data. Verify that the browser saved the denial or removed
the old grant before reloading. If neither can be verified, stay on the page
and warn the visitor.

Other tabs read the current choice on a consent change or storage clear.
They stop counting when permission disappears without writing a choice back.

## Alternatives considered

Relying on reload alone would trust a write that may have failed. Writing
the choice from each tab could overwrite a newer decision in another tab.

## Consequences

Removing a grant without saving a denial makes the site ask again on the
next visit. When storage is blocked, the page can stop its own counter but
cannot guarantee that other pages will see the withdrawal.
