package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WindowsHostTest {
    @Test
    void findsTheCompilerInAQuotedDirectoryAndSkipsInvalidPathEntries(@TempDir Path work) throws IOException {
        var bin = Files.createDirectory(work.resolve("LLVM tools"));
        var compiler = Files.createFile(bin.resolve("clang.exe"));
        assertTrue(Files.isExecutable(compiler) || compiler.toFile().setExecutable(true));
        assertEquals(compiler, LinuxCross.driver("clang.exe", new String[]{"invalid\0", ".", "\"" + bin + "\""}));
        assertThrows(IOException.class, () -> LinuxCross.driver("clang.exe", new String[]{"", "."}));
    }

    @Test
    void usesOneUtf8ArgumentFileEvenForVeryLongModulePaths(@TempDir Path work) throws IOException {
        var home = work.resolve("Test JDK");
        var file = work.resolve("builder options.args");
        var element = "C:\\Test %PATH% & 文件\\lib.jar;";
        var args = List.of("--module-path", element.repeat(2000), "-Dmessage=\"quoted\"", "C:\\");
        assertEquals(List.of(home.resolve("lib/svm/bin/native-image.exe").toString(), "@" + file.toAbsolutePath()),
                WindowsHost.driver(home, file, args));
        assertEquals(List.of("\"--module-path\"", "\"" + "C:\\\\Test %PATH% & 文件\\\\lib.jar;".repeat(2000) + "\"",
                "\"-Dmessage=\\\"quoted\\\"\"", "\"C:\\\\\""), Files.readAllLines(file));
        assertThrows(FileAlreadyExistsException.class, () -> WindowsHost.driver(home, file, List.of("other")));
    }

    @Test
    void rejectsInjectedOptionsAndOverridesOfTheTargetSecurityFile(@TempDir Path work) {
        assertThrows(IOException.class, () -> WindowsHost.driver(work, work.resolve("unsafe.args"),
                List.of("a\n--target=windows-amd64")));
        for (var option : List.of("-J-Dgoldberry.unix.security=other", "@overrides")) {
            assertThrows(IOException.class, () -> CrossBuilder.options(new ArrayList<>(List.of("-cp", "app", option))));
        }
    }
}
