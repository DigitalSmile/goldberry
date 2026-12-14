package dev.goldberry.gradle.application.packaging;

import static dev.goldberry.gradle.application.packaging.InstallerTools.run;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import groovy.json.JsonException;
import groovy.json.JsonSlurper;
import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.progress.BuildProgress;

/// Builds a drag-install application. Signing uses only public key identifiers and keychain profile names.
record MacInstaller(PackageMetadata metadata, boolean signing, String signingKey, boolean notarization,
        String notaryProfile, String cameraUsageDescription, String microphoneUsageDescription) implements NativeInstaller {
    private static final String CODESIGN = "/usr/bin/codesign";
    private static final String HDIUTIL = "/usr/bin/hdiutil";
    private static final String XCRUN = "/usr/bin/xcrun";
    private static final Set<String> VOLUME_METADATA = Set.of(".fseventsd", ".Trashes", ".Spotlight-V100",
            ".TemporaryItems", ".DocumentRevisions-V100", ".HFS+ Private Directory Data\r");
    private static final String PLIST = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0"><dict>
            %s</dict></plist>
            """;

    MacInstaller {
        if (!metadata.target().equals("macos-aarch64")) {
            throw new GradleException("Building a DMG requires macos-aarch64.");
        }
        if (metadata.name().startsWith(".") || metadata.name().contains(":")) {
            throw new GradleException("Use a visible macOS application name without a colon.");
        }
        if (!metadata.version().matches("[0-9]+(\\.[0-9]+){0,2}")) {
            throw new GradleException("Set goldberry.packaging.version to a numeric macOS version, for example 1.2.0.");
        }
        if (signing && (signingKey == null || !signingKey.matches("[a-fA-F0-9]{40}"))) {
            throw new GradleException("Set goldberry.packaging.macos.signingKey to a Developer ID Application "
                    + "certificate fingerprint from security find-identity -v -p codesigning.");
        }
        if (notarization && (!signing || notaryProfile == null || !notaryProfile.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*"))) {
            throw new GradleException("Notarization requires signing and a keychain profile in "
                    + "goldberry.packaging.macos.notaryProfile.");
        }
        for (var description : new String[] {cameraUsageDescription, microphoneUsageDescription}) {
            if (description != null && (description.isBlank() || description.chars().anyMatch(Character::isISOControl))) {
                throw new GradleException("Provide a nonblank, single-line macOS usage description.");
            }
        }
    }

    @Override
    public void build(Path distribution, Path output, Path work, ExecOperations processes, BuildProgress progress)
            throws IOException {
        var app = bundle(distribution, work);
        if (signing) {
            NativeInstaller.step(progress, BuildProgress.Step.SIGN_APP, () -> signApp(app, work, processes));
        }
        run(processes, HDIUTIL, "create", "-srcfolder", app.getParent(), "-volname", metadata.name(),
                "-fs", "HFS+", "-format", "UDZO", output);
        if (signing) {
            NativeInstaller.step(progress, BuildProgress.Step.SIGN_DMG, () -> {
                run(processes, CODESIGN, "--sign", signingKey, "--timestamp", "--identifier",
                        metadata.identifier() + ".dmg", output);
                verifySignature(processes, output);
            });
        }
        if (notarization) {
            NativeInstaller.step(progress, BuildProgress.Step.NOTARIZE, () -> {
                requireAccepted(InstallerTools.capture(processes, XCRUN, "notarytool", "submit", output,
                        "--keychain-profile", notaryProfile, "--wait", "--output-format", "json"));
                run(processes, XCRUN, "stapler", "staple", output);
                checkTicket(processes, output);
            });
        }
    }

    private void signApp(Path app, Path work, ExecOperations processes) throws IOException {
        var frameworks = app.resolve("Contents/Frameworks");
        if (Files.isDirectory(frameworks)) {
            try (var files = Files.list(frameworks)) {
                for (var library : files.sorted().toList()) {
                    run(processes, CODESIGN, "--force", "--sign", signingKey, "--timestamp", library);
                }
            }
        }
        var rights = Files.writeString(work.resolve("entitlements.plist"), entitlements());
        run(processes, CODESIGN, "--force", "--sign", signingKey, "--timestamp", "--options", "runtime",
                "--entitlements", rights, app);
        verifySignature(processes, app);
    }

    @Override
    public void verify(Path distribution, Path output, Path work, ExecOperations processes) throws IOException {
        if (!Files.isRegularFile(output, NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular DMG file.");
        }
        if (signing) {
            verifySignature(processes, output);
        }
        if (notarization) {
            checkTicket(processes, output);
        }
        run(processes, HDIUTIL, "verify", output);
        var mount = Files.createDirectory(work.resolve("mounted"));
        run(processes, HDIUTIL, "attach", "-readonly", "-nobrowse", "-noautoopen", "-mountpoint", mount, output);
        try {
            var app = mount.resolve(metadata.name() + ".app");
            verifyBundle(distribution, app, work, processes);
            if (signing) {
                verifySignature(processes, app);
            }
        } finally {
            run(processes, HDIUTIL, "detach", mount);
        }
    }

    private void verifySignature(ExecOperations processes, Path path) throws IOException {
        var requirement = "=anchor apple generic and certificate 1[field.1.2.840.113635.100.6.2.6] exists "
                + "and certificate leaf[field.1.2.840.113635.100.6.1.13] exists and certificate leaf = H\""
                + signingKey + "\"";
        run(processes, CODESIGN, "--verify", "--deep", "--strict", "-R", requirement, path);
    }

    static void requireAccepted(String response) throws IOException {
        // notarytool can complete successfully even when the service rejected the submission.
        try {
            if (!(new JsonSlurper().parseText(response) instanceof Map<?, ?> result)
                    || !"Accepted".equals(result.get("status"))) {
                throw new IOException("Apple did not accept the disk image. Inspect the notarytool submission log.");
            }
        } catch (JsonException | IllegalArgumentException invalid) {
            throw new IOException("Invalid notarytool response. Check the submission status before retrying.");
        }
    }

    private static void checkTicket(ExecOperations processes, Path output) throws IOException {
        run(processes, XCRUN, "stapler", "validate", output);
        run(processes, "/usr/sbin/spctl", "--assess", "--type", "open", "--context", "context:primary-signature", output);
    }

    Path bundle(Path distribution, Path work) throws IOException {
        var app = work.resolve("image").resolve(metadata.name() + ".app");
        for (var entry : contents(distribution, work).entrySet()) {
            var destination = app.resolve(entry.getKey());
            Files.createDirectories(destination.getParent());
            Files.copy(entry.getValue(), destination);
        }
        return app;
    }

    private Map<Path, Path> contents(Path distribution, Path work) throws IOException {
        var files = new LinkedHashMap<Path, Path>();
        files.put(Path.of("Contents/Info.plist"), Files.writeString(work.resolve("Info.plist"), info()));
        if (metadata.icon() != null) {
            var icon = metadata.icon();
            if (!Files.isRegularFile(icon, NOFOLLOW_LINKS) || !validIcon(icon)) {
                throw new GradleException("Set goldberry.packaging.icon to a macOS ICNS file.");
            }
            files.put(Path.of("Contents/Resources/AppIcon.icns"), icon);
        }
        var binary = distribution.resolve(metadata.executable());
        if (!Files.isRegularFile(binary, NOFOLLOW_LINKS) || !Files.isExecutable(binary)) {
            throw new IOException("Expected the staged application executable.");
        }
        try (var paths = Files.walk(distribution)) {
            for (var path : paths.toList()) {
                if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                    continue;
                }
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) {
                    throw new IOException("Cannot package a link or special file.");
                }
                var relative = distribution.relativize(path);
                Path destination;
                if (path.equals(binary)) {
                    destination = Path.of("Contents/MacOS").resolve(relative);
                } else if (relative.startsWith("goldberry-libs") && path.toString().endsWith(".dylib")) {
                    destination = Path.of("Contents/Frameworks").resolve(path.getFileName());
                } else if (relative.startsWith("goldberry-libs") || relative.startsWith("resources")
                        || relative.startsWith("notices")) {
                    destination = Path.of("Contents/Resources").resolve(relative);
                } else {
                    throw new IOException("Unexpected file in the native distribution: " + relative);
                }
                if (files.put(destination, path) != null) {
                    throw new IOException("Duplicate application bundle path: " + destination);
                }
            }
        }
        return files;
    }

    void verifyBundle(Path distribution, Path app, Path work, ExecOperations processes) throws IOException {
        try (var entries = Files.list(app.getParent())) {
            for (var entry : entries.toList()) {
                if (!Files.isDirectory(entry, NOFOLLOW_LINKS)
                        || !entry.equals(app) && !VOLUME_METADATA.contains(entry.getFileName().toString())) {
                    throw new IOException("Unexpected item at the root of the DMG.");
                }
            }
        }
        var expected = contents(distribution, work);
        try (var paths = Files.walk(app)) {
            for (var path : paths.toList()) {
                if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                    continue;
                }
                var relative = app.relativize(path);
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) {
                    throw new IOException("Unexpected link or special file in macOS application.");
                }
                if (signing && relative.equals(Path.of("Contents/_CodeSignature/CodeResources"))) {
                    continue;
                }
                var source = expected.remove(relative);
                if (source == null || relative.startsWith("Contents/MacOS") && !Files.isExecutable(path)) {
                    throw new IOException("Unexpected file or permissions in macOS application: " + relative);
                }
                var actual = path;
                if (signing && (relative.startsWith("Contents/MacOS") || relative.startsWith("Contents/Frameworks"))) {
                    // Compare Mach-O contents after removing the build and distribution signatures from scratch copies.
                    source = Files.copy(source, work.resolve("staged"), REPLACE_EXISTING);
                    actual = Files.copy(path, work.resolve("installed"), REPLACE_EXISTING);
                    run(processes, CODESIGN, "--remove-signature", source, actual);
                }
                if (Files.mismatch(source, actual) != -1) {
                    throw new IOException("macOS application differs from the staged files: " + relative);
                }
            }
        }
        if (!expected.isEmpty()) {
            throw new IOException("Missing macOS application files: " + expected.keySet());
        }
    }

    private static boolean validIcon(Path file) throws IOException {
        try (var input = new DataInputStream(Files.newInputStream(file))) {
            return Files.size(file) > 16 && input.readInt() == 0x69636e73 && input.readInt() == Files.size(file);
        }
    }

    private String info() {
        return PLIST.formatted(field("CFBundleName", metadata.name()) + field("CFBundleDisplayName", metadata.name())
                + field("CFBundleExecutable", metadata.executable()) + field("CFBundleIdentifier", metadata.identifier())
                + field("CFBundlePackageType", "APPL") + field("CFBundleInfoDictionaryVersion", "6.0")
                + field("CFBundleShortVersionString", metadata.version()) + field("CFBundleVersion", metadata.version())
                + field("CFBundleIconFile", metadata.icon() == null ? null : "AppIcon.icns")
                + field("NSCameraUsageDescription", cameraUsageDescription)
                + field("NSMicrophoneUsageDescription", microphoneUsageDescription)
                + "<key>NSHighResolutionCapable</key><true/>\n");
    }

    private static String field(String key, String value) {
        return value == null ? "" : "<key>" + key + "</key><string>"
                + value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</string>\n";
    }

    String entitlements() {
        return PLIST.formatted("<key>com.apple.security.cs.allow-jit</key><true/>\n"
                + (cameraUsageDescription == null ? "" : "<key>com.apple.security.device.camera</key><true/>\n")
                + (microphoneUsageDescription == null ? "" : "<key>com.apple.security.device.audio-input</key><true/>\n"));
    }
}
