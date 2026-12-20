package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.util.List;

import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.RedactedOutput;

/// Buffers one native-image stream until a whole line can be checked, including across Gradle flushes.
final class NativeImageOutput extends RedactedOutput {
    private static final List<String> PHASES = List.of("[1/8] Initializing", "[2/8] Performing analysis",
            "[3/8] Building universe", "[4/8] Parsing methods", "[5/8] Inlining methods",
            "[6/8] Compiling methods", "[7/8] Laying out methods", "[8/8] Creating image");

    private final BuildProgress progress;
    private String error;

    NativeImageOutput(BuildProgress progress) {
        this.progress = progress;
    }

    String error() {
        return error;
    }

    @Override
    protected void line(String line) throws IOException {
        progress.toolOutput(line);
        if (error == null && (line.startsWith("Error:") || line.contains("error:") || line.contains("undefined reference"))) {
            error = line;
        }
        if (line.startsWith("=== Image generator watchdog detected no activity.")) {
            progress.checkpoint("Native Image builder watchdog detected no activity.");
        } else if (line.startsWith("=== Image generator watchdog is aborting image generation.")) {
            progress.checkpoint("Native Image builder watchdog is aborting image generation.");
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
