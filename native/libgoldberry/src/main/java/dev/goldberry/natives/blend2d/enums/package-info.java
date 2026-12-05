/// Blend2D's composition, image, glyph and runtime constants. The layout verifier
/// checks the constants against the compiled library.
///
/// Split from the wrappers in `…natives.blend2d`, which hold the handles.
/// Exported to `:core` alone, with the wrappers.
///
/// Marked for NullAway, so a parameter that may be null says so on its signature.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@NullMarked
package dev.goldberry.natives.blend2d.enums;

import org.jspecify.annotations.NullMarked;
