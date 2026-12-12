# Input and focus

## A press captures the pointer

When several mouse buttons are held at once, each release is matched to its
own press. The button that starts implicit capture also ends it. Releasing
another button leaves the captured gesture in progress.

Hover follows the widget under the pointer when the painted scene moves.
Scrolling or animation can change the hovered widget while the pointer stays
still.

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
