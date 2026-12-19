package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/// Holds one line across arbitrary process stream writes and flushes. Oversized lines are withheld.
public abstract class RedactedOutput extends OutputStream {
    private final byte[] buffer = new byte[16 * 1024];
    private int size;
    private boolean privateKey;

    /// Receives a nonblank line with controls and credentials removed.
    protected abstract void line(String text) throws IOException;

    @Override
    public void write(int b) throws IOException {
        if (b == '\n') {
            report();
        } else if (size < buffer.length) {
            buffer[size++] = (byte) b;
        }
    }

    @Override
    public void close() throws IOException {
        report();
    }

    private void report() throws IOException {
        if (size == 0) {
            return;
        }
        var raw = new String(buffer, 0, buffer[size - 1] == '\r' ? size - 1 : size, StandardCharsets.UTF_8);
        privateKey |= raw.contains("-----BEGIN ") && raw.contains("PRIVATE KEY-----");
        var line = privateKey || size == buffer.length ? "[redacted]" : LogRedaction.line(raw);
        size = 0;
        if (raw.contains("-----END ") && raw.contains("PRIVATE KEY-----")) {
            privateKey = false;
        }
        if (line.isBlank()) {
            return;
        }
        line(line);
    }
}
