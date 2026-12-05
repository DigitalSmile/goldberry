package dev.goldberry.assets.prepare;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/// An upstream download pinned by version and SHA-256 checksum.
///
/// Both, because they answer different questions. The version says which release
/// was chosen; the checksum says that what arrived is that release. A git tag can
/// be moved and a release asset can be replaced — GitHub allows both — and an
/// asset that changed underneath us would change how every application using the
/// toolkit renders, silently, with no version number moving.
///
/// This is the same discipline the native upstreams are pinned with. It lives
/// in Java rather than in `gradle/libs.versions.toml` because a version catalog
/// holds versions and has nowhere to put a checksum, an archive layout, or the
/// list of entries worth extracting — and splitting those across two files is how
/// they drift apart.
///
/// @param name       short id, used for the cached archive's filename
/// @param version    the upstream release
/// @param url        where to fetch the archive
/// @param sha256     the archive's expected SHA-256, lowercase hex
/// @param extract    archive entry -> path under the generated resource root
/// @param licence    archive entry -> filename under `licenses/`, when the
///                   archive carries its own licence text
/// @param licenceUrl where to fetch the licence text when the archive does not
///                   carry one; null otherwise
/// @param licenceAs  filename under `licenses/` for [#licenceUrl]
/// @param packaging  whether [#url] is an archive to extract from or the one
///                   file the asset is
public record Asset(
        String name,
        String version,
        String url,
        String sha256,
        Map<String, String> extract,
        Map<String, String> licence,
        String licenceUrl,
        String licenceAs,
        Packaging packaging) {

    /// What the pinned URL downloads.
    ///
    /// Most upstreams publish a release archive and the manifest names the
    /// entries worth taking out of it. Some publish **no** archive holding only
    /// the font: Noto's emoji release has no assets at all, and its source zip
    /// is the whole repository — hundreds of megabytes of PNGs for one 5 MB
    /// file. So the asset pins the file itself, by the tag in its URL and by its
    /// checksum, which is the same promise an archive's checksum makes.
    public enum Packaging {

        /// A zip archive; [Asset#extract] maps entries in it to resources.
        ZIP,

        /// The download **is** the resource. [Asset#extract] holds at most one
        /// entry, keyed by the upstream file name for the reader's benefit — or
        /// none, for a file that is compiled rather than shipped, as Lucide's
        /// archive is — and [Asset#licence] is empty because there is no archive
        /// to take a licence out of.
        FILE
    }

    /// Defines a ZIP download and the resources to extract from it.
    ///
    /// @param name short name used for the cached archive
    /// @param version upstream release
    /// @param url archive download URL
    /// @param sha256 expected lowercase SHA-256 digest
    /// @param extract archive entries mapped to generated resource paths, or null for none
    /// @param licence archive entries mapped to licence filenames, or null for none
    /// @param licenceUrl external licence URL, or null when unused
    /// @param licenceAs filename for the external licence, or null when unused
    public Asset(
            String name,
            String version,
            String url,
            String sha256,
            Map<String, String> extract,
            Map<String, String> licence,
            String licenceUrl,
            String licenceAs) {
        this(name, version, url, sha256, extract, licence, licenceUrl, licenceAs, Packaging.ZIP);
    }

    /// Validates the pin and takes immutable copies of the entry maps. A null
    /// map means empty. A file download permits at most one resource and
    /// obtains any licence text separately.
    public Asset {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(sha256, "sha256");
        if (!sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    name + ": a SHA-256 is 64 lowercase hex characters, and \"" + sha256
                            + "\" is not one");
        }
        extract = Map.copyOf(extract == null ? Map.of() : extract);
        licence = Map.copyOf(licence == null ? Map.of() : licence);
        if ((licenceUrl == null) != (licenceAs == null)) {
            throw new IllegalArgumentException(
                    name + ": a licence URL and its destination filename go together");
        }
        Objects.requireNonNull(packaging, "packaging");
        if (packaging == Packaging.FILE && (extract.size() > 1 || !licence.isEmpty())) {
            // A single file is at most one resource, and there is no archive to
            // find a licence entry in. Refused here, where the manifest is
            // written, rather than discovered by a build that extracted nothing.
            throw new IllegalArgumentException(
                    name + ": a single-file asset is at most one resource and carries no licence entry");
        }
    }

    /// The filename the download is cached under.
    ///
    /// A single file keeps its own extension, so the cache directory says what
    /// each entry is: `noto-emoji.ttf` beside `inter.zip`.
    ///
    /// @return the cache filename derived from the asset name and packaging
    public String archiveName() {
        return switch (packaging) {
            case ZIP -> name + ".zip";
            case FILE -> {
                var file = url.substring(url.lastIndexOf('/') + 1);
                var dot = file.lastIndexOf('.');
                yield dot < 0 ? name : name + file.substring(dot);
            }
        };
    }

    // ------------------------------------------------------------------------
    // The manifest.
    //
    // The faces the text stack ships, then the icon set. Every
    // checksum here was computed from the archive that was actually downloaded
    // and used — not copied from a release page, which would only prove the
    // release page and the download agree with each other.
    // ------------------------------------------------------------------------

    /// Inter — the embedded UI face.
    ///
    /// The variable file **and** the SemiBold static instance, which is two
    /// weights rather than one axis.
    ///
    /// The design system ships **exactly two weights**, 400 and 600, so the
    /// SemiBold stays a static file: the weight every heading and button draws
    /// is opened as it is, with no instancing pass. Any other weight is pinned
    /// from the variable file at run time, once per weight, by HarfBuzz's
    /// instancer; Blend2D reads no `gvar` and would draw a variable face's
    /// default whatever it was told.
    ///
    /// ## And the italics, which are two more files for the same reason
    ///
    /// An italic is a **face** and not a transform: Inter's italic is drawn, with
    /// different letterforms — a single-storey `a`, a cursive `f` — and the
    /// alternative available without a file is shearing the upright glyphs, which
    /// is a *synthetic oblique* and a decision about type design rather than a
    /// workaround.
    ///
    /// Two of them rather than one, because the matrix has to close: a stylesheet
    /// that writes `font-weight: 600; font-style: italic` on a heading must get
    /// something that is both, and "the nearest of the three we shipped" is how a
    /// design system acquires a weight nobody chose. Two weights × two styles is
    /// four files and 830 KB more, which is the same trade the second weight took.
    public static final Asset INTER = new Asset(
            "inter",
            "4.1",
            "https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip",
            "9883fdd4a49d4fb66bd8177ba6625ef9a64aa45899767dde3d36aa425756b11e",
            Map.of("InterVariable.ttf", "fonts/InterVariable.ttf",
                    "extras/ttf/Inter-SemiBold.ttf", "fonts/Inter-SemiBold.ttf",
                    "extras/ttf/Inter-Italic.ttf", "fonts/Inter-Italic.ttf",
                    "extras/ttf/Inter-SemiBoldItalic.ttf", "fonts/Inter-SemiBoldItalic.ttf"),
            Map.of("LICENSE.txt", "inter.txt"),
            null,
            null);

    /// JetBrains Mono — the embedded code face.
    public static final Asset JETBRAINS_MONO = new Asset(
            "jetbrains-mono",
            "2.304",
            "https://github.com/JetBrains/JetBrainsMono/releases/download/v2.304/JetBrainsMono-2.304.zip",
            "6f6376c6ed2960ea8a963cd7387ec9d76e3f629125bc33d1fdcd7eb7012f7bbf",
            Map.of("fonts/variable/JetBrainsMono[wght].ttf", "fonts/JetBrainsMono.ttf"),
            Map.of("OFL.txt", "jetbrains-mono.txt"),
            null,
            null);

    /// Noto Color Emoji — the emoji slot.
    ///
    /// **The COLRv1 build**, `Noto-COLRv1.ttf`. Google publishes the same
    /// pictures two ways and the choice between them is the one the toolkit
    /// always makes for an emoji face: the `CBDT` build is 10.7 MB of 136-pixel bitmap strikes that
    /// blur at any size above that, and the COLRv1 build is 5 MB of outlines,
    /// gradients and transforms that are crisp at every scale. The toolkit draws
    /// the paint graph itself (`text.font.sfnt.ColorPaints`).
    ///
    /// **A single file, not an archive.** The release has no assets and its
    /// source zip is the whole repository, so the font is pinned by the tag in
    /// its URL and by its checksum ([Packaging#FILE]). Since the Unicode 18.0
    /// release the tags are named by date and Unicode version, and the version
    /// here is the 2D fonts' own (`head.fontRevision`); the 3D set beside them
    /// is versioned apart and not used.
    ///
    /// SIL OFL 1.1 — the font's own `LICENSE`, fetched from the same tag.
    public static final Asset NOTO_EMOJI = new Asset(
            "noto-emoji",
            "2.057",
            "https://raw.githubusercontent.com/googlefonts/noto-emoji/v2026-09-24-unicode18_0/2D/fonts/Noto-COLRv1.ttf",
            "b8e25ea68db82f9e4d0aee921f4420be2be39887bd5c893a2ad98710531f9d0c",
            Map.of("Noto-COLRv1.ttf", "fonts/NotoColorEmoji.ttf"),
            Map.of(),
            "https://raw.githubusercontent.com/googlefonts/noto-emoji/v2026-09-24-unicode18_0/2D/fonts/LICENSE",
            "noto-emoji.txt",
            Packaging.FILE);

    /// Unicode's `emoji-test.txt` — which **group** each emoji is in.
    ///
    /// Not a font and not shipped as itself: the showcase's Emoji screen sorts
    /// its sheet into Unicode's ten groups ("Smileys & Emotion", "Flags", …),
    /// and the JDK carries every emoji property but that one. So the file is
    /// compiled by [CatalogCompiler] into a table of code point and group, and
    /// nothing is extracted.
    ///
    /// Version 18.0, the Unicode version Noto's pinned release draws. The JDK's
    /// own tables may be behind it (Java 25's are Unicode 16.0), which costs
    /// nothing: a code point the JDK does not call an emoji is never looked up,
    /// so the sheet shows the newer emoji when the JDK learns them.
    public static final Asset UNICODE_EMOJI = new Asset(
            "unicode-emoji",
            "18.0",
            "https://unicode.org/Public/18.0.0/emoji/emoji-test.txt",
            "8f3735cda1f92a779d78af67cf86066bb1f07143dc22f2ac29394d9bc57ab21a",
            Map.of(),
            Map.of(),
            "https://www.unicode.org/license.txt",
            "unicode.txt",
            Packaging.FILE);

    /// Lucide — the icon set.
    ///
    /// [IconCompiler] compiles the SVGs into one path table. The metadata adds
    /// aliases for renamed icons.
    public static final Asset LUCIDE = new Asset(
            "lucide",
            "1.88.0",
            "https://github.com/lucide-icons/lucide/releases/download/1.88.0/lucide-icons-1.88.0.zip",
            "0a717661e8e7aa813777464c2ede2a83b1bfd43314f68a5a801f292a5c57bbe3",
            Map.of(),
            Map.of(),
            "https://raw.githubusercontent.com/lucide-icons/lucide/1.88.0/LICENSE",
            "lucide.txt");

    /// Everything Goldberry bundles.
    /// SCOWL's `en_US` Hunspell dictionary — the showcase's spelling.
    ///
    /// **The showcase's alone.** No toolkit artifact ships a dictionary,
    /// because their licences differ by language and an application brings its
    /// own. The showcase bundles this one so its Spelling card has words to
    /// check. SCOWL's size 60 list, the one Hunspell calls official for American
    /// English; the licence is SCOWL's permission notice and Geoff Kuenning's
    /// BSD licence for the affix file, both in its README.
    public static final Asset SCOWL_EN_US = new Asset(
            "scowl-en-us",
            "2026.02.25",
            "https://github.com/en-wl/wordlist/releases/download/rel-2026.02.25/hunspell-en_US-2026.02.25.zip",
            "ac8e73310e951d88c52c2cf2ba54ceaca34f8486a81630ac8a75dc5f931179f9",
            Map.of("en_US.aff", "spelling/en_US.aff", "en_US.dic", "spelling/en_US.dic"),
            Map.of("README_en_US.txt", "scowl.txt"),
            null,
            null);

    /// {@return the immutable list of asset pins in manifest order}
    public static List<Asset> all() {
        return List.of(INTER, JETBRAINS_MONO, NOTO_EMOJI, LUCIDE, UNICODE_EMOJI, SCOWL_EN_US);
    }
}
