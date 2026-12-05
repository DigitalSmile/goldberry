/// Yoga's box, overflow and position settings, lengths and constant registry.
/// Flex direction, wrapping and alignment values live in `style.flex`. The
/// layout verifier checks the enumerators against the compiled library.
///
/// Exported to `:core` alone. An application sees `:core`'s own layout vocabulary,
/// which is translated into this one beside the node that needs it.
///
/// Marked for NullAway, so a parameter that may be null says so on its signature.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@NullMarked
package dev.goldberry.natives.yoga.style;

import org.jspecify.annotations.NullMarked;
