package dev.goldberry.build.publish;

import dev.goldberry.build.publish.PublishedModule.Bom;
import dev.goldberry.build.publish.PublishedModule.GradlePlugin;
import dev.goldberry.build.publish.PublishedModule.Inclusion;
import dev.goldberry.build.publish.PublishedModule.Library;
import dev.goldberry.build.publish.PublishedModule.Umbrella;
import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PublishedModules} against the build scripts. The plugin refuses a
 * module that is not on the list; this refuses a module on the list that forgot
 * to apply the plugin, which would otherwise leave a hole in Maven Central that
 * nobody notices until a consumer's resolution fails.
 */
@DisplayName("PublishedModules")
class PublishedModulesTest {

    private static final Pattern INCLUDED = Pattern.compile("'((?::[a-z0-9-]+)+)'");
    private static final Pattern DECLARED_PLUGIN_ID = Pattern.compile("(?m)^\\h*id\\h*=\\h*'([^']+)'\\h*$");

    private static final String PLUGIN = "id 'goldberry.publish'";

    static List<String> includedModules() {
        var settings = Repository.read("settings.gradle");
        var include = settings.substring(settings.indexOf("include "));
        return INCLUDED.matcher(include).results().map(match -> match.group(1)).toList();
    }

    @Test
    @DisplayName("names only projects the build includes")
    void namesIncludedModules() {
        var includes = includedModules();
        var projects = PublishedModules.ALL.stream().map(PublishedModule::projectPath).toList();
        assertTrue(includes.containsAll(projects), "settings.gradle includes " + includes + ", expected " + projects);
    }

    @Test
    @DisplayName("looks up each publication by its absolute Gradle project path")
    void looksUpProjectPaths() {
        assertAll(
                () -> assertEquals(PublishedModules.require("core"), PublishedModules.requireProjectPath(":core")),
                () -> assertEquals(PublishedModules.require("media"),
                        PublishedModules.requireProjectPath(":optional:media")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> PublishedModules.requireProjectPath(":media")));
    }

