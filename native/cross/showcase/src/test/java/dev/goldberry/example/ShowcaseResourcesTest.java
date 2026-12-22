package dev.goldberry.example;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;

import org.junit.jupiter.api.Test;

/// Checks the standalone application's resources without loading foreign libraries.
class ShowcaseResourcesTest {
    @Test
    void includesPreparedAssetsAndTheOfflinePreview() {
        for (var resource : List.of("catalog/lucide-categories.txt", "catalog/emoji-groups.txt",
                "spelling/en_US.aff", "spelling/en_US.dic", "gpu/shaders.properties",
                "ui/html.kdl", "ui/html-sample.html", "showcase.css")) {
            assertNotNull(Showcase.class.getResource(resource), resource);
        }
    }

    @Test
    void includesTheHostClassifiersAndGeneratedNativeLayouts() {
        var platform = System.getProperty("showcase.host");
        for (var resource : List.of("natives/%s/" + System.mapLibraryName("goldberry"),
                "media/natives/%s/" + System.mapLibraryName("goldberry-media"),
                "vector/natives/%s/" + System.mapLibraryName("goldberry-vector"),
                "html/natives/%s/" + System.mapLibraryName("goldberry_litehtml"),
                "media/natives/%s/media-layout.properties", "vector/natives/%s/vector.properties")) {
            var path = "/dev/goldberry/" + resource.formatted(platform);
            assertNotNull(Showcase.class.getResource(path), path);
        }
    }
}
