# ADR-0814: Pointer positions use the frame coordinate system

- **Status:** Proposed
- **Date:** 2026-12-16
- **Relates to:** [ADR-0211](../../../book/src/adr/0211-a-popup-asks-the-desktop-where-the-pointer-is.md)

## Context

SDL reports pointer positions in window units. A 125% Windows display can
give a window 1,000 units and 1,000 physical pixels across, while Goldberry
lays out 800 logical pixels. A Retina window can have 800 units and 1,600
physical pixels for the same layout at 200%.
[SDL display scaling](https://wiki.libsdl.org/SDL3/README-highdpi)

## Decision

Reconcile events with the target window in SDL units, including the
desktop fallback for popup releases. Then convert each axis to logical
pixels before dispatch. Multiply the window coordinate by the ratio of
physical pixels to window units on that axis and divide by the frame's
display scale. Round only the result to a float.

Place popups in that same frame. Convert the desktop work area relative
to the owner into logical pixels before fitting the panel. For creation,
movement and resizing, convert back to the owner's window units and round
once at the SDL boundary. At 125% on Windows a logical offset of 80 becomes
100 window units. On a Retina display with two pixels per point and a
display scale of two, it stays 80.

On Windows, refresh SDL's cached monitor scales on `WM_DPICHANGED`.
Changing a monitor's scaling in Settings can leave its display mode
unchanged. Query each monitor's effective DPI and let SDL notify windows
whose scale changed. Reopen a visible tooltip against the new frame's
anchor so the popup uses the same scale as its owner.

Keep the last pointer location in the same window units across a scale
change. Convert it back to logical pixels for the next hit test. A
stationary pointer can now land on a different control without sending
the application a mouse move or starting a drag.

SDL shares a cursor across windows. A tooltip leaves its owner's shape
alone. On X11, ask Xcursor for the desktop's current size on a fresh
connection because both Xlib and Xcursor cache settings per connection.
Update SDL's connection and drop cached system shapes only when the size
changed. Select the nearest application picture again for the new scale.

On X11, [Mutter draws the title bar in a separate GTK window](https://github.com/GNOME/mutter/blob/50.1/src/frames/meta-frame.c#L482-L571).
After a scale change, allow the desktop to resize it first. If the
reported top extent stays within one pixel of the old height and differs
from the expected new height, ask Mutter to recreate the frame. This
requires the Mutter frame marker and SDL's exact decoration hints. Only
change the hints on the client window. Leave the window manager's
properties alone.

Mutter reads the current hints when it handles a change. Two immediate
writes can coalesce. The SDL event pump waits for Mutter to release the
frame before requesting decorations again, with a bounded fallback if
the acknowledgement never arrives.

## Alternatives considered

Dividing every position by the display scale would halve Retina coordinates
that already match the layout. Selecting a factor by operating system would
miss the difference between X11 and Wayland on the same machine.
Applying the DPI in the Windows message to every monitor would misplace
popups on another monitor. Polling for DPI on every frame would also
miss changes while the application is idle.
Multiplying the old cursor size by the scale ratio would override a fixed
size chosen by the user.
Drawing a second header would duplicate the desktop controls. Recreating
the application window would also replace its native handle and rendering
surface.

## Consequences

Motion, presses, releases, wheel positions and drops share one conversion.
Scroll amounts stay in gesture units. The backend reads the current pixel
size and scale for each position, so a monitor change needs no cached
transform. For an empty window or buffer there is no ratio to apply and
the backend keeps the window coordinates.
Windows builds carry a small patch until SDL refreshes those scales on
the DPI notification. Applications need the rebuilt native library.
The X11 cursor refresh costs a temporary connection on a scale change.
If the library or connection is unavailable, retain the system shapes.
The title bar can briefly disappear during a refresh. The window keeps
its identity. Revisit the workaround when Mutter updates existing frames
reliably on a live scale change.
