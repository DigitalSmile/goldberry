package dev.goldberry.text.font;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.assets.BundledAssets;
import dev.goldberry.assets.BundledFont;
import dev.goldberry.assets.Face;
import dev.goldberry.assets.FallbackFont;
import dev.goldberry.css.Typography;
import dev.goldberry.log.Logs;
import dev.goldberry.natives.harfbuzz.Instancer;
import dev.goldberry.text.font.sfnt.VariationAxes;

/// Every face and size a window draws with, opened once and kept: the book the
/// cascade's resolved typography is looked up in.
///
/// ```java
/// try (var fonts = Fonts.bundled()) {
///     Font body = fonts.of(BundledFont.UI, 13);
///     var renderer = new WidgetRenderer(stylesheets, fonts);
///     // ...
/// }
/// ```
///
/// The cascade resolves a [Typography] per node and the painter needs a [Font];
/// this is what joins them. Without it, `font-size: 20px` on one heading would
/// mean parsing Inter again, and a second copy of a megabyte and a half, on
/// every frame, because a widget tree is rebuilt and rendered from scratch each
/// time. A running application does not usually open a book of its own: the
/// launcher opens one and hands it to the renderer.
///
/// The book caches at two levels: faces by [Face] (a [BundledFont] or a
/// [FontSource]), and fonts by face, settings, size and requested line height. A face is size-independent
/// because the shaper is never scaled, so a second size over an open face costs
/// microseconds and no second copy of the file. Nothing is opened until
/// something asks for it, so an application that never draws code text never
/// parses JetBrains Mono. The size is rounded to a thousandth of a pixel before
/// it is used as a key: two `13.000000000000002`s from different `em` chains
/// are the same font to any reader, and a cache that disagreed would open one
/// font per frame and look exactly like a leak.
///
/// [#bundled(List)] adds [FontSource]s to the families a `font-family` can
/// name, after the bundled ones: a family is looked up among the toolkit's
/// faces first, so an application that ships a file it calls `Inter` has not
/// replaced the face every metric in the design system was drawn against. A
/// shipped face is parsed lazily like a bundled one, but its file is looked for
/// when the book opens; one that is not there, or whose bytes cannot be read
/// or parsed, is reported once and drawn in the UI face from then on.
/// When the emoji artifact is on the module path, every font the book opens is
/// joined to the emoji face at the same size, so a paragraph's emoji have a
/// face to be shaped in. [#bundled(List, List)] adds fallback faces the same
/// way: every font the book opens draws a character its own face has no glyph
/// for in the first fallback that has one, opened when a character first
/// needs it.
///
/// A book is an ordinary object an application opens and closes, normally for
/// the life of the window that renders through it, rather than a global cache:
/// a `Font` and a `FontFace` hold native memory that has to be released and are
/// confined to one thread, and a process-wide cache of such objects would have
/// no hook that could ever free it. Closing the book closes every font and then
/// every face it opened. The book is confined to the thread that opened it, and
/// both rules are enforced: a book used or closed from another thread throws
/// rather than corrupting its own maps.
///
/// Read more:
/// [Faces, fonts and the book](https://goldberry.dev/docs/guide/text.html#faces-fonts-and-the-book).
public final class Fonts implements AutoCloseable {

    /// Key precision: a thousandth of a logical pixel, which is far below what
    /// any rasterizer distinguishes and far above floating-point noise.
    private static final double SIZE_QUANTUM = 1000.0;

    private static final Logger LOG = Logs.of(Fonts.class);

    private final Map<Face, FontFace> faces = new LinkedHashMap<>();
    private final Map<Key, Font> fonts = new LinkedHashMap<>();

    /// Variable faces pinned to a weight, a width or the axes a stylesheet
    /// named, opened once each; see [#of(Typography)].
    private final Map<Instance, FontFace> instances = new LinkedHashMap<>();

    /// Instances the instancer refused, drawn as their face is, and asked for
    /// once.
    private final Set<Instance> uninstanced = new HashSet<>();

    /// What the application ships, searched after the bundled faces.
    /// Replaced, never edited, when a stylesheet registers a face: a caller
    /// holding [#shipped()] keeps the list it was handed.
    private List<FontSource> shipped;

