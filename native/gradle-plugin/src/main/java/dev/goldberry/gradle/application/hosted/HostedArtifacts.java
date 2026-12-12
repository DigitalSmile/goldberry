package dev.goldberry.gradle.application.hosted;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import groovy.json.JsonException;
import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;

/// Validates hosted output before making it available under the selected target.
final class HostedArtifacts {

    static final long MAX_DOWNLOAD_BYTES = 520L * 1024 * 1024;
    static final long MAX_EXECUTABLE_BYTES = 512L * 1024 * 1024;
    private static final String MANIFEST = "manifest.json";
    private static final String LOG = "smoke.log";
    private static final String TAR = "payload.tar";
    private static final String EXE = "payload.exe";
    private static final String WINDOWS_TARGET = "windows-x64";
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern UNSAFE_NAME = Pattern.compile("[<>:\"/\\\\|?*\\p{Cntrl}]|[ .]$");
    private static final Pattern DEVICE_NAME = Pattern.compile(
            "(?i)^(?:con|prn|aux|nul|conin\\$|conout\\$|com[1-9¹²³]|lpt[1-9¹²³]) *(?:\\.|$)");

    private HostedArtifacts() {}

    static String artifactName(String target) {
        return "goldberry-native-" + target;
    }

    static Path install(Path artifactZip, String target, String revision, Path destination) throws IOException {
        var windows = WINDOWS_TARGET.equals(target);
        var payload = windows ? EXE : TAR;
        return publish(destination, (temporary, result) -> {
            unpack(artifactZip, temporary, result, payload);
            var executable = readManifest(result.resolve(MANIFEST), target, revision, windows);
            var binary = temporary.resolve(payload);
            if (windows) {
                Files.move(binary, result.resolve(executable));
                return executable;
            }
            if (Files.getFileStore(result).supportsFileAttributeView(PosixFileAttributeView.class)) {
                WorkerTar.verify(binary, executable, result.resolve(executable));
                return executable;
            }
            WorkerTar.verify(binary, executable, null);
            Files.move(binary, result.resolve(TAR));
            return TAR;
        });
    }

    static Path installLocal(Path executable, String target, String revision, boolean dirty, Path destination)
            throws IOException {
        var name = executable.getFileName().toString();
        checkName(name, WINDOWS_TARGET.equals(target));
        if (!Files.isRegularFile(executable, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a local executable at " + executable);
        }
        return publish(destination, (temporary, result) -> {
            Files.copy(executable, result.resolve(name), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
            var manifest = new LinkedHashMap<String, Object>();
            manifest.put("target", target);
            manifest.put("revision", revision);
            manifest.put("executable", name);
            manifest.put("smoke", "skipped");
            manifest.put("dirty", dirty);
            Files.writeString(result.resolve(MANIFEST), JsonOutput.toJson(manifest) + "\n");
            return name;
        });
    }

    static void removeOutput(Path directory) throws IOException {
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                if (error != null) {
                    throw error;
                }
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void unpack(Path archive, Path temporary, Path result, String payload) throws IOException {
        if (Files.size(archive) > MAX_DOWNLOAD_BYTES) {
            throw new IOException("Hosted artifact exceeds the download limit");
        }
        var limits = Map.of(MANIFEST, 4L * 1024, LOG, 4L * 1024 * 1024,
                payload, MAX_EXECUTABLE_BYTES + (TAR.equals(payload) ? 10240 : 0));
        var entries = new HashSet<String>();
        try (var source = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            for (var entry = source.getNextEntry(); entry != null; entry = source.getNextEntry()) {
                var name = entry.getName();
                var limit = limits.get(name);
                if (limit == null || !entries.add(name) || entry.isDirectory()) {
                    throw new IOException("Unexpected or repeated entry in hosted artifact");
                }
                var path = name.equals(payload) ? temporary.resolve(payload) : result.resolve(name);
                if (entry.getSize() > limit || copyAtMost(source, path, limit) == 0 || source.read() != -1) {
                    throw new IOException("Invalid size for hosted artifact entry " + name);
                }
            }
        }
        if (!entries.equals(limits.keySet())) {
            throw new IOException("Hosted artifact must contain its manifest, smoke log and executable payload");
        }
    }

    private static String readManifest(Path file, String target, String revision, boolean windows) throws IOException {
        var json = Files.readString(file).strip();
        if (!isFlatObject(json)) {
            throw new IOException("Invalid hosted artifact manifest");
        }
        Object parsed;
        try {
            parsed = new JsonSlurper().parseText(json);
        } catch (JsonException | IllegalArgumentException e) {
            throw new IOException("Invalid hosted artifact manifest", e);
        }
        if (!(parsed instanceof Map<?, ?> manifest)
                || !manifest.keySet().equals(Set.of("target", "revision", "executable", "smoke"))
                || !target.equals(manifest.get("target")) || !SHA.matcher(revision).matches()
                || !revision.equals(manifest.get("revision")) || !"passed".equals(manifest.get("smoke"))
                || !(manifest.get("executable") instanceof String name)) {
            throw new IOException("Hosted artifact must match " + target + " at " + revision + " and pass smoke");
        }
        checkName(name, windows);
        return name;
    }

    private static boolean isFlatObject(String json) {
        if (!json.startsWith("{") || !json.endsWith("}")) {
            return false;
        }
        var quoted = false;
        for (var index = 1; index < json.length() - 1; index++) {
            var character = json.charAt(index);
            if (quoted && character == '\\') {
                index++;
            } else if (character == '"') {
                quoted = !quoted;
            } else if (!quoted && "[]{}".indexOf(character) >= 0) {
                return false;
            }
        }
        return !quoted;
    }

    private static void checkName(String name, boolean windows) throws IOException {
        if (name.isBlank() || !StandardCharsets.UTF_8.newEncoder().canEncode(name)
                || UNSAFE_NAME.matcher(name).find() || DEVICE_NAME.matcher(name).find()
                || name.equalsIgnoreCase(MANIFEST) || name.equalsIgnoreCase(LOG)
                || (windows && !name.toLowerCase(Locale.ROOT).endsWith(".exe"))) {
            throw new IOException("Invalid executable filename in artifact manifest");
        }
    }

    static long copyAtMost(InputStream source, Path path, long limit) throws IOException {
        var buffer = new byte[8192];
        long size = 0;
        try (var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            while (size < limit) {
                var count = source.readNBytes(buffer, 0, (int) Math.min(buffer.length, limit - size));
                if (count == 0) {
                    break;
                }
                output.write(buffer, 0, count);
                size += count;
            }
        }
        return size;
    }

    private static Path publish(Path destination, Contents contents) throws IOException {
        var parent = Files.createDirectories(destination.toAbsolutePath().getParent());
        try (var temporary = new Workspace(Files.createTempDirectory(parent, ".goldberry-target-"))) {
            var result = Files.createDirectory(temporary.path().resolve("result"));
            var executable = contents.stage(temporary.path(), result);
            Files.move(result, destination, StandardCopyOption.ATOMIC_MOVE);
            return destination.resolve(executable);
        }
    }

    @FunctionalInterface
    private interface Contents {
        String stage(Path temporary, Path result) throws IOException;
    }

    private record Workspace(Path path) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            removeOutput(path);
        }
    }
}
