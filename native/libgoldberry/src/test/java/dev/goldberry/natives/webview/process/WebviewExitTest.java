package dev.goldberry.natives.webview.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// A process that has shown a page ends cleanly.
///
/// In a child JVM, because the defect is in the end of a process and nothing
/// inside one can watch its own exit handlers: WebKit dropped its default
/// context from `exit()` on the launcher's first thread, and its website data
/// store aborted the process for touching main-thread state from there — after
/// every line of the application had run.
@DisplayName("a process that showed a page")
class WebviewExitTest {

    @Test
    @DisplayName("exits with 0, and WebKit says nothing on the way out")
    void exitsCleanly(@TempDir Path dir) throws IOException, InterruptedException {
        var result = ProbeProcess.run(dir, ProbeProcess.command(WebviewExitProbe.class), 60);
        var text = result.text();
        assumeFalse(result.exit() == WebviewExitProbe.NO_PAGE, "no web view on this machine");
        assertEquals(
                0,
                result.exit(),
                "134 is WebKit aborting in an exit handler; the launcher must end the process on"
                        + " WebKit's thread:\n" + text);
        assertFalse(text.contains("WebKit encountered an internal error"), text);
    }
}
