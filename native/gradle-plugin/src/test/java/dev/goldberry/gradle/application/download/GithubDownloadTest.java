package dev.goldberry.gradle.application.download;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class GithubDownloadTest {
    @Test
    void failureOmitsSignedLocationAndResponseBody(@TempDir Path directory) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            try (exchange) {
                var bytes = "private body".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(403, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/file?signature=secret");
            var output = directory.resolve("asset.zip");
            var client = HttpClient.newHttpClient();
            var failure = assertThrows(IOException.class,
                    () -> GithubDownload.download(client, url, "asset.zip", output, 1024));
            assertEquals("GitHub artifact asset.zip download returned HTTP 403.", failure.getMessage());
            assertNull(failure.getCause());
            assertTrue(Files.notExists(output));
        } finally {
            server.stop(0);
        }
    }
}
