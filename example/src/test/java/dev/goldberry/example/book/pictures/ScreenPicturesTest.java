package dev.goldberry.example.book.pictures;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;

import dev.goldberry.RendererRequirement;
import dev.goldberry.example.ShowcaseScene;
import dev.goldberry.golden.GoldenImage;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.text.font.Fonts;

/// The showcase screens the guide shows, in both shades at twice the detail.
///
/// The same screens `GalleryGoldenTest` holds goldens of, through the same
/// [ShowcaseScene], at the gallery's sizes; what differs is the scale, the two
/// shades, and the font book rather than the one-font renderer, because a
/// picture in the guide is of what the application draws and the application
/// opens a book. Held to the renderer the way the widget pictures are
/// (`-Dgoldberry.golden.update=true` retakes them).
///
/// Not every screen: the ones whose subject a picture can show. The Web screen
/// is a picture of a page that is not there, the GPU screen needs a
/// device, the Canvas screen is pinned at one scale, and the media screens are
/// stills of a player at rest, which `MediaPicturesTest` in `:media` takes of a
/// real clip instead.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScreenPicturesTest {

    private static final Path BOOK_IMAGES =
            Path.of("..", "book", "src", "images").toAbsolutePath().normalize();

    /// A screen the guide pictures, its logical size and where its pictures live.
    record ScreenPicture(String screen, int width, int height, Path images) {

        ScreenPicture(String screen, int width, int height) {
            this(screen, width, height, BOOK_IMAGES);
        }

        String file(Shade shade) {
            return "screen-" + screen + "-" + shade.suffix() + ".webp";
        }
    }

    static final List<ScreenPicture> SCREENS = List.of(
            new ScreenPicture("buttons", 1200, 1000),
            new ScreenPicture("panels", 1200, 900),
            new ScreenPicture("markdown", 1200, 1000),
            new ScreenPicture("html", 1200, 1000),
            new ScreenPicture("overlays", 1200, 900),
            new ScreenPicture("forms", 1200, 1500),
            new ScreenPicture("navigation", 1200, 900),
            new ScreenPicture("collections", 1200, 1040),
            new ScreenPicture("charts", 1200, 900),
            new ScreenPicture(
                    "plots",
                    1360,
                    1400,
                    Path.of("..", "docs", "snapshot", "images").toAbsolutePath().normalize()));

    private ShowcaseScene scene;
    private Fonts fonts;

    @BeforeAll
    void setUp() {
        RendererRequirement.enforce();
        scene = new ShowcaseScene();
        fonts = Fonts.bundled();
    }

    @AfterAll
    void tearDown() {
        if (fonts != null) {
            fonts.close();
        }
        if (scene != null) {
            scene.close();
        }
    }

    @TestFactory
    Stream<DynamicTest> journeyWorkflows() {
        return Stream.of(Shade.values())
                .flatMap(shade -> Stream.of("company", "settings", "journal")
                        .map(page -> DynamicTest.dynamicTest(page + "-" + shade.suffix(), () -> {
                            var file = Path.of(
                                    "..",
                                    "docs",
                                    "snapshot",
                                    "images",
                                    "journey-" + page + "-" + shade.suffix() + ".webp");
                            GoldenImage.assertMatchesAtOneScale(file, 1200, 900, 1, (size, scale) -> {
                                try (var session = Offscreen.of(size)
                                        .scale(scale)
                                        .stylesheets(scene.stylesheets(shade.theme()))
                                        .fonts(fonts)
                                        .session(scene.root("journey"))) {
                                    switch (page) {
                                        case "settings" ->
                                            session.click("journey-settings").click("journey-save");
                                        case "journal" -> {
                                            session.click("journey-journal");
                                            session.focus("journal-entry");
                                            session.type(" We leave at dawn.");
                                            session.click("journal-review");
                                        }
                                        case "company" ->
                                            session.click("company-filter").type("shire");
                                    }
                                    return session.advance(Duration.ofMillis(500))
                                            .frame();
                                }
                            });
                        })));
    }

    @TestFactory
    @DisplayName("a screen's picture is what the application draws")
    Stream<DynamicTest> everyScreenIsCurrent() {
        return SCREENS.stream()
                .flatMap(picture -> Stream.of(Shade.values())
                        .map(shade -> DynamicTest.dynamicTest(picture.file(shade), () -> {
                            var physical = new PhysicalSize(
                                    Math.round(picture.width() * PictureCamera.SCALE),
                                    Math.round(picture.height() * PictureCamera.SCALE));
                            GoldenImage.assertMatchesAtOneScale(
                                    picture.images().resolve(picture.file(shade)),
                                    physical.width(),
                                    physical.height(),
                                    PictureCamera.SCALE,
                                    (size, scale) -> Offscreen.of(size)
                                            .scale(scale)
                                            .stylesheets(scene.stylesheets(shade.theme()))
                                            .fonts(fonts)
                                            .render(scene.root(picture.screen())));
                        })));
    }
}
