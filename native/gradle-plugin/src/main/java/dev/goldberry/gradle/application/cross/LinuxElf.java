package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/// Records the linked executable's requirements without loading it on the host.
final class LinuxElf {
    private static final Pattern NEEDED = Pattern.compile("\\(NEEDED\\).*?\\[([^]]+)]");
    private static final Pattern GLIBC = Pattern.compile("Name: GLIBC_([0-9.]+)\\s");

    private LinuxElf() {}

    static Map<String, Object> inspect(String target, Path image, Path work) throws IOException {
        return inspect(target, image, work, "readelf");
    }

    static Map<String, Object> inspect(String target, Path image, Path work, String reader) throws IOException {
        var process = new ProcessBuilder(reader, "-W", "-l", "-d", "-V", image.toString());
        process.environment().put("LC_ALL", "C");
        try {
            return requirements(LinuxTarget.of(target), new HostChecks(Files.createDirectories(work)).run(process, 30));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted checking " + target + " ELF", interrupted);
        }
    }

    static Map<String, Object> requirements(LinuxTarget profile, String output) throws IOException {
        if (!output.contains("[Requesting program interpreter: " + profile.loader + "]")
                || output.contains("(RPATH)") || output.contains("(RUNPATH)")) {
            throw new IOException("Expected " + profile.loader + " and no embedded library search paths");
        }
        var segments = output.lines().map(String::strip).filter(line -> line.startsWith("LOAD ")).toList();
        // GNU ld can give the read-only x64 header segment 4 KiB alignment.
        if (segments.isEmpty() || segments.stream().anyMatch(line -> !line.endsWith(" 0x10000")
                && !(profile == LinuxTarget.X64 && line.endsWith(" 0x1000")))) {
            throw new IOException("Unexpected load segment alignment for " + profile.id);
        }
        var libraries = new ArrayList<String>();
        var needed = NEEDED.matcher(output);
        while (needed.find()) {
            var library = needed.group(1);
            if (library.contains("/") || library.contains("\\") || library.contains(":")) {
                throw new IOException("Embedded path in Linux dependency " + library);
            }
            libraries.add(library);
        }
        var glibc = GLIBC.matcher(output).results().map(match -> match.group(1))
                .map(Runtime.Version::parse).max(Runtime.Version::compareTo);
        if (glibc.isEmpty() || !libraries.contains("libc.so.6")) throw new IOException("Missing glibc requirements");
        return Map.of("interpreter", profile.loader, "needed", List.copyOf(libraries), "glibc", glibc.get().toString());
    }
}