    @Test
    @DisplayName("the native projects use nested Gradle paths and retain their published identities")
    void nativeProjectIdentities() {
        var libgoldberry = PublishedModules.requireProjectPath(":native:libgoldberry");
        var weaver = PublishedModules.requireProjectPath(":native:weaver");
        var plugin = assertInstanceOf(
                GradlePlugin.class, PublishedModules.requireProjectPath(":native:gradle-plugin"));
        var moduleInfo = Repository.read("native/libgoldberry/src/main/java/module-info.java");

        assertAll(
                () -> assertEquals(PublishedModules.require("libgoldberry"), libgoldberry),
                () -> assertEquals("goldberry-natives", libgoldberry.artifactId()),
                () -> assertTrue(moduleInfo.contains("module dev.goldberry.natives {")),
                () -> assertEquals(PublishedModules.require("weaver"), weaver),
                () -> assertEquals("goldberry-weaver", weaver.artifactId()),
                () -> assertEquals(PublishedModules.require("gradle-plugin"), plugin),
                () -> assertEquals("goldberry-gradle-plugin", plugin.artifactId()),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> PublishedModules.requireProjectPath(":natives")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> PublishedModules.requireProjectPath(":weaver")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> PublishedModules.requireProjectPath(":gradle-plugin")));
    }

    @Test
    @DisplayName("the application plugin is the only published Gradle marker")
    void applicationPluginMarkerMatchesTheBuild() {
        var plugin = assertInstanceOf(GradlePlugin.class, PublishedModules.require("gradle-plugin"));
        var directory = Repository.projectDirectory(plugin.projectPath());
        var build = Repository.read(directory + "/build.gradle");
        var application = Repository.read(directory + "/application.gradle");
        var declaredIds = DECLARED_PLUGIN_ID.matcher(build + "\n" + application).results()
                .map(match -> match.group(1)).collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(Set.of("dev.goldberry.application"), plugin.pluginIds()),
                () -> assertEquals(plugin.pluginIds(), declaredIds),
                () -> assertTrue(build.contains("apply from: 'application.gradle'")),
                () -> assertEquals(List.of("dev.goldberry.application"), DECLARED_PLUGIN_ID.matcher(application)
                        .results().map(match -> match.group(1)).toList()));
    }

    @Test
    @DisplayName("BOM and toolkit use tooling paths and retain their published coordinates")
    void toolingProjectIdentities() {
        var bom = assertInstanceOf(Bom.class, PublishedModules.requireProjectPath(":tooling:bom"));
        var toolkit = assertInstanceOf(Umbrella.class, PublishedModules.requireProjectPath(":tooling:toolkit"));

        assertAll(
                () -> assertEquals("goldberry-bom", bom.artifactId()),
                () -> assertEquals("goldberry", toolkit.artifactId()),
                () -> assertThrows(IllegalArgumentException.class, () -> PublishedModules.requireProjectPath(":bom")),
                () -> assertThrows(IllegalArgumentException.class, () -> PublishedModules.requireProjectPath(":toolkit")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> PublishedModules.requireProjectPath(":tooling:assets")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("includedModules")
    @DisplayName("a project applies goldberry.publish exactly when it is on the list")
    void buildScriptsAgree(String projectPath) {
        var applies = Repository.read(Repository.projectDirectory(projectPath) + "/build.gradle").contains(PLUGIN);
        var published = PublishedModules.ALL.stream().anyMatch(module -> module.projectPath().equals(projectPath));
        assertEquals(published, applies,
                projectPath + (applies ? " applies goldberry.publish but is not published"
                        : " is published but does not apply goldberry.publish"));
    }

    @Test
    @DisplayName("gives every artifact its own id")
    void artifactIdsAreUnique() {
        var ids = PublishedModules.ALL.stream().map(PublishedModule::artifactId).toList();
        assertEquals(ids.size(), new HashSet<>(ids).size(), "duplicate artifact ids in " + ids);
    }

    @Test
    @DisplayName("prefixes a library's artifact id, publishes the weaver and its plugin, and refuses this build's own tools")
    void artifactIds() {
        assertAll(
                () -> assertEquals("goldberry-core", PublishedModules.artifactId("core")),
                () -> assertEquals("goldberry-bom", PublishedModules.artifactId("bom")),
                () -> assertEquals("goldberry", PublishedModules.artifactId("toolkit")),
                () -> assertFalse(PublishedModules.isPublished("assets")),
                () -> assertFalse(PublishedModules.isPublished("optional")),
                () -> assertFalse(PublishedModules.isPublished("native")),
                () -> assertFalse(PublishedModules.isPublished("tooling")),
                () -> assertFalse(PublishedModules.isPublished("natives")),
                () -> assertThrows(IllegalArgumentException.class, () -> PublishedModules.require("example")));
    }

    @Test
    @DisplayName("names each kind for its POM")
    void displayNames() {
        assertAll(
                () -> assertEquals("Goldberry widgets", PublishedModules.displayName(new Library(":widgets", Inclusion.REQUIRED))),
                () -> assertEquals("Goldberry BOM", PublishedModules.displayName(new Bom())),
                () -> assertEquals("Goldberry", PublishedModules.displayName(new Umbrella())));
    }

    @Nested
    @DisplayName("the umbrella")
    class TheUmbrella {

        @Test
        @DisplayName("requires the toolkit itself")
        void requiresTheToolkit() {
            assertEquals(List.of("common", "libgoldberry", "core", "widgets"),
                    PublishedModules.libraries(Inclusion.REQUIRED).stream().map(Library::project).toList());
        }

        @Test
        @DisplayName("lists the content modules, the emoji face, the GPU path, media, the microphone, the camera, spelling and SVG as optional")
        void listsOptionalModules() {
            // `emoji` is optional for a reason none of the others share: the
            // face was CC BY-SA, and an application that added the artifact took
            // on an attribution obligation with it.
            var libraries = PublishedModules.libraries(Inclusion.OPTIONAL);
            assertEquals(List.of("html", "emoji", "gpu", "media", "mic", "camera", "plot", "math", "spell", "vector"),
                    libraries.stream().map(Library::project).toList());
            for (var library : libraries) {
                var name = library.project();
                var moduleInfo = Repository.read("optional/" + name + "/src/main/java/module-info.java");
                assertAll(
                        () -> assertEquals(":optional:" + name, library.projectPath()),
                        () -> assertEquals("goldberry-" + name, library.artifactId()),
                        () -> assertTrue(moduleInfo.contains("module dev.goldberry." + name + " {"), name));
            }
        }

        @Test
        @DisplayName("is found by its project")
        void isFound() {
            assertInstanceOf(Umbrella.class, PublishedModules.require("toolkit"));
            assertInstanceOf(Bom.class, PublishedModules.require("bom"));
        }

        @Test
        @DisplayName("every library is required, optional or a tool -- the BOM pins all three")
        void librariesPartition() {
            assertEquals(PublishedModules.libraries().size(),
                    PublishedModules.libraries(Inclusion.REQUIRED).size()
                            + PublishedModules.libraries(Inclusion.OPTIONAL).size()
                            + PublishedModules.libraries(Inclusion.TOOL).size());
        }

        @Test
        @DisplayName("leaves the weaver out: a build tool reaches no application's run time")
        void leavesTheToolsOut() {
            assertEquals(List.of("weaver"),
                    PublishedModules.libraries(Inclusion.TOOL).stream().map(Library::project).toList());
        }

        @Test
        @DisplayName("finds the Gradle plugin and its display name by its project")
        void findsThePlugin() {
            var plugin = assertInstanceOf(GradlePlugin.class, PublishedModules.require("gradle-plugin"));
            assertEquals("Goldberry Gradle plugin", PublishedModules.displayName(plugin));
        }
    }
}
