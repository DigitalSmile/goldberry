/// Decoder selection and the built-in providers for playback and video animation.
///
/// [dev.goldberry.media.decoder.Decoders] tries application providers in priority
/// order, followed by [dev.goldberry.media.decoder.BuiltInDecoders]. The packages
/// below this one each implement one codec family.
///
/// Not exported: the providers reach an application through
/// [dev.goldberry.media.MediaCapabilities] and the player's status, by name.
///
/// Read more: [Bringing a codec](https://goldberry.dev/docs/components/media.html#bringing-a-codec).
@NullMarked
package dev.goldberry.media.decoder;

import org.jspecify.annotations.NullMarked;
