package dev.goldberry.content;

import org.jspecify.annotations.Nullable;

import dev.goldberry.image.Image;

/// An application-supplied resolver for images in a document.
///
/// ```java
/// ImageSource assets = src -> cache.computeIfAbsent(src, this::load);
///
/// var view = HtmlView.of(page).images(assets);
/// ```
///
/// ```kdl
/// html-view bind="doc.source" images="doc.assets"
/// ```
///
/// ## Why this is an interface and not a resolver the module ships
///
/// A `src` in a document is a **string**, and what it means is the application's:
/// a path relative to something only it knows, a key in a content-addressed store,
/// a URL nothing here may fetch. The toolkit fetches nothing and follows no URL;
/// those are the application's decisions, and this interface is where it gives its
/// answer. Nothing in `:html` opens a file or a socket.
///
/// It is also what makes the [Image] **lifetime** clear: the application owns the
/// image and decides what is cached. An `Image` is a value that owns no native handle,
/// so it can be held in a map for as long as the application likes and handed to a
/// widget that is rebuilt every frame.
///
/// ## Hold one, rather than minting one inside `build`
///
/// A Markdown view uses the source's identity when reusing unchanged blocks.
/// Keep the same resolver across builds so those blocks can be reused.
///
/// ## Answering "no" is normal
///
/// Return null for an unavailable image to show its alt text.
///
/// Read more:
/// [Links, images and tasks](https://goldberry.dev/docs/components/content.html#links-images-and-tasks).
@FunctionalInterface
public interface ImageSource {

    /// The image `src` names, or null when this source does not have one.
    ///
    /// Called during a **build**, so it must not block: a source that fetches over a
    /// network returns null the first time, starts its own work, and sets a property
    /// the view is bound to — which makes the image arrive on a later frame the same
    /// way every other value does.
    ///
    /// @param src the image source supplied by the document model
    @Nullable
    Image image(String src);

    /// A source with nothing in it, for a view nobody has wired.
    static ImageSource none() {
        return src -> null;
    }
}
