package dev.goldberry.build.repository;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Repository")
class RepositoryTest {

    @Test
    @DisplayName("turns CRLF and a bare CR into LF, and leaves LF alone")
    void lineFeeds() {
        assertAll(
                () -> assertEquals("a\nb\nc\n", Repository.lineFeeds("a\r\nb\rc\n")),
                () -> assertEquals("a\n\nb", Repository.lineFeeds("a\r\n\r\nb")),
                () -> assertEquals("plain\n", Repository.lineFeeds("plain\n")),
                () -> assertEquals("", Repository.lineFeeds("")));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"showcase.yml", "linux.yml", "nightly.yml", "benchmarks.yml"})
    @DisplayName("hands a workflow over with no carriage return, whatever the checkout did")
    void workflowsAreLineFeedOnly(String name) {
        var text = Repository.workflow(name);
        assertAll(
                () -> assertFalse(text.contains("\r"), name + " still carries a CR"),
                () -> assertTrue(text.contains("\n\n"), name + " has no blank line, which the guards split on"));
    }

    @Test
    @DisplayName("a missing file is an error, not an empty string")
    void missingFileIsAnError() {
        assertAll(
                () -> assertThrows(AssertionError.class, () -> Repository.read("no/such/file.txt")),
                () -> assertFalse(Repository.exists("no/such/file.txt")));
    }

    @Test
    @DisplayName("finds top-level and grouped projects with build scripts")
    void findsProjectsWithBuildScripts() {
        var root = Repository.root();
        var projects = Repository.projectDirectories();
        assertTrue(projects.containsAll(List.of(
                root.resolve("core"),
                root.resolve("optional/media"),
                root.resolve("native/libgoldberry"),
                root.resolve("native/weaver"),
                root.resolve("native/gradle-plugin"),
                root.resolve("tooling/assets"),
                root.resolve("tooling/bom"),
                root.resolve("tooling/build-logic"),
                root.resolve("tooling/toolkit"))), projects::toString);
        assertFalse(projects.contains(root.resolve("optional")), projects::toString);
        assertFalse(projects.contains(root.resolve("native")), projects::toString);
        assertFalse(projects.contains(root.resolve("tooling")), projects::toString);
        assertFalse(projects.contains(root.resolve("tooling/config")), projects::toString);
        assertFalse(projects.contains(root.resolve("tooling/tools")), projects::toString);
        assertTrue(Repository.projectFiles("src/main/java/module-info.java").containsAll(List.of(
                "core/src/main/java/module-info.java",
                "optional/media/src/main/java/module-info.java",
                "native/libgoldberry/src/main/java/module-info.java")));
    }

    @Test
    @DisplayName("maps tooling project paths and the included build to their directories")
    void mapsToolingProjectPaths() {
        assertAll(
                () -> assertEquals("tooling/assets", Repository.projectDirectory(":tooling:assets")),
                () -> assertEquals("tooling/bom", Repository.projectDirectory(":tooling:bom")),
                () -> assertEquals("tooling/toolkit", Repository.projectDirectory(":tooling:toolkit")),
                () -> assertEquals("tooling/build-logic", Repository.projectDirectory(":build-logic")));
    }
}