    /// Shipped faces that could not be opened: asked for once, reported once,
    /// and answered with the UI face after that rather than read again every
    /// frame.
    private final Set<FontSource> unusable = new HashSet<>();

    /// The faces searched for characters a font's own face lacks: the
    /// application's, then the ones artifacts provide.
    private final List<FallbackSource> fallbacks;

    /// [#fallbacks] by family, in the order each family first appears: one
    /// entry per family, because a family's weights are one fallback.
    private final List<List<FallbackSource>> fallbackFamilies;

    private boolean closed;

    /// A font: a face, the axes it is pinned at (none for the face as it is),
    /// a size, and the OpenType features it shapes with (none for the face's
    /// defaults).
    private record Key(
            Face face, List<Instancer.Axis> axes, long size, List<FontFeatures.Setting> features, long lineHeight) {}

    /// A variable face pinned at `axes`, which is a face of its own.
    private record Instance(Face face, List<Instancer.Axis> axes) {}

    private Fonts(List<FontSource> shipped, List<FallbackSource> fallbacks) {
        this.shipped = shipped;
        this.fallbacks = fallbacks;
        var families = new LinkedHashMap<String, List<FallbackSource>>();
        for (var fallback : fallbacks) {
            families.computeIfAbsent(fallback.face().family().toLowerCase(Locale.ROOT), _ -> new ArrayList<>())
                    .add(fallback);
        }
        this.fallbackFamilies = families.values().stream().map(List::copyOf).toList();
    }

    /// A book over the faces bundled in `goldberry-core`, and the fallback faces
    /// an artifact on the module path provides.
    ///
    /// Opens nothing yet: a face is parsed the first time something asks for it,
    /// so an application that never draws code text never pays for JetBrains
    /// Mono, and the start-up path stays short.
    public static Fonts bundled() {
        return bundled(List.of(), List.of());
    }

    /// A book over the bundled faces and the ones an application ships.
    ///
    /// Parses nothing, like [#bundled()]; the sources are only described here.
    /// A source whose family is also a bundled family can never be reached,
    /// because the bundled faces are searched first, and it is logged rather than
    /// refused. A stylesheet that asked for `Inter` still gets Inter, and the
    /// warning says why the file went unused.
    ///
    /// **Every file is looked for**, though, and that is not parsing: a resource
    /// or a stream is opened and closed unread. One that is not there is
    /// [#unreadable()], warned about now, once, naming the face and why, and
    /// drawn in the UI face from then on. The launcher opens its book before
    /// the window shows, so a font that will never draw is a line at start
    /// rather than a fallback somebody notices on the screen that uses it.
    ///
    /// @param shipped the application's faces, in no particular order
    /// @throws IllegalArgumentException if two sources claim the same family,
    ///         weight and style; one of them would never be drawn, and nothing
    ///         could say which
    public static Fonts bundled(List<FontSource> shipped) {
        return bundled(shipped, List.of());
    }

