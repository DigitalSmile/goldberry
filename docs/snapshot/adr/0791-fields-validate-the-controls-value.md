# ADR-0791: Fields validate the control's value

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0169, ADR-0182 and ADR-0367

## Context

An autocomplete has two observable inputs. The list of matches controls
what the user can choose, and the text or selection holds the answer.
A field looks for a binding one level below itself. In markup it can
encounter the suggestion wrapper first. The parent also sees the wrapper
when matching keyed children after a reorder. Some answers, including dates
and multiple selections, have a printable representation even when empty.

## Decision

Keep the suggestion wrapper subscribed to its options. Markup supplies the
original control as a template, so the wrapper can expose its key to the
parent and its value binding to the field without building the option list.
The field checks emptiness before converting typed values to the text that
validators accept. An empty date selection or collection becomes an empty
string.

## Alternatives considered

Changing the wrapper's rebuild binding would stop updates to the choices.
Searching all descendants could pick up an unrelated binding on a hint.
Comparing string representations of empty values would tie validation to
how a collection or record formats itself.

## Consequences

Validation follows edits even when suggestions remain unchanged. A control
without a bound value still contributes only layout. Reordering keyed
controls preserves their mounted editing state. The two-component record
and its original constructor remain available. For that constructor,
looking up the value binding evaluates the factory with the current options.
