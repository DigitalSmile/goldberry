package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/// Launches the private CE driver directly so cmd.exe never expands application paths or options.
final class WindowsHost {
    static final String DRIVER = "lib/svm/bin/native-image.exe";

    private WindowsHost() {}

    /// Native Image expands UTF-8 response files before parsing options. Keep the process command
    /// short even when the application's module path alone exceeds the Windows command line limit.
    static List<String> driver(Path jdk, Path file, List<String> arguments) throws IOException {
        var text = new StringBuilder();
        for (var argument : arguments) {
            if (argument.chars().anyMatch(Character::isISOControl)) {
                throw new IOException("Native Image arguments must not contain control characters");
            }
            text.append('"').append(argument.replace("\\", "\\\\").replace("\"", "\\\"")).append("\"\n");
        }
        Files.writeString(file, text, StandardOpenOption.CREATE_NEW);
        return List.of(jdk.resolve(DRIVER).toString(), "@" + file.toAbsolutePath());
    }
}
