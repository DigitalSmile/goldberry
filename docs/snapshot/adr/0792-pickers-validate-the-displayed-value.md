# ADR-0792: Pickers validate the displayed value

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0183 and ADR-0274

## Context

The date picker builds its calendar selection from the text in the field.
In a locale with two-digit years, 1999 and 2099 can produce the same text.
Java's default resolver can also turn February 31 into the last day of
February or hour 24 into midnight. A markup action receives the formatted
text, so it faces the same ambiguity as the calendar.

## Decision

Use the locale's short date pattern with a full ISO year (`uuuu`). Resolve
built-in date and time formats strictly. Preserve the resolver chosen by an
application that supplies its own formatter.

Check the current choices when the user commits. Only reachable dates seed
the calendar, and both endpoints must still be allowed when a range returns.
The time wheels check the displayed time even when the user accepts the
fallback without moving a wheel. An exact match in an editable select
obeys the option's disabled state even when free text is allowed.

## Alternatives considered

Remembering a separate bound date would help the calendar only until the
user edited the field. Markup actions would still receive an ambiguous year.
Choosing a different century for two-digit input would shift the problem to
another set of dates.

## Consequences

The field, calendar and markup action agree on the year. Applications reading
the default text need to use the picker's formatter. Stored two-digit years
need an explicit century choice before migration. Invalid input can remain
visible while the user corrects it without changing the model.
