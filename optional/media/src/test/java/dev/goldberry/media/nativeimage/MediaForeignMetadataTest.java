package dev.goldberry.media.nativeimage;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.foreign.FunctionDescriptor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.media.ffm.DowncallShape;
import dev.goldberry.media.ffm.MediaDescriptors;

/// The one file an image of this module is built from: the media bindings'
/// shapes and the system decoders', and the natives jar's resources. A foreign call is
/// registered because it exists, not because a traced run reached it.
@DisplayName("MediaForeignMetadata")
class MediaForeignMetadataTest {

    @Test
    @DisplayName("the same media jar registers libvpx flags and deadlines for LP64 and LLP64")
    void vpxUsesBothCLongWidths() {
        var json = MediaForeignMetadata.render();
        for (var cLong : List.of(JAVA_LONG, JAVA_INT)) {
            var init = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, cLong, JAVA_INT);
            var decode = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, cLong);
            for (var descriptor : List.of(init, decode)) {
                var entry = MetadataGrammar.entry(descriptor);
                assertEquals(
                        1L, json.lines().filter(line -> line.contains(entry)).count(), entry);
            }
        }
    }

    @Test
    @DisplayName("holds the media bindings' shapes and every system decoder's, each once")
    void bothHalves() {
        var downcalls = MediaForeignMetadata.downcalls();
        assertEquals(downcalls.size(), new HashSet<>(downcalls).size());
        assertTrue(downcalls.containsAll(MediaDescriptors.downcalls()));
        assertTrue(downcalls.containsAll(
                PlatformDescriptors.downcalls().stream().map(DowncallShape::of).toList()));

        var upcalls = MediaForeignMetadata.upcalls();
        assertTrue(upcalls.containsAll(MediaDescriptors.UPCALLS));
        assertTrue(upcalls.containsAll(PlatformDescriptors.UPCALLS));
    }

    @Test
    @DisplayName("writes the file, with the natives jar's resources and every shape")
    void writes(@TempDir Path directory) throws IOException {
        var target = directory.resolve("META-INF/native-image/x/reachability-metadata.json");
        MediaForeignMetadata.main(new String[] {target.toString()});

        var json = Files.readString(target);
        assertTrue(json.contains("{\"glob\": \"" + MediaForeignMetadata.NATIVES_GLOB + "\"}"), json);
        for (var downcall : MediaForeignMetadata.downcalls()) {
            assertTrue(json.contains(MetadataGrammar.entry(downcall)), downcall::toString);
        }
        for (var upcall : MediaForeignMetadata.upcalls()) {
            assertTrue(json.contains(MetadataGrammar.entry(upcall)), upcall::toString);
        }
        assertEquals(
                MediaForeignMetadata.downcalls().size()
                        + MediaForeignMetadata.upcalls().size(),
                json.lines().filter(line -> line.contains("\"returnType\"")).count());
        assertTrue(json.endsWith("}\n"));
    }

    @Test
    @DisplayName("refuses to run without exactly one path")
    void usage() {
        assertThrows(IllegalArgumentException.class, () -> MediaForeignMetadata.main(new String[0]));
    }
}
