package dev.goldberry.build.release;

import dev.goldberry.build.natives.NativeTarget;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/// Packages the native inputs verified on each runner and pins the exact bytes the plugin will download.
///
/// Read more: [Cutting a release](https://goldberry.dev/docs/contributing/releasing.html#cutting-a-release).
public record NativeReleaseArchives(Path desktop, Path media, Path vector, Path html, Path statics, Path repository) {
    private static final List<String> MODULES = List.of("core", "webview", "media", "vector", "html");

    /// Writes the complete release set. Only the completed matrix gets a checksum file.
    public void write(String version, Path output) throws IOException, NoSuchAlgorithmException {
        Files.createDirectories(output);
        var manifest = output.resolve("SHA256SUMS");
        Files.deleteIfExists(manifest);
        try (var previous = Files.newDirectoryStream(output, "goldberry-*.zip")) {
            for (var file : previous) {
                Files.delete(file);
            }
        }
        var sums = new StringBuilder();
        for (var target : NativeTarget.ALL) {
            sums.append(pack(version, target, false, output));
            // The MinGW codecs and renderer need an MSVC-compatible build before static Windows publication.
            if (target.system() != NativeTarget.OperatingSystem.WINDOWS) {
                sums.append(pack(version, target, true, output));
            }
        }
        Files.writeString(manifest, sums);
    }

    String pack(String version, NativeTarget target, boolean linked, Path output)
            throws IOException, NoSuchAlgorithmException {
        var mode = linked ? "static" : "dynamic";
        var id = target.id();
        var name = "goldberry-" + version + "-" + id + "-" + mode + ".zip";
        var files = new TreeMap<String, Path>();
        for (var module : MODULES) {
            var base = switch (module) {
                case "core" -> "goldberry";
                case "html" -> "goldberry_litehtml";
                default -> "goldberry-" + module;
            };
            var file = linked ? "lib" + base + ".a" : target.library().replace("goldberry", base);
            var root = linked ? statics.resolve(module + "-static-" + id) : switch (module) {
                case "media" -> media.resolve(id);
                case "vector" -> vector.resolve(id);
                case "html" -> html.resolve(id);
                default -> desktop.resolve(id);
            };
            files.put((module.equals("webview") ? "core" : module) + "/" + file, root.resolve(file));
        }
        files.put("media/media-layout.properties", media.resolve(id).resolve("media-layout.properties"));
        files.put("vector/vector.properties", vector.resolve(id).resolve("vector.properties"));
        for (var file : List.of("LICENSE", "NOTICE", "THIRD-PARTY-NOTICES.md")) {
            files.put("notices/" + file, repository.resolve(file));
        }
        try (var licenses = Files.newDirectoryStream(repository.resolve("licenses"), "*.txt")) {
            for (var license : licenses) {
                files.put("notices/licenses/" + license.getFileName(), license);
            }
        }
        for (var file : List.of("gumbo-LICENSE.txt", "litehtml-LICENSE.txt")) {
            files.put("notices/" + file, html.resolve(id).resolve(file));
        }
        if (!linked) {
            files.put("notices/media-NOTICE.txt", media.resolve(id).resolve("media-NOTICE.txt"));
            files.put("notices/vector-NOTICE.txt", vector.resolve(id).resolve("vector-NOTICE.txt"));
        }
        for (var file : files.values()) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) == 0) {
                throw new IOException("Missing or empty input for " + name + ": " + file);
            }
            if (file.toString().endsWith(".a")) {
                try (var input = Files.newInputStream(file)) {
                    if (!new String(input.readNBytes(8), StandardCharsets.US_ASCII).equals("!<arch>\n")) {
                        throw new IOException("Expected a self-contained static archive at " + file);
                    }
                }
            }
        }
        var digest = MessageDigest.getInstance("SHA-256");
        try (var bytes = new DigestOutputStream(Files.newOutputStream(output.resolve(name)), digest);
                var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(entry("manifest.properties"));
            zip.write(metadata(version, target, mode, files).getBytes(StandardCharsets.UTF_8));
            for (var file : files.entrySet()) {
                zip.putNextEntry(entry(file.getKey()));
                if (linked && file.getKey().equals("vector/vector.properties")) {
                    var shared = target.library().replace("goldberry", "goldberry-vector");
                    var properties = Files.readString(file.getValue())
                            .replace("library=" + shared, "library=libgoldberry-vector.a");
                    zip.write(properties.getBytes(StandardCharsets.UTF_8));
                } else {
                    Files.copy(file.getValue(), zip);
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest()) + "  " + name + "\n";
    }

    private static ZipEntry entry(String name) {
        var entry = new ZipEntry(name);
        entry.setTimeLocal(LocalDateTime.of(1980, 2, 1, 0, 0));
        return entry;
    }

    private static String metadata(String version, NativeTarget target, String mode, Map<String, Path> files) {
        var toolchain = switch (target.system()) {
            case LINUX -> "GCC 64-bit, glibc 2.28 (WebView built on Ubuntu 22.04)";
            case MACOS -> "Apple Clang, macOS 14";
            case WINDOWS -> "MSVC x64, MinGW UCRT for Media and Vector";
        };
        var system = switch (target.system()) {
            case LINUX -> "stdc++,m,pthread,dl,rt";
            case MACOS -> "c++,System,iconv,objc,Cocoa,CoreMedia,CoreVideo,UniformTypeIdentifiers,IOKit,ForceFeedback,Carbon,"
                    + "CoreAudio,AudioToolbox,AVFoundation,CoreGraphics,Foundation,GameController,Metal,QuartzCore,CoreHaptics";
            case WINDOWS -> "Windows SDK and UCRT";
        };
        var webview = switch (target.system()) {
            case LINUX -> "webkit2gtk-4.1,gtk+-3.0,x11";
            case MACOS -> "WebKit,Cocoa";
            case WINDOWS -> "WebView2";
        };
        return """
                schema=1
                version=%s
                target=%s
                linkage=%s
                modules=core,media,vector,html
                core.abi=30
                webview.abi=9
                media.abi=3
                vector.abi=1
                html.abi=1
                toolchain=%s
                systemLibraries=%s
                webview.systemLibraries=%s
                files=%s
                """.formatted(version, target.id(), mode, toolchain, system, webview, String.join(",", files.keySet()));
    }
}
