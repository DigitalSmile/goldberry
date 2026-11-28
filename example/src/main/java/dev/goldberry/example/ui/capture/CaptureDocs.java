package dev.goldberry.example.ui.capture;

import dev.goldberry.example.docs.DocLink;

/// Where the Capture screen's header and cards point in the guide.
///
/// The screen opens the media chapter. Its cards link to the microphone
/// and camera guides.
///
/// Read more: [Audio and video](https://goldberry.dev/docs/components/media.html).
final class CaptureDocs {

    private static final String MEDIA = "components/media";

    /// The screen's header.
    static final DocLink SCREEN = DocLink.page(MEDIA);

    /// The Microphone card.
    static final DocLink MICROPHONE = DocLink.page("components/microphone");

    /// The Camera card.
    static final DocLink CAMERA = DocLink.page("components/camera");

    private CaptureDocs() {}
}
