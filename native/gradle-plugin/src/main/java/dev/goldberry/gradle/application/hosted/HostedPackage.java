package dev.goldberry.gradle.application.hosted;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipInputStream;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.packaging.InstallerFormat;

/// The expected distribution and installer for one application target.
record HostedPackage(String target, String applicationName, String identifier, String linkage, SignatureCheck signature) {
    static final long MAX_FILES_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_SIGNATURE_BYTES = 64 * 1024;

    @FunctionalInterface
    interface SignatureCheck {
        void verify(Path deb, Path signature) throws IOException;
    }

    String executable() {
        return target.equals("windows-x64") ? applicationName + ".exe" : applicationName;
    }

    String installer() {
        return identifier + "." + InstallerFormat.forTarget(target).extension();
    }

    private String coreLibrary() {
        return switch (target) {
            case "windows-x64" -> "goldberry.dll";
            case "macos-aarch64" -> "libgoldberry.dylib";
            default -> "libgoldberry.so";
        };
    }

    void copyLocal(Path source, Path result) throws IOException {
        ArchiveFiles.checkSegment(installer());
        var distribution = result.resolve("distribution");
        ArchiveFiles.copyTree(source.resolve("nativeDistribution").resolve(target), distribution);
        var binary = distribution.resolve(executable());
        if (!Files.isRegularFile(binary) || Files.size(binary) == 0
                || (!target.equals("windows-x64") && !Files.isExecutable(binary))) {
            throw new IOException("Expected an executable in the verified distribution.");
        }
        var directory = result.resolve("package");
        ArchiveFiles.copyTree(source.resolve("nativePackage").resolve(target), directory);
        try (var entries = Files.list(directory)) {
            if (entries.anyMatch(path -> !allowed("package/" + path.getFileName()))) {
                throw new IOException("Unexpected file beside the verified package.");
            }
        }
        verify(result);
    }

    void unpack(Path archive, Path result) throws IOException {
        var installer = installer();
        ArchiveFiles.checkSegment(installer);
        var remaining = MAX_FILES_BYTES;
        var count = 0;
        try (var input = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                var name = entry.getName();
                if (++count > 65_536 || name.length() > 4096 || !allowed(name)) {
                    throw new IOException("Unexpected distribution or package entry in hosted artifact.");
                }
                for (var part : name.split("/", -1)) {
                    ArchiveFiles.checkSegment(part);
                }
                var path = result.resolve(name);
                Files.createDirectories(path.getParent());
                var limit = name.equals("package/" + installer + ".asc")
                        ? Math.min(remaining, MAX_SIGNATURE_BYTES) : remaining;
                remaining -= ArchiveFiles.copyAtMost(input, path, limit);
                if (input.read() != -1) {
                    throw new IOException("Hosted distribution and package files exceed the size limit.");
                }
            }
        }
        verify(result);
    }

    private boolean allowed(String name) {
        var installer = installer();
        return name.equals("package/" + installer) || name.equals("package/" + installer + ".sha256")
                || (signature != null && name.equals("package/" + installer + ".asc"))
                || name.startsWith("distribution/resources/")
                || (linkage.equals("dynamic") && name.startsWith("distribution/goldberry-libs/"))
                || (linkage.equals("static") && name.startsWith("distribution/notices/"));
    }

    private void verify(Path result) throws IOException {
        var required = switch (linkage) {
            case "dynamic" -> List.of("goldberry-libs/core/" + coreLibrary(), "goldberry-libs/manifest.properties",
                    "goldberry-libs/notices/NOTICE");
            case "static" -> List.of("notices/NOTICE");
            case "embedded" -> List.<String>of();
            default -> throw new IOException("Unknown native linkage for package collection.");
        };
        for (var name : required) {
            var path = result.resolve("distribution").resolve(name);
            if (!Files.isRegularFile(path) || Files.size(path) == 0) {
                throw new IOException("Missing " + name + " in the " + linkage + " distribution.");
            }
        }
        var artifact = result.resolve("package").resolve(installer());
        var checksum = artifact.resolveSibling(installer() + ".sha256");
        if (Files.size(artifact) == 0 || Files.size(checksum) > 4096
                || !ArchiveFiles.checksum(artifact).equals(Files.readString(checksum))) {
            throw new IOException("Invalid installer or SHA-256 checksum in collected package.");
        }
        if (signature != null) {
            var file = artifact.resolveSibling(installer() + ".asc");
            if (!Files.isRegularFile(file) || Files.size(file) == 0 || Files.size(file) > MAX_SIGNATURE_BYTES) {
                throw new IOException("Expected a detached DEB signature up to 64 KiB.");
            }
            signature.verify(artifact, file);
        }
    }
}