    /// A book over the bundled faces, the ones an application ships, and the
    /// faces searched for the characters those lack.
    ///
    /// ```java
    /// var fonts = Fonts.bundled(List.of(), List.of(
    ///         FallbackSource.of(cjk, UnicodeScript.HAN),
    ///         FallbackSource.of(arabic, UnicodeScript.ARABIC)));
    /// ```
    ///
    /// Every font the book opens draws a character its own face lacks in the
    /// first of `fallbacks` that has it, then in the first face an artifact
    /// provides through [dev.goldberry.assets.FallbackFont], at the same size.
    /// A fallback is opened the first time a character needs it, not before,
    /// and its file is looked for now, as a shipped face's is.
    ///
    /// @param shipped   the application's faces, in no particular order
    /// @param fallbacks the application's fallback faces, in the order they are
    ///                  searched
    /// @throws IllegalArgumentException if two shipped sources claim the same
    ///         family, weight and style
    public static Fonts bundled(List<FontSource> shipped, List<FallbackSource> fallbacks) {
        Objects.requireNonNull(shipped, "shipped");
        Objects.requireNonNull(fallbacks, "fallbacks");
        var searched = new ArrayList<>(fallbacks);
        searched.addAll(FallbackFont.provided());
        var sources = List.copyOf(shipped);
        var seen = new HashSet<String>();
        for (var source : sources) {
            var corner = source.family().toLowerCase(Locale.ROOT) + '/' + source.weight() + '/' + source.style();
            if (!seen.add(corner)) {
                throw new IllegalArgumentException("two faces claim " + source.family() + " " + source.weight() + " "
                        + source.style().cssName() + "; one of them could never be drawn");
            }
            if (BundledFont.of(source.family(), source.weight(), source.style()) != null) {
                LOG.warn(
                        "{} names a family the toolkit bundles; `font-family: {}` will keep drawing the bundled"
                                + " face, which is searched first",
                        source,
                        source.family());
            }
        }
        var book = new Fonts(sources, List.copyOf(searched));
        for (var source : sources) {
            source.problem().ifPresent(problem -> {
                book.unusable.add(source);
                if (firstReport(source)) {
                    LOG.warn(
                            "the font {} {} {} cannot be read, so text asking for it is drawn in {} instead: {}",
                            source.family(),
                            source.weight(),
                            source.style().cssName(),
                            BundledFont.UI.family(),
                            problem);
                }
            });
        }
        for (var fallback : book.fallbacks) {
            var source = fallback.face();
            source.problem().ifPresent(problem -> {
                book.unusable.add(source);
                if (firstReport(source)) {
                    LOG.warn(
                            "the fallback font {} {} {} cannot be read, so it is not searched: {}",
                            source.family(),
                            source.weight(),
                            source.style().cssName(),
                            problem);
                }
            });
        }
        return book;
    }

    /// The faces searched, in order, for a character a font's own face has no
    /// glyph for: the application's, then the ones artifacts provide.
    public List<FallbackSource> fallbacks() {
        return fallbacks;
    }

    /// The shipped faces whose files were not there when this book opened, or
    /// that have failed to open since, in the order they were given.
    ///
    /// What a test asserts, and what an application that would rather refuse
    /// to start than draw a fallback reads from `host.fonts()`.
    public List<FontSource> unreadable() {
        return shipped.stream().filter(unusable::contains).toList();
    }

    /// The sources whose absence has been reported, so a process that opens a
    /// book per window, or a test that renders a hundred times, says it once.
    /// Bounded, because a source is an application's value and could be built
    /// anew each time.
    private static final Set<FontSource> REPORTED = new HashSet<>();

    private static boolean firstReport(FontSource source) {
        synchronized (REPORTED) {
            if (REPORTED.size() >= 256) {
                return false;
            }
            return REPORTED.add(source);
        }
    }

    /// The faces this book was given beyond the bundled ones, those a
    /// stylesheet's `@font-face` registered among them.
    public List<FontSource> shipped() {
        return shipped;
    }

    /// Adds `source` to the faces this book draws with, as if it had been
    /// shipped from the start: what a stylesheet's `@font-face` does when a
    /// renderer over this book is built.
    ///
    /// A face whose family, weight and style a face here already has is not
    /// added, so registering the same sheet twice, as a theme switch does,
    /// changes nothing. A face whose file cannot be read is kept and drawn in
    /// the UI face, as a shipped one is, and said so once.
    ///
    /// @return whether the face was added
    public boolean register(FontSource source) {
        requireUsable();
        Objects.requireNonNull(source, "source");
        for (var held : shipped) {
            if (held.family().equalsIgnoreCase(source.family())
                    && held.weight() == source.weight()
                    && held.style() == source.style()) {
                return false;
            }
        }
        var grown = new ArrayList<>(shipped);
        grown.add(source);
        shipped = List.copyOf(grown);
        source.problem().ifPresent(problem -> {
            unusable.add(source);
            if (firstReport(source)) {
                LOG.warn(
                        "the font {} {} {} an @font-face names cannot be read, so text asking for it is drawn in {}"
                                + " instead: {}",
                        source.family(),
                        source.weight(),
                        source.style().cssName(),
                        BundledFont.UI.family(),
                        problem);
            }
        });
        return true;
    }

