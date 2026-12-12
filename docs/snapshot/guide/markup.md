# Markup

## The syntax, as Goldberry reads it

End a continued line with a backslash followed by a newline. You can
put spaces and a comment between them. A Unicode escape such as
`\u{1f34e}` represents a complete character. A surrogate such as
`\u{d800}` causes a syntax error.

## Hot reload

The first load must parse successfully. A later parse error leaves the
last good value in place. Read `lastFailure()` for the error. Restoring
the last good text clears the error without running the parser or the
reload callback again.

`HotReload.watch` takes a snapshot of the source list. It groups writes
from one save by waiting for a short quiet period. A log written beside
your stylesheet cannot delay the reload. A change to a watched file or
an overflow of the file event queue makes the watcher check all sources
after the quiet period.
