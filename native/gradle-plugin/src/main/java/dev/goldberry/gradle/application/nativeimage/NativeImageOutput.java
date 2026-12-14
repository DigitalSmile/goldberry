package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.LogRedaction;

/// Buffers one native-image stream until a whole line can be checked, including across Gradle flushes.
final class NativeImageOutput extends OutputStream {
    private static final List<String> PHASES = List.of("[1/8] Initializing", "[2/8] Performing analysis",
            "[3/8] Building universe", "[4/8] Parsing methods", "[5/8] Inlining methods",
            "[6/8] Compiling methods", "[7/8] Laying out methods", "[8/8] Creating image");

    private final BuildProgress progress;
    private final byte[] buffer = new byte[16 * 1024];
    private int size;
    private boolean privateKey;
    private String error;

    NativeImageOutput(BuildProgress progress) {
        this.progress = progress;
    }

    String error() {
        return error;
    }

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
        progress.toolOutput(line);
        if (error == null && (line.startsWith("Error:") || line.contains("error:") || line.contains("undefined reference"))) {
            error = line;
        }
        for (var phase = 0; phase < PHASES.size(); phase++) {
            var label = PHASES.get(phase);
            if (line.startsWith(label + "...")) {
                progress.phase(phase + 1, PHASES.size(), label);
                break;
            }
        }
    }
}