    /// The font a resolved style asks for.
    ///
    /// Falls back to the UI face when the family names nothing bundled or shipped:
    /// a missing family is a stylesheet naming a font that was never shipped, and
    /// drawing that in Inter is better than a window with no text in it. The
    /// cascade logs a name that fails to parse; a name that merely does not match
    /// is silent here. A missing **glyph** is the other kind of fallback, and is
    /// [#bundled(List, List)]'s: a character the face lacks is drawn in a
    /// fallback face that has it, or as `.notdef` when the book has none.
    ///
    /// A **variable** face is set where the typography says: its `wght` at the
    /// weight, its `wdth` at `font-stretch`, and the axes
    /// `font-variation-settings` names, each brought inside the face's range.
    /// A weight no face of the family has exactly is drawn from a variable face
    /// of the family and style when there is one, so `font-weight: 500` over
    /// Inter's upright faces is a real 500 rather than the 400. Each distinct
    /// setting is pinned once into a static face of its own, which is what both
    /// the shaper and the rasterizer then read; a static face ignores all of it.
    ///
    /// The OpenType features `font-variant-numeric` and `font-feature-settings`
    /// ask for make a font of their own over the same face, shaped with them.
    public Font of(Typography typography) {
        return resolve(typography, 0);
    }

    /// Returns a font whose line spacing and baseline follow the scaled CSS
    /// typography. [#of(Typography)] keeps the natural metrics for direct
    /// drawing. Both fonts belong to this book.
    public Font forLine(Typography typography) {
        return resolve(typography, Math.max(1, Math.round(typography.resolvedLineHeight() * SIZE_QUANTUM)));
    }

    private Font resolve(Typography typography, long lineHeight) {
        requireUsable();
        Objects.requireNonNull(typography, "typography");
        Face face = typography.face();
        if (face == null && !shipped.isEmpty()) {
            face = Face.match(shipped, typography.family(), typography.weight(), typography.style());
        }
        var usable = usable(face == null ? BundledFont.UI : face);
        var variable = variableFor(usable, typography);
        return fontOf(
                variable,
                axesFor(variable, typography),
                typography.size(),
                typography.features().resolved(),
                lineHeight);
    }

    /// `face`, or a variable face of its family and style whose `wght` axis
    /// reaches the weight asked for, when `face` is not at that weight.
    private Face variableFor(Face face, Typography typography) {
        var weight = typography.weight();
        if (face.weight() == weight || reaches(face, weight)) {
            return face;
        }
        var family = new ArrayList<Face>();
        for (var bundled : BundledFont.values()) {
            if (bundled != BundledFont.EMOJI) {
                family.add(bundled);
            }
        }
        family.addAll(shipped);
        for (var candidate : family) {
            if (candidate.family().equalsIgnoreCase(face.family())
                    && candidate.style() == face.style()
                    && usable(candidate) == candidate
                    && reaches(candidate, weight)) {
                return candidate;
            }
        }
        return face;
    }

    /// Whether `face` has a `wght` axis that reaches `weight`.
    private boolean reaches(Face face, int weight) {
        return VariationAxes.find(faceFor(face).axes(), "wght")
                .filter(axis -> axis.min() <= weight && weight <= axis.max())
                .isPresent();
    }

    /// Where `face` is pinned for `typography`: its `wght` at the weight, its
    /// `wdth` at the stretch, then each axis a setting names, each brought into
    /// the face's range, and only those that are not already the face's
    /// default, by tag. Empty for a static face and for one drawn as it is.
    private List<Instancer.Axis> axesFor(Face face, Typography typography) {
        var axes = faceFor(face).axes();
        if (axes.isEmpty()) {
            return List.of();
        }
        var pinned = new TreeMap<String, Double>();
        VariationAxes.find(axes, "wght").ifPresent(axis -> pinned.put("wght", axis.clamp(typography.weight())));
        VariationAxes.find(axes, "wdth")
                .ifPresent(axis ->
                        pinned.put("wdth", axis.clamp(typography.variation().stretch())));
        for (var setting : typography.variation().settings()) {
            VariationAxes.find(axes, setting.tag())
                    .ifPresent(axis -> pinned.put(axis.tag(), axis.clamp(setting.value())));
        }
        var out = new ArrayList<Instancer.Axis>(pinned.size());
        for (var entry : pinned.entrySet()) {
            var axis = VariationAxes.find(axes, entry.getKey()).orElseThrow();
            if (entry.getValue() != axis.defaultValue()) {
                out.add(new Instancer.Axis(entry.getKey(), entry.getValue().floatValue()));
            }
        }
        return List.copyOf(out);
    }

