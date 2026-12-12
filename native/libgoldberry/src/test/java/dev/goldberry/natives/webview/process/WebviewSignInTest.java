package dev.goldberry.natives.webview.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// A page signs in, and the application gets what it needs out of the engine:
/// the HttpOnly session cookie no script can read, and the custom-scheme
/// redirect no engine can load.
///
/// A real page against a real server — `com.sun.net.httpserver` on loopback —
/// in a child JVM ([WebviewSignInProbe]). It needs a display and WebKitGTK, and
/// skips without either, the way [WebviewExitTest] does.
@DisplayName("a page that signs in")
class WebviewSignInTest {

    @Test
    @DisplayName("hands over its HttpOnly cookie and its redirect, cancels what it is told to, and signs out")
    void signsIn(@TempDir Path dir) throws IOException, InterruptedException {
        var command = ProbeProcess.command(WebviewSignInProbe.class);
        var requests = new CopyOnWriteArrayList<String>();
        var agents = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            if (exchange.getRequestURI().getPath().equals("/agent")) {
                agents.add(String.valueOf(exchange.getRequestHeaders().getFirst("User-Agent")));
            }
            if (exchange.getRequestURI().getPath().equals("/login")) {
                exchange.getResponseHeaders().add("Set-Cookie", "session=s3cr3t; Path=/; HttpOnly");
                exchange.getResponseHeaders().add("Set-Cookie", "theme=dark; Path=/");
                exchange.getResponseHeaders().add("Location", "myapp://callback?code=x");
                exchange.sendResponseHeaders(302, -1);
            } else {
                var body = "<!doctype html><title>home</title>".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        ProbeProcess result;
        try {
            var base = "http://127.0.0.1:" + server.getAddress().getPort();
            command.command().add(base);
            result = ProbeProcess.run(dir, command, 90);
        } finally {
            server.stop(0);
        }
        var text = result.text();
        var output = text.lines().toList();
        assumeFalse(result.exit() == WebviewSignInProbe.NO_PAGE, "no web view on this machine");
        assertEquals(0, result.exit(), text);

        assertTrue(output.contains("hooked true"), text);
        assertTrue(output.contains("callback myapp://callback?code=x"), text);
        assertTrue(output.contains("cookie session=s3cr3t httponly=true path=/"), text);
        assertTrue(output.contains("cookie theme=dark httponly=false path=/"), text);
        assertTrue(output.stream().anyMatch(line -> line.startsWith("navigate ") && line.endsWith("/blocked")), text);
        assertTrue(output.contains("deleted 1"), text);
        assertTrue(output.contains("after delete [session]"), text);
        assertTrue(output.contains("agent true"), text);
        assertTrue(output.contains("cleared true"), text);
        assertTrue(output.contains("after clear []"), text);
        assertEquals(List.of("GoldberryProbe/1"), agents, "the user agent the page sent");
        assertTrue(output.contains("done"), text);
        assertTrue(requests.contains("/login"), requests.toString());
        assertTrue(!requests.contains("/blocked"), "the refused navigation reached the server: " + requests);
    }
}
