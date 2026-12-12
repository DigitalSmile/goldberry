# Markup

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
