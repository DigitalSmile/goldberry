# Spelling desktop verification

Spelling is shipped in `text-input`, `text-area` and `rich-input`. It is
opt-in, and applications supply a dictionary. The native Showcase embeds
the SCOWL English dictionary for the Forms screen. Setup and user-facing
behaviour are in the [forms guide](../book/src/components/forms.md#spell-checking).
The [spelling decision](../book/src/adr/0733-spelling-is-checked-by-lucenes-hunspell-in-a-module-of-its-own.md)
describes the provider boundary.

## Native showcase verification

Use JDK 25 and set `GRAALVM_HOME` to a Java 25 GraalVM distribution:

```sh
./gradlew :example:nativeImage
example/build/native/goldberry-showcase-linux-x64 -Dgoldberry.example.screen=forms
```

On macOS arm64 use `goldberry-showcase-macos-aarch64`. On Windows use
`goldberry-showcase-windows-x64.exe`.

Select **Spelling** from the Forms screen navigation and run these checks
on Windows and macOS.

1. Right-click `jorney` in the title and choose **journey**. Undo restores
   `jorney` in one step.
2. Scroll the page, then put the caret in `jorney` and press Shift+F10.
   The menu opens beside the field. Enter accepts **journey**.
3. Open the menu on `recieved` in the note. Enter accepts **received**.
   Reopen after undo, then use Down and Enter to choose **relieved**.
   Verify the surrounding words and the line break after each edit and undo.

The Linux x64 native Showcase passed the mouse, keyboard and undo checks on
X11 and Wayland on 2026-11-27. The X11 check first exposed keyboard activation
placing the popup offscreen after scrolling. The rebuilt image anchored the
menu to the painted field bounds and passed the repeated check under Xvfb.
[Keyboard context menu decision](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0208-a-context-menu-answers-the-keyboard.md)
