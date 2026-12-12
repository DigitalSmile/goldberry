package dev.goldberry.natives.webview.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(20)
class ProbeProcessTest {
    @Test
    void capturesMoreThanAPipeCanHold(@TempDir Path dir) throws Exception {
        var result = ProbeProcess.run(dir, child("print"), 10);
        assertEquals(0, result.exit(), result.text());
        assertTrue(result.text().contains("x".repeat(256 * 1024)));
        assertTrue(result.text().contains("done"));
    }

    @Test
    void killsAChildThatKeepsItsOutputOpen(@TempDir Path dir) {
        var failure = assertThrows(AssertionError.class, () -> ProbeProcess.run(dir, child("block"), 0));
        assertTrue(failure.getMessage().contains("the probe did not finish"));
    }

    private static ProcessBuilder child(String action) {
        return new ProcessBuilder(
                ProcessHandle.current().info().command().orElseThrow(),
                "-cp",
                System.getProperty("java.class.path"),
                Child.class.getName(),
                action);
    }

    public static class Child {
        public static void main(String[] args) throws InterruptedException {
            if (args[0].equals("block")) {
                Thread.sleep(Long.MAX_VALUE);
            }
            System.out.print("x".repeat(256 * 1024));
            System.err.println("done");
        }
    }
}
