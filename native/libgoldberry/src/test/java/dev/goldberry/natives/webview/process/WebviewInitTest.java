package dev.goldberry.natives.webview.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// An application's script runs before a page's own: the page's first inline
/// script already sees what it defined. A real page in a child JVM
/// ([WebviewInitProbe]), skipped without a display or WebKitGTK, as
/// [WebviewSignInTest] is.
@DisplayName("a page's init script")
class WebviewInitTest {

    @Test
    @DisplayName("runs before the document's own scripts, and eval reaches a binding")
    void runsFirst(@TempDir Path dir) throws IOException, InterruptedException {
        var result = ProbeProcess.run(dir, ProbeProcess.command(WebviewInitProbe.class), 90);
        var text = result.text();
        var output = text.lines().toList();
        assumeFalse(result.exit() == WebviewInitProbe.NO_PAGE, "no web view on this machine");
        assertEquals(0, result.exit(), text);

        assertTrue(output.contains("report [\"gb-9\"]"), "the document saw the init script's global:\n" + text);
        assertTrue(output.contains("report [\"from eval\"]"), text);
        assertTrue(output.contains("done"), text);
    }
}
