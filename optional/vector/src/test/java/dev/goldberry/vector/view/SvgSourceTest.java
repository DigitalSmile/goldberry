package dev.goldberry.vector.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.vector.Svg;

class SvgSourceTest {

    @Test
    void oversizedFile(@TempDir Path directory) throws IOException {
        var path = directory.resolve("large.svg");
        try (var file = Files.newByteChannel(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            file.position(Svg.MAX_DOCUMENT_BYTES);
            file.write(ByteBuffer.allocate(1));
        }
        assertThrows(UncheckedIOException.class, () -> SvgSource.file(path).read());
    }

    @Test
    void stopsReadingAndClosesAnOversizedResource() {
        var input = new OversizedResource();
        var loader = new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                assertEquals("large.svg", name);
                return input;
            }
        };
        assertThrows(
                UncheckedIOException.class,
                () -> SvgSource.parse("classpath:large.svg", loader).read());
        assertEquals(Svg.MAX_DOCUMENT_BYTES + 1, input.read);
        assertTrue(input.closed);
    }

    private static final class OversizedResource extends InputStream {
        private int read;
        private boolean closed;

        @Override
        public int read(byte[] buffer, int offset, int length) {
            var remaining = Svg.MAX_DOCUMENT_BYTES + 2 - read;
            if (remaining == 0) {
                return -1;
            }
            var count = Math.min(remaining, length);
            read += count;
            return count;
        }

        @Override
        public int read() {
            return read++ < Svg.MAX_DOCUMENT_BYTES + 2 ? 0 : -1;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
