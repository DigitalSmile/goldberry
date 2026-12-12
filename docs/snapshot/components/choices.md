# Choices

## `select`

When you leave an autocomplete field, an exact match for an option's label
or value selects that option only if it is enabled. A disabled match restores
the previous choice without sending `change`. Set `free=#true` to accept text
that matches no option.

With `free=#true`, an unmatched value in the model appears as written in
the editor and its accessible name. A matching option supplies its label.
Clearing the value restores the placeholder.
