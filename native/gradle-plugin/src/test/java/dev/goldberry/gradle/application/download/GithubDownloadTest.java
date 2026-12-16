package dev.goldberry.gradle.application.download;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(30)
class GithubDownloadTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reportsRunningAndFinalBytesOnTheCaller(boolean declared, @TempDir Path directory)
            throws IOException, InterruptedException {
        var reported = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, declared ? 2 : 0);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                reported.await();
                exchange.getResponseBody().write(2);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/file?signature=secret");
            var output = Files.createFile(directory.resolve("asset.zip"));
            var caller = Thread.currentThread();
            var samples = new ArrayList<Long>();
            GithubDownload.download(HttpClient.newHttpClient(), url, "asset.zip", output, 2, (completed, total) -> {
                assertSame(caller, Thread.currentThread());
                assertEquals(declared ? 2 : -1, total);
                samples.add(completed);
                reported.countDown();
            });
            assertEquals(List.of(1L, 2L), samples);
            assertEquals(2, Files.size(output));
        } finally {
            reported.countDown();
            server.stop(0);
        }
    }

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
