package dev.goldberry.gradle.application.hosted;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// Validates hosted output before making it available under the selected target.
final class HostedArtifacts {

    static final long MAX_DOWNLOAD_BYTES = 520L * 1024 * 1024;
    static final long MAX_EXECUTABLE_BYTES = 512L * 1024 * 1024;
    private static final String MANIFEST = "manifest.json";
    private static final String LOG = "smoke.log";
    private static final String TAR = "payload.tar";
    private static final String FILES = "files.zip";
    private static final String EXE = "payload.exe";
    private static final String WINDOWS_TARGET = "windows-x64";
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");

    private HostedArtifacts() {}

    static String artifactName(String target) {
        return "goldberry-native-" + target;
    }

    static long downloadLimit(HostedPackage packages) {
        return MAX_DOWNLOAD_BYTES + (packages == null ? 0 : HostedPackage.MAX_FILES_BYTES);
    }

    static Path install(Path artifactZip, String target, String revision, Path destination) throws IOException {
        return install(artifactZip, target, revision, destination, null);
    }

    static Path install(Path artifactZip, String target, String revision, Path destination, HostedPackage packages)
            throws IOException {
        return install(artifactZip, target, revision, destination, packages, null);
    }

    static Path install(Path artifactZip, String target, String revision, Path destination, HostedPackage packages,
            BuildProgress progress) throws IOException {
        var windows = WINDOWS_TARGET.equals(target);
        var payload = windows ? EXE : TAR;
        return ArchiveFiles.publish(destination, (temporary, result) -> {
            unpack(artifactZip, temporary, result, payload, packages);
            var manifest = verifySmoke(result, target, revision, packages != null, progress);
            var executable = (String) manifest.get("executable");
            checkName(executable, windows);
            var binary = temporary.resolve(payload);
            if (packages != null) {
                var files = temporary.resolve(FILES);
                if (!packages.target().equals(target) || !packages.executable().equals(executable)
                        || !ArchiveFiles.sha256(binary).equals(manifest.get("sha256"))
                        || !ArchiveFiles.sha256(files).equals(manifest.get("filesSha256"))) {
                    throw new IOException("Hosted package identity or SHA-256 digest mismatch.");
                }
                Files.createDirectory(result.resolve("distribution"));
                packages.unpack(files, result);
            }
            var prefix = packages == null ? "" : "distribution/";
            var path = prefix + executable;
            if (windows) {
                Files.move(binary, result.resolve(path));
            } else if (Files.getFileStore(result).supportsFileAttributeView(PosixFileAttributeView.class)) {
                WorkerTar.verify(binary, executable, result.resolve(path));
            } else {
                WorkerTar.verify(binary, executable, null);
                path = prefix + TAR;
                Files.move(binary, result.resolve(path));
            }
            return packages == null ? path : "package/" + packages.installer();
        });
    }

    static Path installLocal(Path source, String target, String revision, boolean dirty, Path destination,
            HostedPackage packages)
            throws IOException {
        var name = packages == null ? source.getFileName().toString() : packages.executable();
        checkName(name, WINDOWS_TARGET.equals(target));
        return ArchiveFiles.publish(destination, (temporary, result) -> {
            if (packages != null) {
                packages.copyLocal(source, result);
            } else {
                if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Expected a local executable at " + source);
                }
                Files.copy(source, result.resolve(name), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
            }
            var manifest = new LinkedHashMap<String, Object>();
            manifest.put("target", target);
            manifest.put("revision", revision);
            manifest.put("executable", name);
            manifest.put("smoke", "skipped");
            manifest.put("dirty", dirty);
            Files.writeString(result.resolve(MANIFEST), JsonOutput.toJson(manifest) + "\n");
            return packages == null ? name : "package/" + packages.installer();
        });
    }

    private static void unpack(Path archive, Path temporary, Path result, String payload, HostedPackage packages)
            throws IOException {
        if (Files.size(archive) > downloadLimit(packages)) {
            throw new IOException("Hosted artifact exceeds the download limit");
        }
        var limits = new LinkedHashMap<>(Map.of(MANIFEST, 4L * 1024, LOG, 4L * 1024 * 1024,
                payload, MAX_EXECUTABLE_BYTES + (TAR.equals(payload) ? 10240 : 0)));
        if (packages != null) {
            limits.put(FILES, HostedPackage.MAX_FILES_BYTES);
        }
        var entries = new HashSet<String>();
        try (var source = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            for (var entry = source.getNextEntry(); entry != null; entry = source.getNextEntry()) {
                var name = entry.getName();
                var limit = limits.get(name);
                if (limit == null || !entries.add(name) || entry.isDirectory()) {
                    throw new IOException("Unexpected or repeated entry in hosted artifact");
                }
                var path = (name.equals(payload) || name.equals(FILES) ? temporary : result).resolve(name);
                if (entry.getSize() > limit
                        || ArchiveFiles.copyAtMost(source, path, limit) == 0 || source.read() != -1) {
                    throw new IOException("Invalid size for hosted artifact entry " + name);
                }
            }
        }
        if (!entries.equals(limits.keySet())) {
            throw new IOException("Hosted artifact must contain " + limits.keySet());
        }
    }

    private static Map<?, ?> verifySmoke(Path result, String target, String revision, boolean packages,
            BuildProgress progress) throws IOException {
        try (var smoke = progress == null ? null : progress.child(BuildProgress.Step.SMOKE)) {
            var manifest = readManifest(result.resolve(MANIFEST), target, revision, packages);
            if (packages && !ArchiveFiles.sha256(result.resolve(LOG)).equals(manifest.get("smokeSha256"))) {
                throw new IOException("Hosted smoke log SHA-256 digest mismatch.");
            }
            if (smoke != null) {
                smoke.success();
            }
            return manifest;
        }
    }

    private static Map<?, ?> readManifest(Path file, String target, String revision, boolean packages)
            throws IOException {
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
        var keys = packages
                ? Set.of("target", "revision", "executable", "smoke", "sha256", "filesSha256", "smokeSha256")
                : Set.of("target", "revision", "executable", "smoke");
        if (!(parsed instanceof Map<?, ?> manifest) || !manifest.keySet().equals(keys)
                || !target.equals(manifest.get("target")) || !SHA.matcher(revision).matches()
                || !revision.equals(manifest.get("revision")) || !"passed".equals(manifest.get("smoke"))
                || !(manifest.get("executable") instanceof String)) {
            throw new IOException("Hosted artifact must match " + target + " at " + revision + " and pass smoke");
        }
        return manifest;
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
        ArchiveFiles.checkSegment(name);
        if (name.equalsIgnoreCase(MANIFEST) || name.equalsIgnoreCase(LOG)
                || (windows && !name.toLowerCase(Locale.ROOT).endsWith(".exe"))) {
            throw new IOException("Invalid executable filename in artifact manifest");
        }
    }
}
