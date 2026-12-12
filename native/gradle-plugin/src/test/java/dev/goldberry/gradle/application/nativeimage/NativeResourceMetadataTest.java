package dev.goldberry.gradle.application.nativeimage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import groovy.json.JsonSlurper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeResourceMetadataTest {

    @TempDir
    Path directory;

    @Test
    void registersPackagedKdlAndCssAndConfiguredGlobsInTheApplicationModule() throws IOException {
        var jar = jarWith("app", "app/ui/menu.kdl", "app/images/logo.svg", "app/ui/[é]*\".css");
        var json = NativeResourceMetadata.metadata(jar.toFile(), "dev.goldberry.app",
                List.of("app/ui/menu.kdl", "app/images/**", "app/images/**"), List.of());

        assertEquals(Map.of("resources", List.of(
                Map.of("module", "dev.goldberry.app", "glob", "app/images/**"),
                Map.of("module", "dev.goldberry.app", "glob", "app/ui/\\[é\\]\\*\".css"),
                Map.of("module", "dev.goldberry.app", "glob", "app/ui/menu.kdl"))),
                new JsonSlurper().parseText(json));
    }

    @Test
    void registersClassifierLibrariesAndSidecarsOnTheClasspath() throws IOException {
        var app = jarWith("app", "app/ui/menu.kdl");
        var core = jarWith("core-linux-x64", "dev/goldberry/natives/linux-x64/libgoldberry.so",
                "dev/goldberry/natives/linux-x64/libgoldberry-webview.so", "META-INF/NOTICE");
        var media = jarWith("media-linux-x64", "dev/goldberry/media/natives/linux-x64/libgoldberry-media.so",
                "dev/goldberry/media/natives/linux-x64/media-layout.properties", "META-INF/MANIFEST.MF");
        var json = NativeResourceMetadata.metadata(app.toFile(), "dev.goldberry.app", List.of(),
                List.of(core.toFile(), media.toFile()));

        assertEquals(Map.of("resources", List.of(
                Map.of("module", "dev.goldberry.app", "glob", "app/ui/menu.kdl"),
                Map.of("glob", "dev/goldberry/media/natives/linux-x64/libgoldberry-media.so"),
                Map.of("glob", "dev/goldberry/media/natives/linux-x64/media-layout.properties"),
                Map.of("glob", "dev/goldberry/natives/linux-x64/libgoldberry-webview.so"),
                Map.of("glob", "dev/goldberry/natives/linux-x64/libgoldberry.so"))),
                new JsonSlurper().parseText(json));
    }

    @Test
    void writesAnEmptyResourceListWhenNoResourcesAreSelected() throws IOException {
        var jar = jarWith("app", "app/App.class", "META-INF/native-image/app/reachability-metadata.json");
        var json = NativeResourceMetadata.metadata(jar.toFile(), "dev.goldberry.app", List.of(), List.of());

        assertEquals(Map.of("resources", List.of()), new JsonSlurper().parseText(json));
    }

    private Path jarWith(String name, String... entries) throws IOException {
        var path = directory.resolve(name + ".jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(path))) {
            for (var entry : entries) {
                jar.putNextEntry(new JarEntry(entry));
                jar.closeEntry();
            }
        }
        return path;
    }
}
