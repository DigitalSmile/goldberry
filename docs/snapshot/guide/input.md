# Input and focus

## A press captures the pointer

When several mouse buttons are held at once, each release is matched to its
own press. The button that starts implicit capture also ends it. Releasing
another button leaves the captured gesture in progress.

Hover follows the widget under the pointer when the painted scene moves.
Scrolling or animation can change the hovered widget while the pointer stays
still.

## The cursor

When the display scale changes, the next frame checks which control is
under the stationary pointer. On X11 the toolkit reloads system cursors
when the desktop cursor size changes and selects the closest size of an
application picture. A fixed desktop cursor size stays fixed.

## Keys and text are different events

The window's router checks `wantsTextInput()` when focus moves and after
each frame. An editable field can become read-only and then accept typing
again without losing focus. Moving directly between editable controls keeps
the input method active. A custom control should report its current answer
through `wantsTextInput()` and leave the platform switch to the router.

## Focus

A virtualized list may need to build a row before it can move focus there.
A newer navigation request supersedes the pending one. Removing the list
cancels the move.

## Global shortcuts

If the desktop shortcut worker stops, queued registration requests
complete with `Grant.Unsupported` for each shortcut. A connection that
opens after startup timed out or was interrupted closes on its own thread.

## Dragging out of the window

| Offer | Carried as |
|-------|------------|
| `image(png)` | A PNG image. When the offer has no files, Goldberry also writes a temporary PNG for file managers. |

Goldberry asks your `dragOut` supplier for the offer once at drag start.
The suppliers for individual formats run on the UI thread when a target
requests them. Making a temporary PNG also calls the image supplier at
drag start. If the file cannot be written, the target can still request
the image bytes.

Use `withFiles` to give the target the exact files to copy. In the
example above, a file manager gets just `frame.exportedPath()`. An image
editor can still request `image/png`. To include other documents alongside
the picture, list the exported picture and the documents together.

On X11 and Wayland, a target asking for `UTF8_STRING` gets the bytes
offered as `text/plain;charset=utf-8`, including bytes supplied by
`DragOffer.data`.
