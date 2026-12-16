package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GuestWrapperTest {
    @Test
    void checksOnlyTheTargetScriptAndDistinguishesADistributionDeclarationFromVerification(@TempDir Path root)
            throws IOException {
        var directory = Files.createDirectories(root.resolve("gradle/wrapper"));
        Files.createFile(directory.resolve("gradle-wrapper.jar"));
        Files.createFile(root.resolve("gradlew.bat"));
        var properties = directory.resolve("gradle-wrapper.properties");
        Files.writeString(properties, """
                distributionUrl=https://example.org/gradle-9.1.0-bin.zip
                distributionSha256Sum=%s
                """.formatted("a".repeat(64)));
        assertEquals(List.of("Gradle 9.1.0 declared by the project."), GuestWrapper.inspect(root, "gradlew.bat"));
        assertTrue(GuestWrapper.inspect(root, "gradlew").contains("Missing Wrapper input: gradlew"));

        Files.writeString(properties,
                "distributionUrl=https://secret@mirror/gradle-9.0.0-all.zip?token=secret");
        var old = GuestWrapper.inspect(root, "gradlew.bat").toString();
        assertTrue(old.contains("below the Gradle 9.1.0 guest baseline"));
        assertTrue(old.contains("distributionSha256Sum"));
        assertFalse(old.contains("secret"));

        Files.writeString(properties, "distributionUrl=https://mirror/private.zip?secret=/gradle-9.9.3-bin.zip");
        var custom = GuestWrapper.inspect(root, "gradlew.bat").toString();
        assertTrue(custom.contains("Unknown Wrapper version"));
        assertFalse(custom.contains("secret"));
    }
}
