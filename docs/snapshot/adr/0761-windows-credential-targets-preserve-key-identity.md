# ADR-0761: Windows credential targets preserve key identity

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** ADR-0700

## Context

Goldberry addresses credentials by a service and an account. Windows looks up
generic credentials by a case-insensitive target name. Joining the two fields
with a colon let case differences and colons in either field map distinct keys
to the same credential. A write to a shared target replaces its value.

## Decision

New Windows targets use a versioned prefix and independently hex-encoded
UTF-16 fields. The encoding preserves the exact Java strings inside a target
that Windows can safely compare without case. The target has no colon and
therefore occupies a separate namespace from legacy entries.

Reads prefer the new target. A legacy entry is eligible only when its stored
target, account and Goldberry label exactly match the requested key. A write
stores the current entry. A delete through Goldberry removes an eligible
legacy copy before removing the current entry.

## Alternatives considered

Escaping colons alone would still leave case differences to Windows. Folding
case before storage would change the identity of keys on this platform. An
unconditional lookup of the legacy target could pick an entry that belongs
to a different service or account.

## Consequences

New credentials keep their distinct identities, and matching legacy entries
remain readable. The label and user name still identify the entry in
Credential Manager. If an older collision already overwrote a credential,
the previous value needs to be saved again. Removing only the current entry
in Credential Manager can expose its matching legacy copy through fallback.
