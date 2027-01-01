package dev.goldberry.media.ffm;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.media.MediaNativesRequirement;
import dev.goldberry.media.ffm.layout.NativeLayout;

@DisplayName("MediaNatives")
class MediaNativesTest {

    @TempDir
    Path directory;

    private MediaPlatform platform;

    @BeforeEach
    void platform() {
        platform = MediaPlatform.current();
    }

    private void copyFixture() throws IOException {
        try (var in = LayoutFixture.class.getResourceAsStream(LayoutFixture.RESOURCE)) {
            Files.copy(in, directory.resolve(NativeLayout.FILE_NAME));
        }
    }

    private static String reason(MediaNatives.State state) {
        return assertInstanceOf(MediaNatives.State.Unavailable.class, state).reason();
    }

    @Test
    @DisplayName("refuses a directory with no layout file")
    void noLayout() {
        assertTrue(reason(MediaNatives.load(directory, platform)).startsWith("no " + NativeLayout.FILE_NAME));
    }

    @Test
    @DisplayName("refuses a layout file it cannot read")
    void badLayout() throws IOException {
        Files.writeString(directory.resolve(NativeLayout.FILE_NAME), "nonsense\n", StandardCharsets.UTF_8);
        assertTrue(reason(MediaNatives.load(directory, platform)).startsWith("unreadable"));
    }

    @Test
    @DisplayName("refuses a layout file of another ABI, or of none")
    void wrongAbi() throws IOException {
        Files.writeString(directory.resolve(NativeLayout.FILE_NAME), "abi=99\n", StandardCharsets.UTF_8);
        assertTrue(reason(MediaNatives.load(directory, platform)).contains("describes ABI 99"));
        Files.writeString(directory.resolve(NativeLayout.FILE_NAME), "const.A=1\n", StandardCharsets.UTF_8);
        assertTrue(reason(MediaNatives.load(directory, platform)).contains("does not say which ABI"));
    }

    @Test
    @DisplayName("checks the linked layout before binding symbols without any companion files")
    void linkedLayout() {
        var wrongAbi = MediaNatives.load(directory, platform, _ -> Optional.empty(), "abi=99\n");
        assertTrue(reason(wrongAbi).contains("describes ABI 99"));
        var missingSymbol = MediaNatives.load(directory, platform, _ -> Optional.empty(), "abi=" + MediaLibrary.ABI);
        assertTrue(reason(missingSymbol).contains("goldberry_media_abi"));
    }

    @Test
    @DisplayName("resolves all three entry points before calling the binary ABI")
    void bindingOrder() {
        MediaNativesRequirement.enforce();
        var library = MediaNatives.get();
        var exports = List.of("goldberry_media_abi", "goldberry_media_versions", "goldberry_media_tone_map");
        var layout = "abi=" + MediaLibrary.ABI;
        try (var arena = Arena.ofConfined()) {
            // An early ABI call would mask the missing second or third symbol.
            @SuppressWarnings("restricted")
            var wrongAbi = Linker.nativeLinker().upcallStub(
                    MethodHandles.constant(int.class, 99), FunctionDescriptor.of(JAVA_INT), arena);
            var requests = new ArrayList<String>();
            SymbolLookup source = name -> {
                requests.add(name);
                return name.equals(exports.getFirst()) ? Optional.of(wrongAbi) : library.lookup().find(name);
            };
            for (var missing : exports) {
                requests.clear();
                var state = MediaNatives.load(directory, platform, name -> {
                    if (!name.equals(missing)) return source.find(name);
                    requests.add(name);
                    return Optional.empty();
                }, layout);
                assertTrue(reason(state).contains("does not export " + missing), reason(state));
                assertEquals(exports.subList(0, exports.indexOf(missing) + 1), requests);
            }
            requests.clear();
            var state = MediaNatives.load(directory, platform, source, layout);
            assertEquals(exports, requests);
            assertTrue(reason(state).contains("is ABI 99"), reason(state));
        }
    }

    @Test
    @DisplayName("names the library when it is missing")
    void missingLibrary() throws IOException {
        copyFixture();
        assertEquals("no " + platform.fileName() + " in " + directory, reason(MediaNatives.load(directory, platform)));
    }

    @Test
    @DisplayName("refuses a library file that will not load, rather than crash")
    void unloadable() throws IOException {
        copyFixture();
        Files.writeString(directory.resolve(platform.fileName()), "not a library", StandardCharsets.UTF_8);
        assertTrue(reason(MediaNatives.load(directory, platform)).contains("would not load"));
    }

    @Test
    @DisplayName("loads the built library, checks it, and says what is in it")
    void loadsTheBuiltLibrary() {
        MediaNativesRequirement.enforce();
        var library = MediaNatives.get();
        assertEquals(MediaLibrary.ABI, library.media().abi().call());
        assertTrue(library.versions().startsWith("dav1d 1.5.5"), library.versions());
        assertTrue(library.versions().contains("libvpx v1.17.0"), library.versions());
        assertTrue(library.versions().contains("opus"), library.versions());
        assertTrue(library.versions().contains("theora Xiph.Org libtheora 1.2.0"), library.versions());
        assertTrue(library.versions().contains("FLAC 1.5.0"), library.versions());
    }
}
