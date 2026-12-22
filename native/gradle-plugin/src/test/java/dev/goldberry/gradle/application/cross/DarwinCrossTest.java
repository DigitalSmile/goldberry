package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import groovy.json.JsonSlurper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DarwinCrossTest {
    @Test
    void stagesThePrivateBuilderAndImportClientsWithoutTheDemo(@TempDir Path work) throws IOException {
        DarwinCross.stage(work);
        var darwin = work.resolve("darwin");
        assertTrue(Files.isRegularFile(work.resolve("cross/UnixBuilder.java")));
        assertTrue(Files.isRegularFile(work.resolve("cross/WindowsHostBuilder.java")));
        assertTrue(Files.isRegularFile(work.resolve("cross/WindowsHostBuilderTest.java")));
        assertTrue(Files.isRegularFile(work.resolve("cross/WindowsHostProviders.java")));
        assertTrue(Files.isRegularFile(work.resolve("cross/UnixFeature.java")));
        assertTrue(Files.isRegularFile(darwin.resolve("gradle_build.py")));
        assertTrue(Files.isRegularFile(darwin.resolve("host/DefaultFileSystemProvider.java")));
        assertTrue(Files.readAllLines(darwin.resolve("target-files.txt")).containsAll(List.of(
                "lib/libnet.dylib", "lib/libmanagement_ext.dylib", "lib/static/darwin-aarch64/libmanagement_ext.a",
                "lib/static/darwin-aarch64/libmanagement_ext.a.symbols")));
        assertFalse(Files.exists(darwin.resolve("DarwinCounter.java")));
    }

    @Test
    void preservesWindowsPathsAndArgumentsLongerThanAProcessCommandLine(@TempDir Path work) throws IOException {
        var args = List.of("--module-path", "C:\\Program Files\\π\\one.jar;".repeat(2_000),
                "-Dliteral=\"two words\" & %PATH%", "-cp", "D:\\app\\lib.jar");
        var home = work.resolve("GraalVM CE");
        var abi = work.resolve("abi.zip");
        DarwinCross.writeArguments(work, home, abi, work.toFile(), args);
        assertEquals(List.of(home.toString(), abi.toString(), work.toString(), args),
                new JsonSlurper().parseText(Files.readString(work.resolve("application.json"))));
    }
}
