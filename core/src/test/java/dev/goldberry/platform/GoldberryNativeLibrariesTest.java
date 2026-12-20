package dev.goldberry.platform;

import static dev.goldberry.platform.GoldberryNativeLibraries.path;
import static dev.goldberry.platform.GoldberryNativeLibraries.target;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class GoldberryNativeLibrariesTest {
    private static final String ROOT = "goldberry.native.root";

    @TempDir
    Path temporary;

    private Path root;
    private Path descriptor;
    private String previous;

    @BeforeEach
    void install() throws IOException {
        root = Files.createDirectory(temporary.toRealPath().resolve("staged app"));
        descriptor = root.resolve("goldberry-native-libraries.tsv");
        previous = System.setProperty(ROOT, root.toString());
    }

    @AfterEach
    void restoreRoot() {
        if (previous == null) {
            System.clearProperty(ROOT);
        } else {
            System.setProperty(ROOT, previous);
        }
    }

    private void describe(String rows) throws IOException {
        var host = target(System.getProperty("os.name"), System.getProperty("os.arch"));
        Files.writeString(descriptor, "goldberry-native-libraries\t1\t" + host + "\n" + rows);
    }

    @Test
    void selectsOnlyTheRequestedFilesAndFollowsAMove() throws IOException {
        var lib = Files.createDirectory(root.resolve("lib"));
        var entry = Files.writeString(lib.resolve("codec.so"), "entry");
        var support = Files.createFile(lib.resolve("données"));
        describe("other\tmissing.so\ncodec\tlib/codec.so\tlib/données\n");
        assertEquals(entry, path("codec"));
        assertThrows(IOException.class, () -> path("other"));
        assertThrows(IOException.class, () -> path("unknown"));
        Files.delete(support);
        assertThrows(IOException.class, () -> path("codec"));
        Files.createFile(support);
        var moved = Files.move(root, root.resolveSibling("moved"));
        System.setProperty(ROOT, moved.toString());
        assertEquals(moved.resolve("lib/codec.so"), path("codec"));
    }

    @Test
    void requiresAnExplicitAbsoluteJvmRootAndAnExactHeader() throws IOException {
        assertThrows(IOException.class, () -> path("codec"));
        Files.writeString(root.resolve("entry"), "library");
        Files.writeString(descriptor, "goldberry-native-libraries\t1\twrong-target\ncodec\tentry\n");
        assertThrows(IOException.class, () -> path("codec"));
        describe("codec\tentry\n");
        Files.writeString(descriptor, Files.readString(descriptor).replace("\t1\t", "\t2\t"));
        assertThrows(IOException.class, () -> path("codec"));
        describe("codec\tentry\n");
        System.setProperty(ROOT, ".");
        assertTrue(assertThrows(IOException.class, () -> path("codec"))
                .getMessage()
                .contains(ROOT));
        System.clearProperty(ROOT);
        assertTrue(assertThrows(IOException.class, () -> path("codec"))
                .getMessage()
                .contains(ROOT));
    }

    @Test
    void rejectsBadRowsEvenAfterFindingTheRequestedLibrary() throws IOException {
        Files.writeString(root.resolve("entry"), "library");
        for (var row : List.of(
                "codec\tentry",
                "missing",
                "\tentry",
                "other\t",
                "other\t../entry",
                "other\t/a",
                "other\ta//b",
                "other\ta/./b",
                "other\tC:/file",
                "other\tlib\\a",
                "other\tentry\t../data")) {
            describe("codec\tentry\n" + row + "\n");
            assertThrows(IOException.class, () -> path("codec"), row);
        }
        Files.writeString(root.resolve("entry"), "");
        describe("codec\tentry\n");
        assertThrows(IOException.class, () -> path("codec"));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void preservesAnInternalAliasAndRejectsEscapingLinks() throws IOException {
        var alias = Files.createSymbolicLink(root.resolve("lib.so"), Path.of("lib.so.1"));
        Files.writeString(root.resolve("lib.so.1"), "library");
        describe("codec\tlib.so\n");
        assertEquals(alias, path("codec"));
        Files.createSymbolicLink(root.resolve("escape"), Files.writeString(temporary.resolve("outside"), "other"));
        describe("codec\tlib.so\tescape\n");
        assertThrows(IOException.class, () -> path("codec"));
        describe("codec\tescape\n");
        assertThrows(IOException.class, () -> path("codec"));
    }

    @Test
    void matchesDescriptorIdsAcrossPublishedHosts() throws IOException {
        assertEquals("linux-x64", target("Linux", "amd64"));
        assertEquals("linux-arm64", target("Linux", "aarch64"));
        assertEquals("macos-arm64", target("Mac OS X", "arm64"));
        assertEquals("windows-x64", target("Windows 11", "x86_64"));
        assertThrows(IOException.class, () -> target("Windows 11", "arm64"));
        assertThrows(IOException.class, () -> target("Linux", "x86"));
    }
}
