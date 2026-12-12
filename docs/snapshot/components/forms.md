# Fields and forms

## `text-input`

The menu checks each command again when you choose it. If the model makes
the field read-only while the menu is open, Cut and Paste leave both the
field and the clipboard unchanged.

Pasting into a single line turns tabs into spaces. A run of spaces and
tabs containing a line break becomes one space. Other runs retain their
length. The field applies its length limit after this conversion.

## Spell checking

### The menu

A suggestion applies only if the same whole word still occupies its original
range. Edits elsewhere can leave the suggestion usable. If a dictionary
fails, the warning names the operation, language and exception class. It
omits the word and the exception message.
