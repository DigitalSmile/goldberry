# Text, fonts and icons

## Selection and editing

`TextEdit` and `MarkedEdit` take Java string offsets. If an offset falls
inside a displayed character, the caret or selection endpoint moves back to
the start of that character. For example, `new TextEdit("🥐", 1, 1)` places
the caret before the croissant. Delete removes the whole character.

Double-clicking, moving by word and deleting by word keep a flag or a
joined emoji together. A selection made from right to left keeps its
direction.
