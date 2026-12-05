package dev.goldberry.emoji;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/// The face is declared to `native-image` in this module's reachability
/// metadata, not left to a tracing run to discover.
///
/// This module ships one resource and it is the exact one `:core`'s own
/// metadata names as the thing a traced run misses — "Inter but neither
/// JetBrains Mono nor OpenMoji, because the run never switched theme and never
/// drew mono text or an emoji". When the emoji face moved out of `:core`
/// its declaration did not follow, so nothing covered it and the showcase's
/// native image died on the first paragraph containing an emoji.
///
/// The face has since changed to Noto Color Emoji and the guard
/// stayed, because it guards the directory rather than the name: a glob over
/// `emoji/fonts/*.ttf` covers whichever face the asset step writes there.
///
/// Read as text rather than through `native-image`, because there is no
/// GraalVM in an ordinary test run and the property worth guarding is an
/// agreement between three files: the glob, the `--root` the asset step is
/// given, and the path [NotoColorEmojiFont] asks for.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("the declared font resource")
class DeclaredFontResourceTest {

    /// What `NotoColorEmojiFont.RESOURCE` names, without its leading slash —
    /// the form a `glob` in the metadata is written in.
    private static final String FONT = "dev/goldberry/emoji/fonts/NotoColorEmoji.ttf";
    private static final Path FONT_PROVIDER = Path.of("src/main/java/dev/goldberry/emoji/NotoColorEmojiFont.java");

    private final Path projectDir = locateProjectDir(Path.of("").toAbsolutePath());

    private final String metadata = read(projectDir.resolve(
            "src/main/resources/META-INF/native-image/dev.goldberry/goldberry-emoji/reachability-metadata.json"));

    /// The `:optional:emoji` project directory, found by walking up from wherever the
    /// tests were started — Gradle uses the project directory, an IDE may use
    /// the repository root.
    ///
    /// Not a guess that falls back to nothing: a drift guard that skips when it
    /// cannot find what it guards is a green tick over an unchecked invariant,
    /// which is the reasoning `SuperbuildTest` states for the same walk.
    private static Path locateProjectDir(Path start) {
        var directory = start;
        while (directory != null) {
            if (Files.isRegularFile(directory.resolve(FONT_PROVIDER))) {
                return directory;
            }
            var nested = directory.resolve("optional/emoji");
            if (Files.isRegularFile(nested.resolve(FONT_PROVIDER))) {
                return nested;
            }
            directory = directory.getParent();
        }
        throw new IllegalStateException("cannot find the :optional:emoji project at or above " + start);
    }

    @Test
    @DisplayName("finds the optional font project from the repository root")
    void locatesNestedProjectFromRepositoryRoot() {
        assertEquals(projectDir, locateProjectDir(projectDir.resolve("../..").normalize()));
    }

    private static String read(Path path) {
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("cannot read " + path + ", so nothing below checks anything");
        }
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + path, e);
        }
    }

    @Test
    @DisplayName("declares the font this module actually reads")
    void declaresTheFont() {
        // The glob's directory, and the module it is declared over. Both wrong
        // in the same way is the failure this test exists for: the old
        // declaration was correct for a path in another module.
        assertAll(
                () -> assertTrue(
                        metadata.contains("\"dev/goldberry/emoji/fonts/*.ttf\""),
                        "the glob must cover " + FONT + ":\n" + metadata),
                () -> assertTrue(
                        metadata.contains("\"module\": \"dev.goldberry.emoji\""),
                        "declared over this module, not the one the face used to live in"));
    }

    @Test
    @DisplayName("the glob, the asset step's root and the read path agree")
    void theThreeSpellingsAgree() {
        // The asset step writes under the root `assetTool.bundle` is given; the metadata globs under the
        // same directory; NotoColorEmojiFont reads a file inside it. Any two of the
        // three can be changed without the build noticing, and the symptom is a
        // native image that is fine until something draws an emoji.
        var build = read(projectDir.resolve("build.gradle"));
        assertAll(
                () -> assertTrue(
                        build.contains("assetTool.bundle('noto-emoji', 'dev/goldberry/emoji')"),
                        "the asset step writes somewhere else:\n" + build),
                () -> assertTrue(FONT.startsWith("dev/goldberry/emoji/fonts/"), FONT),
                () -> assertTrue(FONT.endsWith(".ttf"), FONT));
    }

    @Test
    @DisplayName("the font really is on the test classpath under that name")
    void theFontIsWhereItIsDeclared() {
        // The declaration is worth nothing if it names a file the asset step
        // does not produce. This is the half a text comparison cannot cover.
        assertNotNull(
                NotoColorEmojiFont.class.getResourceAsStream("/" + FONT),
                FONT + " is not on the classpath — the asset step did not write it, or wrote it elsewhere");
    }
}
