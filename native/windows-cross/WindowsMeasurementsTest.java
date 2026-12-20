package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Run with the same inputs as WindowsMeasurements and a fresh output directory.
final class WindowsMeasurementsTest {
    public static void main(String[] args) throws IOException {
        var cache = Path.of(args[4]);
        var scratch = Files.createTempDirectory("windows-queries-");
        try {
            var copy = scratch.resolve("queries");
            ArchiveFiles.copyTree(Path.of(args[1]), copy);
            var changed = args.clone();
            changed[1] = copy.toString();
            var query = copy.resolve("WindowsDirectives.c");
            Files.writeString(query, "#include <unistd.h>\n", StandardOpenOption.APPEND);
            reject(changed, "QUERIES.sha256");
            Files.move(query, copy.resolve("PosixDirectives.c"));
            reject(changed, "Expected windows-x64");
            if (Files.exists(cache)) throw new AssertionError("Published an unverified cache");
        } finally {
            ArchiveFiles.removeOutput(scratch);
        }
        WindowsMeasurements.main(args);
        var files = Catalog.unpack(Path.of(args[0]));
        for (var name : CapMeasurements.directives(Path.of(args[1]), ".c")) {
            var cap = name + ".cap";
            if (!Arrays.equals(Files.readAllBytes(cache.resolve(cap)), files.get(cap))) throw new AssertionError(cap);
        }
    }

    private static void reject(String[] args, String message) throws IOException {
        try {
            WindowsMeasurements.main(args);
            throw new AssertionError("Accepted changed Windows queries");
        } catch (IOException expected) {
            if (!expected.getMessage().contains(message)) throw expected;
        }
    }
}
