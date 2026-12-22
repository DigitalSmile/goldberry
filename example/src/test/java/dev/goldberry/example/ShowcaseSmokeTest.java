package dev.goldberry.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.RendererRequirement;
import dev.goldberry.example.ui.application.ChapterFixture;
import dev.goldberry.html.view.HtmlLayoutView;
import dev.goldberry.render.window.Presentation;
import dev.goldberry.stats.PresentationTally;

@Timeout(30)
class ShowcaseSmokeTest {
    @Test
    void checksTheDestinationBeforeStartingTheWindow() {
        assertThrows(IllegalArgumentException.class, () -> Showcase.main(new String[] {"--smoke"}));
        assertThrows(
                IllegalArgumentException.class, () -> Showcase.main(new String[] {"--smoke", "linux-x64", "auto"}));
        assertThrows(
                IllegalArgumentException.class, () -> ShowcaseSmoke.desktopDrivers("linux-x64", "Linux", "aarch64"));
        assertThrows(
                IllegalArgumentException.class, () -> ShowcaseSmoke.desktopDrivers("windows-x64", "Linux", "amd64"));
        assertEquals(List.of("windows"), ShowcaseSmoke.desktopDrivers("windows-x64", "Windows Server 2022", "amd64"));
        assertEquals(List.of("cocoa"), ShowcaseSmoke.desktopDrivers("macos-aarch64", "Mac OS X", "aarch64"));
        assertEquals(List.of("x11", "wayland"), ShowcaseSmoke.desktopDrivers("linux-aarch64", "Linux", "arm64"));
    }

    @Test
    void rejectsNonDesktopDriversEvenAsFallbacks() {
        var desktop = ShowcaseSmoke.desktopDrivers("linux-x64", "Linux", "x86_64");
        ShowcaseSmoke.checkDriver(desktop, null);
        ShowcaseSmoke.checkDriver(desktop, "x11,wayland");
        for (var invalid : List.of("dummy", "offscreen", "x11,dummy", "cocoa", "x11,")) {
            assertThrows(IllegalArgumentException.class, () -> ShowcaseSmoke.checkDriver(desktop, invalid));
        }
    }

    @Test
    void requiresARealPresentAndRejectsCpuFallback() {
        var tally = new PresentationTally();
        assertThrows(IllegalStateException.class, () -> ShowcaseSmoke.checkPresentation("cpu", tally, 0));
        tally.count(new Presentation.Cpu("GPU disabled"));
        ShowcaseSmoke.checkPresentation("cpu", tally, 0);
        assertThrows(IllegalStateException.class, () -> ShowcaseSmoke.checkPresentation("gpu", tally, 0));

        var gpu = new PresentationTally();
        gpu.count(new Presentation.Gpu("metal"));
        assertThrows(IllegalStateException.class, () -> ShowcaseSmoke.checkPresentation("gpu", gpu, 0));
        ShowcaseSmoke.checkPresentation("gpu", gpu, 1);
        gpu.count(new Presentation.Cpu("GPU lost"));
        assertThrows(IllegalStateException.class, () -> ShowcaseSmoke.checkPresentation("gpu", gpu, 1));
        assertThrows(IllegalStateException.class, () -> ShowcaseSmoke.checkPresentation("cpu", gpu, 1));
    }

    @Test
    void opensTheActualPreviewButRejectsItsWidgetFallback() {
        RendererRequirement.enforce();
        assumeFalse(HtmlLayoutView.isAvailable(), "requires a missing native HTML classifier");
        var check = new ShowcaseSmoke("linux-x64", "cpu");
        try (var fixture = new ChapterFixture();
                var session = fixture.window("html")) {
            session.frame();
            assertFalse(check.advance(session.host()));
            // X11 can expose the prior frame before the dialog has a layout.
            assertTrue(session.host().anchor("html-offline-pane").isEmpty());
            assertFalse(check.advance(session.host()));
            assertThrows(IllegalStateException.class, check::finish);
            session.advance(Duration.ofMillis(250));
            assertTrue(session.byId("html-offline-dialog").isPresent());
            var error = assertThrows(IllegalStateException.class, () -> check.advance(session.host()));
            assertTrue(error.getMessage().contains("fell back"), error::getMessage);
            assertThrows(IllegalStateException.class, check::finish);
        }
    }
}