    /// `face`, or the UI face when `face` is a shipped one that cannot be
    /// opened.
    private Face usable(Face face) {
        return face instanceof FontSource source && !opens(source) ? BundledFont.UI : face;
    }

    /// The font for one bundled face at one size.
    public Font of(BundledFont face, double size) {
        return fontOf(face, size);
    }

    /// The font for one shipped face at one size, or the UI face at that size when
    /// the source's bytes cannot be read or parsed.
    ///
    /// @throws IllegalArgumentException if this book was not given `face`
    public Font of(FontSource face, double size) {
        Objects.requireNonNull(face, "face");
        if (!shipped.contains(face)) {
            throw new IllegalArgumentException(face + " is not one of the faces this book was opened with");
        }
        return fontOf(face, size);
    }

    private Font fontOf(Face face, double size) {
        return fontOf(face, List.of(), size, List.of(), 0);
    }

    private Font fontOf(
            Face face, List<Instancer.Axis> axes, double size, List<FontFeatures.Setting> features, long lineHeight) {
        requireUsable();
        Objects.requireNonNull(face, "face");
        if (!Double.isFinite(size) || size <= 0) {
            throw new IllegalArgumentException("a font size must be positive, not " + size);
        }
        var usable = usable(face);
        var quantized = Math.round(size * SIZE_QUANTUM);
        var key = new Key(usable, usable == face ? axes : List.of(), quantized, features, lineHeight);
        var held = fonts.get(key);
        if (held != null) {
            return held;
        }
        // The sibling is opened **before** the map is written to, and that is not
        // a style choice: it is an entry in this same map, and filling one key
        // from inside another key's `computeIfAbsent` is what `LinkedHashMap`
        // promises nothing about. Hence the get-then-put rather than the compute
        // this used to be.
        var sibling = usable == BundledFont.EMOJI ? null : emojiAt(quantized);
        var font = Font.on(faceFor(usable, key.axes()), quantized / SIZE_QUANTUM, lineHeight / SIZE_QUANTUM)
                .emoji(sibling)
                .features(features);
        if (!fallbackFamilies.isEmpty() && usable != BundledFont.EMOJI) {
            // Opens nothing: a fallback face is opened by the first character
            // that needs it, through the same get-then-put as above.
            font.fallbacks(new Chain(usable.weight(), usable.style(), quantized));
        }
        fonts.put(key, font);
        return font;
    }

    /// The fallbacks of every font this book opens at one weight, style and
    /// size: the application's families, then the provided ones, each at the
    /// weight and style nearest the font's own.
    ///
    /// Belongs to the book, because it opens faces into the book's maps and is
    /// confined to the book's thread with them.
    private final class Chain implements Fallbacks {

        private final int weight;
        private final BundledFont.Style style;
        private final long quantized;

        /// One source per family, nearest the font's weight and style; matched
        /// the first time a character asks, because most fonts never do.
        private @Nullable List<FallbackSource> nearest;

        Chain(int weight, BundledFont.Style style, long quantized) {
            this.weight = weight;
            this.style = style;
            this.quantized = quantized;
        }

        @Override
        public @Nullable Font fontFor(CharSequence text, int start, int end) {
            Objects.checkFromToIndex(start, end, text.length());
            requireUsable();
            if (start == end) {
                return null;
            }
            var first = Character.codePointAt(text, start);
            Font firstOnly = null;
            for (var fallback : nearest()) {
                // The hint, before the face is opened: an Arabic name does not
                // parse a CJK face to learn that it has no Arabic.
                if (!fallback.mayCover(first) || !opens(fallback.face())) {
                    continue;
                }
                var font = fontOf(fallback.face(), quantized / SIZE_QUANTUM);
                var coverage = font.face().coverage();
                if (coverage.isEmpty()) {
                    // A collection, or a face with no `cmap` this can read: the
                    // shaper would open it and nothing could ever route to it.
                    if (firstReport(fallback.face())) {
                        LOG.warn(
                                "the fallback font {} has no characters this toolkit can read from it, so it is"
                                        + " never drawn; a font collection (.ttc) is not read, ship one face of it",
                                fallback.face());
                    }
                    continue;
                }
                if (coverage.coversAll(text, start, end)) {
                    return font;
                }
                if (firstOnly == null && coverage.covers(first)) {
                    firstOnly = font;
                }
            }
            return firstOnly;
        }

