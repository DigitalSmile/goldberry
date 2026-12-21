package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DarwinCrossTest {
    @Test
    void stagesThePrivateBuilderAndImportClientsWithoutTheDemo(@TempDir Path work) throws IOException {
        DarwinCross.stage(work);
        var darwin = work.resolve("darwin");
        assertTrue(Files.isRegularFile(work.resolve("cross/UnixBuilder.java")));
        assertTrue(Files.isRegularFile(darwin.resolve("gradle_build.py")));
        assertTrue(Files.isRegularFile(darwin.resolve("host/DefaultFileSystemProvider.java")));
        assertTrue(Files.readAllLines(darwin.resolve("target-files.txt")).contains("lib/libnet.dylib"));
        assertFalse(Files.exists(darwin.resolve("DarwinCounter.java")));
    }
}
