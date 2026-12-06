package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RetainedProbeLimitsTest {

    @ParameterizedTest
    @CsvSource({
        "report, Weekly operations report",
        "article, Choose your workspace language",
        "invoice, Invoice RS-1048"
    })
    void paintsResponsiveDocumentsFromPreparedSources(String fixture, String heading) throws IOException {
        try (var probe = new RetainedDocument(
                LitehtmlProbe.library(),
                resource(fixture + ".html"),
                resource(fixture + ".css"),
                LitehtmlProbe.FIXTURE_IMAGES)) {
            var wide = probe.layout(800, 840);
            var narrow = probe.layout(480, 960);
            var restored = probe.layout(800, 840);

            assertEquals(0xff25756a, wide.image().argb(780, 16));
            assertEquals(0xff27558a, narrow.image().argb(460, 16));
            assertEquals(heading, wide.nodes().getFirst().name());
            assertEquals(wide.nodes(), narrow.nodes());
            assertEquals(
                    -1,
                    wide.image()
                            .pixels()
                            .pixels()
                            .mismatch(restored.image().pixels().pixels()));
        }
    }

    @Test
    void acceptsTheRasterBudgetAfterRejectingInvalidViewports() {
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), "<p>A short note</p>", "")) {
            assertThrows(IllegalArgumentException.class, () -> probe.layout(0, 2048));
            assertThrows(IllegalArgumentException.class, () -> probe.layout(2048, -1));
            assertThrows(IllegalArgumentException.class, () -> probe.layout(2048, 2049));
            assertThrows(IllegalArgumentException.class, () -> probe.layout(Integer.MAX_VALUE, Integer.MAX_VALUE));

            var full = probe.layout(2048, 2048);
            assertEquals(2048, full.image().width());
            assertEquals(2048, full.image().height());
        }
    }

    @Test
    void rejectsOversizeAndNulSourcesBeforeLoadingTheLibrary() {
        var oversize = "x".repeat(1_048_577);
        assertInvalidSource(oversize, "", "HTML");
        assertInvalidSource("<p>text\0tail</p>", "", "HTML");
        assertInvalidSource("", oversize, "CSS");
        assertInvalidSource("", "p\0 { color: red }", "CSS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"background-image: radial-gradient(circle, white, black)", "border: 2px dashed black"})
    void paintFailureKeepsThePreviousRasterAndEndsTheRetainedDocument(String declaration) {
        var html = """
            <style>
              .card { width: 40px; height: 40px; background-color: #482b12; }
              @media (max-width: 400px) { .card { %s; } }
            </style>
            <div class="card"></div>
            """.formatted(declaration);
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "")) {
            var wide = probe.layout(480, 120);
            var failure = assertThrows(IllegalStateException.class, () -> probe.layout(320, 120));
            assertEquals("litehtml layout returned status 2", failure.getMessage());
            assertThrows(IllegalStateException.class, () -> probe.layout(480, 120));
            assertEquals(0xff482b12, wide.image().argb(20, 20));
        }
    }

    private static void assertInvalidSource(String html, String css, String kind) {
        var failure =
                assertThrows(IllegalArgumentException.class, () -> new RetainedDocument(Path.of("unused"), html, css));
        assertEquals("invalid litehtml rehearsal " + kind + " input", failure.getMessage());
    }
}