        private List<FallbackSource> nearest() {
            var held = nearest;
            if (held == null) {
                var picked = new ArrayList<FallbackSource>(fallbackFamilies.size());
                for (var family : fallbackFamilies) {
                    var faces = family.stream().map(FallbackSource::face).toList();
                    var face = Face.match(faces, faces.getFirst().family(), weight, style);
                    for (var fallback : family) {
                        if (fallback.face() == face) {
                            picked.add(fallback);
                            break;
                        }
                    }
                }
                held = List.copyOf(picked);
                nearest = held;
            }
            return held;
        }

        @Override
        public String toString() {
            return "Fallbacks[" + fallbackFamilies.size() + " famil" + (fallbackFamilies.size() == 1 ? "y" : "ies")
                    + ", " + weight + " " + style.cssName() + "]";
        }
    }

    /// The emoji face at one size, or null when nobody brought it.
    ///
    /// This is where the emoji slot is joined up: the one place in the toolkit
    /// that decides a paragraph's pictures have a face to be shaped in. Silent
    /// when the artifact is absent, because an application that never types an
    /// emoji should not be told about a font it did not ask for;
    /// [BundledAssets#hasEmojiFont()] is how one that cares asks.
    ///
    /// The emoji font is an ordinary entry in the same map, so it is opened once
    /// per size however it was first asked for, and closed with every other font
    /// in this book.
    private @Nullable Font emojiAt(long quantized) {
        if (!BundledAssets.hasEmojiFont()) {
            return null;
        }
        var key = new Key(BundledFont.EMOJI, List.of(), quantized, List.of(), 0);
        var held = fonts.get(key);
        if (held != null) {
            return held;
        }
        var font = Font.on(faceFor(BundledFont.EMOJI), quantized / SIZE_QUANTUM);
        fonts.put(key, font);
        return font;
    }

    /// The typeface for one bundled face, opened on first use.
    public FontFace faceOf(BundledFont face) {
        requireUsable();
        Objects.requireNonNull(face, "face");
        return faceFor(face);
    }

    private FontFace faceFor(Face face) {
        if (face == BundledFont.EMOJI && !BundledAssets.hasEmojiFont()) {
            // The emoji face ships as `goldberry-emoji` and this application did
            // not add it. Caught here for the reason `opens` below
            // catches its own failure: this runs inside a render pass, and a
            // stylesheet that writes `font-family: "Noto Color Emoji"` must not be able to
            // turn a window into no text at all. Said once, because a cascade
            // asks per element per frame.
            if (emojiReported.compareAndSet(false, true)) {
                LOG.warn(
                        "the emoji face is not on the module path, so text asking for it is drawn in {}."
                                + " Add dev.goldberry:goldberry-emoji to draw emoji",
                        BundledFont.UI.family());
            }
            return faceFor(BundledFont.UI);
        }
        return faces.computeIfAbsent(face, key -> switch (key) {
            case BundledFont bundled -> FontFace.bundled(bundled);
            case FontSource source ->
                FontFace.of(source.family(), source.bytes().get());
        });
    }

    /// `face` pinned at `axes`, opened the first time it is asked for; `face`
    /// itself for no axes, or when the instancer refuses it, which is said once.
    private FontFace faceFor(Face face, List<Instancer.Axis> axes) {
        if (axes.isEmpty()) {
            return faceFor(face);
        }
        var instance = new Instance(face, axes);
        var held = instances.get(instance);
        if (held != null) {
            return held;
        }
        if (uninstanced.contains(instance)) {
            return faceFor(face);
        }
        var bytes = Instancer.instance(bytesOf(face), axes);
        if (bytes.isEmpty()) {
            uninstanced.add(instance);
            LOG.warn("{} could not be set at {}, so it is drawn at its default", face, axes);
            return faceFor(face);
        }
        var opened = FontFace.of(face.family(), bytes.get());
        instances.put(instance, opened);
        return opened;
    }

    /// The bytes of `face`'s file.
    private static byte[] bytesOf(Face face) {
        return switch (face) {
            case BundledFont bundled -> BundledAssets.font(bundled);
            case FontSource source -> source.bytes().get();
        };
    }

