package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class MacInstallerTest {
    public abstract static class Services {
        @Inject
        public abstract ExecOperations getProcesses();
    }

    private static PackageMetadata metadata(Path icon) {
        return new PackageMetadata("Photo & Video", "org.example.video", "1.2.0", "Example", "macos-aarch64",
                "video", icon);
    }

    @Test
    void requiresAnAcceptedNotaryStatusWithoutEchoingTheResponse() throws IOException {
        MacInstaller.requireAccepted("{\"status\":\"Accepted\"}");
        for (var response : new String[] {"{\"status\":\"Invalid\",\"message\":\"sensitive\"}",
                "{\"message\":\"Accepted\"}", "sensitive", ""}) {
            var failure = assertThrows(IOException.class, () -> MacInstaller.requireAccepted(response));
            assertFalse(failure.getMessage().contains("sensitive"));
        }
    }

    @Test
    void requiresADeveloperIdAndAKeychainProfileForNotarization() {
        var app = metadata(null);
        var fingerprint = "a".repeat(40);
        assertThrows(GradleException.class, () -> new MacInstaller(app, true, "-", false, null, null, null));
        assertThrows(GradleException.class, () -> new MacInstaller(app, false, null, true, "team", null, null));
        assertThrows(GradleException.class, () -> new MacInstaller(app, true, fingerprint, true, null, null, null));
        assertThrows(GradleException.class, () -> new MacInstaller(app, true, fingerprint, true, "--help", null, null));
        assertThrows(GradleException.class, () -> new MacInstaller(app, false, null, false, null, "\n", null));
        var installer = new MacInstaller(app, true, fingerprint, true, "ci.team", null, "Record a voice note");
        assertTrue(installer.entitlements().contains("com.apple.security.cs.allow-jit"));
        assertTrue(installer.entitlements().contains("com.apple.security.device.audio-input"));
        assertFalse(installer.entitlements().contains("com.apple.security.device.camera"));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void separatesCodeAndDataAndChecksEveryStagedFile(@TempDir Path dir) throws IOException {
        var distribution = Files.createDirectory(dir.resolve("distribution"));
        var binary = Files.writeString(distribution.resolve("video"), "image");
        assertTrue(binary.toFile().setExecutable(true));
        var media = Files.createDirectories(distribution.resolve("goldberry-libs/media"));
        Files.writeString(media.resolve("libgoldberry-media.dylib"), "dylib");
        Files.writeString(media.resolve("media-layout.properties"), "abi=3");
        Files.writeString(Files.createDirectory(distribution.resolve("resources")).resolve("video.css"), "theme");
        Files.writeString(Files.createDirectory(distribution.resolve("notices")).resolve("NOTICE"), "notice");
        var png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        var icon = Files.write(dir.resolve("camera.icns"), ByteBuffer.allocate(16 + png.length)
                .putInt(0x69636e73).putInt(16 + png.length).putInt(0x69633037).putInt(8 + png.length).put(png).array());
        var installer = new MacInstaller(metadata(icon), false, null, false, null, "Capture <video> & photos", null);
        var app = installer.bundle(distribution, Files.createDirectory(dir.resolve("build")));
        assertEquals("Photo & Video.app", app.getFileName().toString());
        assertTrue(Files.isExecutable(app.resolve("Contents/MacOS/video")));
        assertEquals("dylib", Files.readString(app.resolve("Contents/Frameworks/libgoldberry-media.dylib")));
        var resources = app.resolve("Contents/Resources");
        assertEquals("abi=3", Files.readString(resources.resolve("goldberry-libs/media/media-layout.properties")));
        assertEquals("notice", Files.readString(resources.resolve("notices/NOTICE")));
        assertEquals(-1, Files.mismatch(icon, resources.resolve("AppIcon.icns")));
        var info = Files.readString(app.resolve("Contents/Info.plist"));
        assertTrue(info.contains("<key>CFBundleName</key><string>Photo &amp; Video</string>"));
        assertTrue(info.contains("<key>CFBundleExecutable</key><string>video</string>"));
        assertTrue(info.contains("<key>CFBundleIdentifier</key><string>org.example.video</string>"));
        assertTrue(info.contains("<key>CFBundleVersion</key><string>1.2.0</string>"));
        assertTrue(info.contains("<key>NSCameraUsageDescription</key><string>Capture &lt;video&gt; &amp; photos</string>"));
        assertFalse(info.contains("NSMicrophoneUsageDescription"));
        assertTrue(installer.entitlements().contains("com.apple.security.device.camera"));
        assertFalse(installer.entitlements().contains("com.apple.security.device.audio-input"));
        var verify = Files.createDirectory(dir.resolve("verify"));
        Files.createDirectory(app.resolveSibling(".fseventsd"));
        installer.verifyBundle(distribution, app, verify, null);
        var other = Files.createDirectory(app.resolveSibling("Another.app"));
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.delete(other);
        Files.writeString(other, "loose");
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.delete(other);
        var moved = Files.move(app, dir.resolve("moved.app"));
        Files.createSymbolicLink(app, moved);
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.delete(app);
        Files.move(moved, app);
        var css = resources.resolve("resources/video.css");
        Files.writeString(css, "changed");
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.delete(css);
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.createSymbolicLink(css, distribution.resolve("resources/video.css"));
        assertThrows(IOException.class, () -> installer.verifyBundle(distribution, app, verify, null));
        Files.createSymbolicLink(media.resolve("escape"), binary);
        assertThrows(IOException.class, () -> installer.bundle(distribution, verify));
        Files.writeString(icon, "invalid");
        assertThrows(GradleException.class, () -> installer.bundle(distribution, verify));
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void roundTripsAnUnsignedDiskImage(@TempDir Path dir) throws IOException {
        var project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        var processes = project.getObjects().newInstance(Services.class).getProcesses();
        var tools = new InstallerTools(processes, null);
        var installer = new MacInstaller(metadata(null), false, null, false, null, null, null);
        var distribution = Files.createDirectory(dir.resolve("distribution"));
        Files.copy(Path.of("/usr/bin/true"), distribution.resolve("video"));
        var output = dir.resolve("video.dmg");
        installer.build(distribution, output, Files.createDirectory(dir.resolve("build")), tools);
        installer.verify(distribution, output, Files.createDirectory(dir.resolve("verify")), tools);
        Files.writeString(distribution.resolve("changed"), "unexpected");
        var tampered = Files.createDirectory(dir.resolve("tampered"));
        assertThrows(IOException.class, () -> installer.verify(distribution, output, tampered, tools));
        assertFalse(Files.exists(tampered.resolve("mounted/Photo & Video.app")));
    }
}
