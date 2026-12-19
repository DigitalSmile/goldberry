package dev.goldberry.gradle.application.guest.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.LINUX)
class GuestWorkspaceTest {
    private static final String DISTRIBUTION = "distributionUrl=https://example.org/gradle.zip\n";
    private static final String CHECKSUM = "distributionSha256Sum=" + "a".repeat(64);

    @TempDir
    Path root;
    private final List<String> inputs = new ArrayList<>(List.of("gradlew", "gradle", "settings.gradle.kts", "app"));
    private Path output;
    private Path workspace;

    @BeforeEach
    void project() throws IOException {
        var wrapper = Files.createDirectories(root.resolve("gradle/wrapper"));
        Files.createFile(wrapper.resolve("gradle-wrapper.jar"));
        Files.writeString(wrapper.resolve("gradle-wrapper.properties"), DISTRIBUTION + CHECKSUM);
        var script = Files.createFile(root.resolve("gradlew"));
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.createFile(root.resolve("settings.gradle.kts"));
        output = Files.createDirectories(root.resolve("app/generated"));
        workspace = output.resolve("workspace");
    }

    private void stage() throws IOException {
        GuestWorkspace.stage(root, workspace, List.of(output), inputs);
    }

    @Test
    void selectsSubtreesAndIndividualFilesWithoutBuildStateOrPrivateFiles() throws IOException {
        var dir = Files.createDirectories(root.resolve("app/src/build"));
        Files.writeString(dir.resolve("café.kdl"), "☕");
        Files.createFile(dir.resolve("Credentials.java"));
        Files.createFile(output.resolve("stale"));
        Files.createFile(root.resolve("unrelated"));
        Files.createFile(root.resolve("app/.git"));
        Files.createFile(Files.createDirectory(root.resolve("app/.gradle")).resolve("history"));
        Files.createFile(root.resolve("app/.env.local"));
        Files.createFile(root.resolve("app/credentials.json"));
        Files.createFile(root.resolve("app/release.p12"));
        Files.createFile(root.resolve("app/gradle.properties"));
        Files.createDirectories(root.resolve("included/tool"));
        Files.createFile(root.resolve("included/tool/build.gradle"));
        Files.createFile(root.resolve("included/tool/local"));
        inputs.add("included/tool/build.gradle");
        inputs.add("app/src");
        stage();
        assertTrue(Files.isExecutable(workspace.resolve("gradlew")));
        assertTrue(Files.isRegularFile(workspace.resolve("included/tool/build.gradle")));
        assertTrue(Files.isRegularFile(workspace.resolve("app/src/build/Credentials.java")));
        assertEquals("☕", Files.readString(workspace.resolve("app/src/build/café.kdl")));
        assertFalse(Files.isExecutable(workspace.resolve("app/src/build/café.kdl")));
        for (var path : List.of("unrelated", "included/tool/local", "app/.env.local", "app/release.p12",
                "app/credentials.json", "app/gradle.properties", "app/.gradle", "app/.git", "app/generated")) {
            assertFalse(Files.exists(workspace.resolve(path)), path);
        }
        assertThrows(IOException.class, this::stage);
    }

    @Test
    void rejectsTraversalAndExplicitReservedOrMissingInputs() throws IOException {
        assertThrows(IOException.class, () -> GuestWorkspace.stage(root, workspace, List.of(root), inputs));
        Files.createFile(root.resolve("goldberry-guest.properties"));
        Files.createDirectory(root.resolve("goldberry-guest-result"));
        Files.createFile(root.resolve("app/.env"));
        int attempt = 0;
        for (var bad : List.of(".", "", "..", "app/..", "app//src", "C:\\app", "/etc", "app/.env",
                "goldberry-guest.properties", "goldberry-guest-result", "app/generated", "missing",
                "a/".repeat(64) + "b", "a".repeat(4097), "a\nb", "a\0b")) {
            workspace = output.resolve("workspace" + attempt++);
            inputs.add(bad);
            assertThrows(IOException.class, this::stage, bad);
            inputs.remove(bad);
        }
        inputs.clear();
        assertThrows(IOException.class, this::stage);
    }

    @Test
    void rejectsSymlinksIncludingAncestorsAndHardLinks() throws IOException {
        Files.createSymbolicLink(root.resolve("alias"), Path.of("gradle"));
        inputs.add("alias/wrapper/gradle-wrapper.jar");
        assertThrows(IOException.class, this::stage);
        inputs.remove("alias/wrapper/gradle-wrapper.jar");
        workspace = output.resolve("link");
        var link = Files.createSymbolicLink(root.resolve("app/linked"), root.resolve("settings.gradle.kts"));
        assertThrows(IOException.class, this::stage);
        Files.delete(link);
        workspace = output.resolve("hardlink");
        Files.createLink(link, Files.createFile(root.resolve("private")));
        assertThrows(IOException.class, this::stage);
    }

    @Test
    void requiresTheProjectSettingsAndRunnableWrapper() throws IOException {
        inputs.remove("settings.gradle.kts");
        assertThrows(IOException.class, this::stage);
        inputs.add("settings.gradle.kts");
        workspace = output.resolve("not-executable");
        Files.setPosixFilePermissions(root.resolve("gradlew"), PosixFilePermissions.fromString("rw-------"));
        assertThrows(IOException.class, this::stage);
        workspace = output.resolve("missing-jar");
        Files.delete(root.resolve("gradle/wrapper/gradle-wrapper.jar"));
        var error = assertThrows(IOException.class, this::stage);
        assertTrue(error.getMessage().contains("gradle-wrapper.jar"));
    }

    @Test
    void rejectsOversizedFilesBeforeCopying() throws IOException {
        try (var file = new RandomAccessFile(root.resolve("app/large").toFile(), "rw")) {
            file.setLength((512L << 20) + 1);
        }
        assertThrows(IOException.class, this::stage);
        assertFalse(Files.exists(workspace.resolve("app/large")));
    }

    @Test
    void requiresAPinnedWrapperDistribution() throws IOException {
        Files.writeString(root.resolve("gradle/wrapper/gradle-wrapper.properties"), DISTRIBUTION);
        var error = assertThrows(IOException.class, this::stage);
        assertTrue(error.getMessage().contains("distributionSha256Sum"));
    }

    @Test
    void refusesCredentialsWithoutLoggingValues() throws IOException {
        Files.writeString(root.resolve("gradle/wrapper/gradle-wrapper.properties"),
                "distributionUrl=https://private@example.org/gradle.zip\n" + CHECKSUM);
        var error = assertThrows(IOException.class, this::stage);
        assertFalse(error.getMessage().contains("private"));
        Files.writeString(root.resolve("gradle/wrapper/gradle-wrapper.properties"), DISTRIBUTION + CHECKSUM);
        workspace = output.resolve("credentials");
        Files.writeString(root.resolve("gradle.properties"), "publishPassword=private");
        inputs.add("gradle.properties");
        error = assertThrows(IOException.class, this::stage);
        assertFalse(error.getMessage().contains("private"));
    }
}
