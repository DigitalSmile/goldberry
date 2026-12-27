package dev.goldberry.render.backend.sdl3.dragout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.input.dragout.DragOffer;
import dev.goldberry.input.dragout.DragOperation;
import dev.goldberry.natives.desktop.dragout.DragAction;
import dev.goldberry.render.clipboard.UriList;
import dev.goldberry.render.dragout.OfferedData;
import dev.goldberry.render.model.DisplayScale;

/// What an offer looks like to X11 and Wayland targets, without either.
@DisplayName("a drag out, as the platform's targets see the offer")
class DragOutDataTest {

    @Test
    @DisplayName("offers UTF8_STRING beside UTF-8 text, for the clients that ask by the old name")
    void utf8String() {
        var data = DragOutData.data(DragOffer.text("Frame 7"));

        assertEquals(List.of(OfferedData.TEXT_UTF8, OfferedData.TEXT, "UTF8_STRING"), data.types());
        assertArrayEquals("Frame 7".getBytes(StandardCharsets.UTF_8), data.bytes("UTF8_STRING"));
    }

    @Test
    @DisplayName("UTF8_STRING serves the application's UTF-8 bytes with or without built-in text")
    void customUtf8() {
        var utf8 = "café".getBytes(StandardCharsets.UTF_8);
        var offer = DragOffer.data(OfferedData.TEXT_UTF8, () -> utf8);
        var data = DragOutData.data(offer);

        assertArrayEquals(utf8, data.bytes("UTF8_STRING"));
        assertEquals(List.of(OfferedData.TEXT_UTF8, "UTF8_STRING"), data.types());
        var overridden = DragOutData.data(offer.withText("plain"));
        assertEquals(List.of(OfferedData.TEXT_UTF8, OfferedData.TEXT, "UTF8_STRING"), overridden.types());
        assertArrayEquals(utf8, overridden.bytes("UTF8_STRING"));
    }

    @Test
    @DisplayName("answers null for a type it does not offer")
    void notOffered() {
        assertEquals(null, DragOutData.data(DragOffer.text("x")).bytes("image/png"));
    }

    @Test
    @DisplayName("writes an image to a PNG file as well, for the targets that take only files")
    void imageAsFile() throws Exception {
        var png = new byte[] {(byte) 0x89, 'P', 'N', 'G'};
        var offer = DragOutData.withImageFile(DragOffer.image(() -> png));

        assertEquals(1, offer.files().size());
        Path file = offer.files().getFirst();
        assertTrue(file.getFileName().toString().endsWith(".png"));
        assertArrayEquals(png, Files.readAllBytes(file));
        var types = DragOutData.data(offer).types();
        assertEquals(List.of(UriList.MIME, OfferedData.PNG), types);
        Files.deleteIfExists(file);
    }

    @Test
    @DisplayName("exit cleans up only the platform's generated drag images")
    void generatedFilesExpireAtExit(@TempDir Path folder) throws Exception {
        var supplied = Files.writeString(folder.resolve("supplied.png"), "keep me");
        var process = new ProcessBuilder(
                        ProcessHandle.current().info().command().orElseThrow(),
                        "-Djava.io.tmpdir=" + folder,
                        "-cp",
                        System.getProperty("java.class.path"),
                        DragSource.class.getName(),
                        supplied.toString())
                .inheritIO()
                .start();
        try {
            assertTrue(process.waitFor(Duration.ofSeconds(30)), "drag source did not exit");
            assertEquals(0, process.exitValue());
        } finally {
            process.destroyForcibly();
        }
        try (var files = Files.list(folder)) {
            assertEquals(
                    List.of(supplied),
                    files.filter(p -> p.toString().endsWith(".png")).toList());
        }
        assertEquals("keep me", Files.readString(supplied));
    }

    static final class DragSource {
        static void main(String[] args) throws Exception {
            var image = DragOffer.image(() -> new byte[] {1, 2, 3});
            var generated = DragOutData.withImageFile(image).files().getFirst();
            assertEquals(Path.of(args[0]).getParent(), generated.getParent());
            var supplied = image.withFiles(Path.of(args[0]));
            assertSame(supplied, DragOutData.withImageFile(supplied));
            assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(generated));
        }
    }

    @Test
    @DisplayName("an exported picture keeps its named file and encodes only on request")
    void exportedPicture(@TempDir Path folder) throws Exception {
        var png = new byte[] {(byte) 0x89, 'P', 'N', 'G'};
        var file = Files.write(folder.resolve("goldberry-picture.png"), png);
        var encoded = new AtomicInteger();
        var offer = DragOffer.files(file).withImage(() -> {
            encoded.incrementAndGet();
            return png;
        });

        var data = DragOutData.data(DragOutData.withImageFile(offer));
        assertArrayEquals(UriList.of(file).encode(), data.bytes(UriList.MIME));
        assertEquals(0, encoded.get());
        assertArrayEquals(png, data.bytes(OfferedData.PNG));
        assertEquals(1, encoded.get());
    }

    @Test
    @DisplayName("a failed image supplier leaves the original offer available")
    void failedImage() {
        var offer = DragOffer.image(() -> {
            throw new IllegalStateException("encode");
        });

        assertSame(offer, DragOutData.withImageFile(offer));
    }

    @Test
    @DisplayName("names the operations in the platform's words and back")
    void operations() {
        var offer = DragOffer.text("x").allowing(DragOperation.COPY, DragOperation.MOVE);

        assertEquals(EnumSet.of(DragAction.COPY, DragAction.MOVE), DragOutData.actions(offer));
        assertEquals(DragOperation.LINK, DragOutData.operation(DragAction.LINK));
        assertNull(DragOutData.operation(null));
    }

    @Test
    @DisplayName("leaves an offer without an image as it is")
    void noImage() {
        var offer = DragOffer.text("x");

        assertSame(offer, DragOutData.withImageFile(offer));
    }

    @Test
    @DisplayName("takes a whole display scale as the picture's, and 1 for a fractional one")
    void wholeScale() {
        assertEquals(1, DragOutData.wholeScale(new DisplayScale(1f)));
        assertEquals(2, DragOutData.wholeScale(new DisplayScale(2f)));
        assertEquals(1, DragOutData.wholeScale(new DisplayScale(1.25f)));
    }
}