    /// Whether the missing emoji face has been mentioned: one line per `Fonts`,
    /// not one per element per frame. An application with two books says it
    /// twice.
    private final AtomicBoolean emojiReported = new AtomicBoolean();

    /// Whether a shipped face opens, trying it the first time it is asked about.
    ///
    /// The failure is caught here rather than where the face is drawn: this
    /// runs inside a render pass, and a missing resource in an application's jar
    /// must not become a window with no text in it.
    private boolean opens(FontSource source) {
        if (unusable.contains(source)) {
            return false;
        }
        if (faces.containsKey(source)) {
            return true;
        }
        try {
            faceFor(source);
            return true;
        } catch (RuntimeException e) {
            unusable.add(source);
            LOG.warn(
                    "could not open {}; text asking for it is drawn in {} instead", source, BundledFont.UI.family(), e);
            return false;
        }
    }

    /// How many distinct fonts are open: diagnostics, and what a test asserts
    /// when it wants to know a frame did not open a new one.
    public int openFonts() {
        return fonts.size();
    }

    /// How many typefaces are open.
    public int openFaces() {
        return faces.size() + instances.size();
    }

    /// Whether this font book has been closed.
    public boolean isClosed() {
        return closed;
    }

    /// Closes every font, then every face.
    ///
    /// In that order, and not the other way round: Blend2D and HarfBuzz both keep
    /// references from a font into its face, and closing the face first leaves
    /// them reading unmapped memory. A failure closing one does not stop the
    /// rest: a leaked handle is better than a leaked handle and an unrecoverable
    /// window.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        // Before the flag, so a book closed from the wrong thread is still usable
        // afterwards from the right one. The faces underneath would have refused
        // anyway -- from inside Blend2D's wrapper, one font at a time, after this
        // book had already declared itself closed and cleared its maps.
        requireOwner();
        closed = true;
        RuntimeException failure = null;
        for (var font : fonts.values()) {
            failure = closeQuietly(font, failure);
        }
        fonts.clear();
        for (var face : instances.values()) {
            failure = closeQuietly(face, failure);
        }
        instances.clear();
        for (var face : faces.values()) {
            failure = closeQuietly(face, failure);
        }
        faces.clear();
        if (failure != null) {
            throw failure;
        }
    }

    private static @Nullable RuntimeException closeQuietly(AutoCloseable target, @Nullable RuntimeException failure) {
        try {
            target.close();
            return failure;
        } catch (RuntimeException e) {
            if (failure == null) {
                return e;
            }
            failure.addSuppressed(e);
            return failure;
        } catch (Exception e) {
            var wrapped = new IllegalStateException("could not close " + target, e);
            if (failure == null) {
                return wrapped;
            }
            failure.addSuppressed(wrapped);
            return failure;
        }
    }

    private void requireUsable() {
        if (closed) {
            throw new IllegalStateException("this Fonts has been closed");
        }
        requireOwner();
    }

    /// The thread this book was opened on; see the confinement note on the class.
    private final Thread owner = Thread.currentThread();

    /// Refuses a book used from a thread that did not open it.
    ///
    /// Enforced rather than documented, because the failure of a shared book is
    /// not an exception: [#faces] and [#fonts] are plain `LinkedHashMap`s, so two
    /// threads in [#fontOf] are an unsynchronized map mutation, a lost entry, a
    /// duplicated native face or a corrupted table, and the `Font` it vends is
    /// itself confined, so the eventual failure would surface from inside the
    /// shaper on some later frame, naming a font rather than the book that
    /// leaked it. A server that handed one book to every worker in a pool meets
    /// this exception instead, on the first call.
    private void requireOwner() {
        var current = Thread.currentThread();
        if (current != owner) {
            throw new IllegalStateException("a Fonts belongs to the thread that opened it (" + owner.getName()
                    + "), and this is " + current.getName()
                    + "; a book holds native faces from two libraries that are confined to it."
                    + " Open one book per thread, or render on the thread that opened this one");
        }
    }

    @Override
    public String toString() {
        return "Fonts[" + faces.size() + " face(s), " + fonts.size() + " font(s)" + (closed ? ", closed" : "") + "]";
    }
}
