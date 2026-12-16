package dev.goldberry.gradle.application.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;

import com.sun.net.httpserver.HttpServer;
import groovy.json.JsonSlurper;
import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.progress.BuildProgress;

@Timeout(30)
class ReleaseArchivesTest {
    private static final NativeArchive RELEASE = new NativeArchive("2026.4.1", "linux-x64", "dynamic");
    private static final String NAME = "goldberry-2026.4.1-linux-x64-dynamic.zip";
    private static final String REQUEST = "/download/v2026.4.1/" + NAME;
    private static final String SIGNED = "/blob?signature=private";
    private static final byte[] CONTENT = {1, 2, 3};

    @TempDir
    Path root;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private URI base;
    private String pin;

    @BeforeEach
    void prepare() throws Exception {
        pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CONTENT));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/download/");
        server.createContext("/", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestURI().toString());
                exchange.getResponseHeaders().set("Location", SIGNED);
                exchange.sendResponseHeaders(302, -1);
            }
        });
    }

    private void serve(int length) {
        server.createContext("/blob", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestURI().toString());
                exchange.getResponseHeaders().set("Connection", "close");
                exchange.sendResponseHeaders(200, CONTENT.length);
                exchange.getResponseBody().write(CONTENT, 0, length);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void reportsTransferBytesOnlyForUncachedDownloads() throws IOException {
        serve(CONTENT.length);
        var releases = new ReleaseArchives(root.resolve("cache"), false, base);
        for (var attempt : List.of("cold", "warm")) {
            try (var progress = progress(RELEASE)) {
                releases.fetch(RELEASE, pin, root.resolve(attempt), progress);
                progress.success();
                var lines = Files.readAllLines(progress.logFile().resolveSibling("events.jsonl"));
                var samples = lines.stream().map(line -> (Map<?, ?>) new JsonSlurper().parseText(line))
                        .filter(event -> "bytes".equals(event.get("unit"))).toList();
                assertEquals(attempt.equals("cold") ? 1 : 0, samples.size());
                for (var sample : samples) {
                    assertEquals(CONTENT.length, sample.get("completed"));
                    assertEquals(CONTENT.length, sample.get("total"));
                }
                assertFalse(lines.toString().contains("private"));
            }
        }
    }

    @Test
    void fetchesOnlyThePinnedAssetAndRechecksCachedBytes() throws IOException {
        serve(CONTENT.length);
        var cached = root.resolve("cache").resolve(pin).resolve(NAME);
        assertArrayEquals(CONTENT, fetch(RELEASE, false, "cold"));
        assertArrayEquals(CONTENT, Files.readAllBytes(cached));
        assertArrayEquals(CONTENT, fetch(RELEASE, true, "offline"));
        assertArrayEquals(CONTENT, fetch(RELEASE, false, "warm"));
        Files.writeString(cached, "corrupt");
        var corrupt = assertThrows(IOException.class, () -> fetch(RELEASE, true, "rejected"));
        assertTrue(corrupt.getMessage().contains("SHA-256"), corrupt::getMessage);
        assertEquals(List.of(REQUEST, SIGNED), requests);
        assertArrayEquals(CONTENT, fetch(RELEASE, false, "repaired"));
        assertArrayEquals(CONTENT, Files.readAllBytes(cached));
        assertEquals(List.of(REQUEST, SIGNED, REQUEST, SIGNED), requests);
    }

    @Test
    void offlineMissAndSnapshotNeverContactTheReleaseServer() {
        serve(CONTENT.length);
        var snapshot = new NativeArchive("2026.4-SNAPSHOT", "linux-x64", "dynamic");
        var absent = assertThrows(IOException.class, () -> fetch(RELEASE, true, "absent"));
        assertTrue(absent.getMessage().contains("--offline"), absent::getMessage);
        var local = assertThrows(IOException.class, () -> fetch(snapshot, false, "snapshot"));
        assertTrue(local.getMessage().contains("goldberry.nativeArchives"), local::getMessage);
        assertTrue(requests.isEmpty());
    }

    @Test
    void requiresOneTrustedPinBeforeAnyRequest() throws IOException {
        serve(CONTENT.length);
        var releases = new ReleaseArchives(root.resolve("cache"), false, base);
        var line = pin + "  " + NAME + "\n";
        for (var text : List.of(line.replace("dynamic", "static"), line + line)) {
            var pins = Files.writeString(root.resolve("SHA256SUMS"), text);
            try (var progress = progress(RELEASE)) {
                var error = assertThrows(IOException.class, () -> RELEASE.install(null, releases, pins,
                        List.of("core"), root.resolve("staged"), progress));
                assertTrue(error.getMessage().contains("one SHA-256 entry"), error::getMessage);
            }
        }
        assertTrue(requests.isEmpty());
        assertEmptyCache();
    }

    @Test
    void interruptedTransferDoesNotPublishAnArchive() throws Exception {
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        server.createContext("/blob", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                started.countDown();
                finish.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        var transfer = new FutureTask<>(() -> {
            assertThrows(InterruptedIOException.class, () -> fetch(RELEASE, false, "cancelled"));
            return Thread.currentThread().isInterrupted();
        });
        var worker = new Thread(transfer);
        worker.start();
        try {
            started.await();
            worker.interrupt();
            assertTrue(transfer.get());
        } finally {
            finish.countDown();
        }
        assertEmptyCache();
        try (var logs = Files.walk(root.resolve("logs"))) {
            var events = logs.filter(file -> file.endsWith("events.jsonl")).findFirst().orElseThrow();
            assertTrue(Files.readString(events).contains("\"status\":\"cancelled\""));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void truncatedOrMismatchedDownloadLeavesNoCacheEntryOrCredentials(boolean truncated) throws IOException {
        serve(truncated ? CONTENT.length - 1 : CONTENT.length);
        if (!truncated) {
            pin = "0".repeat(64);
        }
        var failure = assertThrows(IOException.class, () -> fetch(RELEASE, false, "invalid"));
        assertTrue(failure.getMessage().contains(truncated ? NAME : "SHA-256"), failure::getMessage);
        // The HTTP client can retry a GET when the stream ends prematurely.
        assertEquals(REQUEST, requests.get(0));
        assertTrue(requests.size() >= 2 && requests.stream().skip(1).allMatch(SIGNED::equals));
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            assertFalse(cause.toString().contains("private"));
        }
        try (var files = Files.walk(root.resolve("logs"))) {
            for (var log : files.filter(Files::isRegularFile).toList()) {
                assertFalse(Files.readString(log).contains("private"));
            }
        }
        assertEmptyCache();
    }

    private void assertEmptyCache() throws IOException {
        var cache = root.resolve("cache");
        if (Files.exists(cache)) {
            try (var files = Files.walk(cache)) {
                assertTrue(files.noneMatch(Files::isRegularFile));
            }
        }
    }

    private byte[] fetch(NativeArchive archive, boolean offline, String attempt) throws IOException {
        var snapshot = root.resolve(attempt);
        try (var progress = progress(archive)) {
            new ReleaseArchives(root.resolve("cache"), offline, base).fetch(archive, pin, snapshot, progress);
            progress.success();
            return Files.readAllBytes(snapshot);
        }
    }

    private BuildProgress progress(NativeArchive archive) throws IOException {
        return new BuildProgress(root.resolve("logs"), archive.target(), ":goldberryResolveNativeLibraries",
                Logging.getLogger(ReleaseArchivesTest.class));
    }
}
