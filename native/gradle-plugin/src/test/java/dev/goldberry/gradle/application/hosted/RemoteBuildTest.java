package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.progress.BuildProgress;

@Timeout(20)
class RemoteBuildTest {
    private static final String REVISION = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String REPOSITORY = "/repos/team/counter";
    private static final String RUN = "/actions/runs/100";
    private static final String LOG_URL = "https://github.com/team/counter/actions/runs/100";
    private static final String WINDOWS = "windows-x64";
    private static final String MACOS = "macos-aarch64";

    @Test
    void keepsTheSuccessfulTargetOfAFailedRunAndIgnoresAnOlderRun(@TempDir Path directory)
            throws IOException, InterruptedException {
        try (var fixture = new RunFixture("completed")) {
            var result = fixture.collect(directory, Duration.ofSeconds(8));
            assertEquals(2, result.failures().size());
            assertTrue(result.failures().stream().anyMatch(message -> message.contains("reported failure")));
            assertSuccessfulSibling(directory, fixture, result);
            var events = fixture.events(WINDOWS);
            assertEquals(List.of("collect-native-artifacts", "hosted-dispatch", "hosted-queue", "hosted-transfer",
                            "native-smoke"),
                    events.stream().filter(event -> "started".equals(event.get("status")))
                            .map(event -> event.get("stepId")).toList());
            assertTrue(events.stream().filter(event -> !"collect-native-artifacts".equals(event.get("stepId")))
                    .allMatch(event -> "collect-native-artifacts".equals(event.get("parentId"))));
            assertTrue(events.stream().anyMatch(event -> "hosted-transfer".equals(event.get("stepId"))
                    && "progress".equals(event.get("status"))
                    && Integer.valueOf(fixture.artifact.length).equals(event.get("downloadedBytes"))));
            assertTrue(events.stream().anyMatch(event -> "hosted-transfer".equals(event.get("stepId"))
                    && "bytes".equals(event.get("unit"))
                    && Integer.valueOf(fixture.artifact.length).equals(event.get("completed"))
                    && Integer.valueOf(fixture.artifact.length).equals(event.get("total"))));
            assertEquals(List.of("started", "success"), outcomes(events, "collect-native-artifacts"));
            assertEquals(List.of("started", "success"), outcomes(events, "native-smoke"));
            assertTrue(outcomes(fixture.events(MACOS), "native-smoke").isEmpty());
            assertEquals(List.of("started", "failed"), outcomes(fixture.events(MACOS), "collect-native-artifacts"));
        }
    }

    @Test
    void keepsTheCompletedTargetWhenItsSiblingIsCancelled(@TempDir Path directory) throws Exception {
        try (var fixture = new RunFixture("completed", "cancelled")) {
            var result = fixture.collect(directory, Duration.ofSeconds(8));
            assertSuccessfulSibling(directory, fixture, result);
            assertEquals(List.of("started", "success"), outcomes(fixture.events(WINDOWS), "collect-native-artifacts"));
            assertEquals(List.of("started", "cancelled"), outcomes(fixture.events(MACOS), "collect-native-artifacts"));
            assertEquals(List.of("started", "cancelled"), outcomes(fixture.events(MACOS), "hosted-queue"));
            assertTrue(outcomes(fixture.events(MACOS), "hosted-transfer").isEmpty());
        }
    }

    @Test
    void interruptionClosesOpenStepsAndPreservesTheInterrupt(@TempDir Path directory) throws IOException {
        try (var fixture = new RunFixture("queued")) {
            fixture.interruptOnQueue = true;
            try {
                assertThrows(InterruptedException.class, () -> fixture.collect(directory, Duration.ofSeconds(8)));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            for (var target : List.of(WINDOWS, MACOS)) {
                var events = fixture.events(target);
                assertEquals(List.of("started", "success"), outcomes(events, "hosted-dispatch"));
                assertEquals(List.of("started", "cancelled"), outcomes(events, "hosted-queue"));
                assertEquals(List.of("started", "cancelled"), outcomes(events, "collect-native-artifacts"));
            }
            assertFalse(fixture.requests.contains(REPOSITORY + RUN + "/artifacts"));
        }
    }

    private static List<String> outcomes(List<Map<?, ?>> events, String step) {
        return events.stream().filter(event -> step.equals(event.get("stepId")))
                .map(event -> (String) event.get("status")).filter(status -> !"progress".equals(status)).toList();
    }

    @Test
    void stillCollectsTheAvailableSiblingIfTheRunStaysQueued(@TempDir Path directory)
            throws IOException, InterruptedException {
        try (var fixture = new RunFixture("queued")) {
            var result = fixture.collect(directory, Duration.ofSeconds(3));
            assertEquals(2, result.failures().size());
            assertTrue(result.failures().stream().anyMatch(message ->
                    message.contains("Timed out") && message.contains("runner availability")));
            assertTrue(result.progress().stream().anyMatch(message -> message.endsWith(" is queued")));
            assertSuccessfulSibling(directory, fixture, result);
        }
    }

    private static void assertSuccessfulSibling(Path directory, RunFixture fixture, Result result) throws IOException {
        assertTrue(result.failures().stream().allMatch(message -> message.contains(LOG_URL)));
        assertTrue(result.failures().stream().anyMatch(message -> message.contains(MACOS)));
        assertTrue(result.progress().stream().anyMatch(message -> message.contains(WINDOWS + " passed")));
        assertTrue(result.progress().stream().anyMatch(message -> message.endsWith(LOG_URL)));
        assertFalse(result.progress().toString().contains("test-token"));
        assertFalse(result.failures().toString().contains("test-token"));
        var output = directory.resolve("targets");
        assertEquals("image contents", Files.readString(output.resolve(WINDOWS).resolve("counter.exe")));
        assertEquals("counter smoke passed", Files.readString(output.resolve(WINDOWS).resolve("smoke.log")));
        assertFalse(Files.exists(output.resolve(MACOS)));
        assertTrue(fixture.requests.contains(REPOSITORY + RUN + "/artifacts"));
        assertFalse(fixture.requests.contains(REPOSITORY + "/actions/runs/99/artifacts"));
        assertFalse(fixture.requests.contains(REPOSITORY + "/actions/artifacts/9/zip"));
    }

    private record Result(List<String> failures, List<String> progress) {}

    private static final class RunFixture implements AutoCloseable {
        private final HttpServer server;
        private final List<String> requests = new CopyOnWriteArrayList<>();
        private final byte[] artifact = windowsZip();
        private final Map<String, Path> logs = new HashMap<>();
        private boolean interruptOnQueue;

        RunFixture(String status) throws IOException {
            this(status, "failure");
        }

        RunFixture(String status, String conclusion) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                try (exchange) {
                    var path = exchange.getRequestURI().getPath();
                    requests.add(path);
                    switch (path) {
                        case REPOSITORY + "/commits/" + REVISION -> json(exchange, Map.of("sha", REVISION));
                        case REPOSITORY + "/actions/workflows/build.yml/dispatches" ->
                                json(exchange, Map.of("workflow_run_id", 100, "html_url", LOG_URL + "?sig=test-token"));
                        case REPOSITORY + RUN -> json(exchange, Map.of("status", status, "conclusion", conclusion));
                        case REPOSITORY + RUN + "/artifacts" -> json(exchange, artifacts(WINDOWS, 10));
                        case REPOSITORY + "/actions/runs/99/artifacts" -> json(exchange, artifacts(MACOS, 9));
                        case REPOSITORY + "/actions/artifacts/10/zip" -> {
                            exchange.getResponseHeaders().set("Location", url() + "/windows-archive?sig=test-token");
                            exchange.sendResponseHeaders(302, -1);
                        }
                        case "/windows-archive" -> respond(exchange, artifact);
                        default -> exchange.sendResponseHeaders(404, -1);
                    }
                }
            });
            server.start();
        }

        Result collect(Path directory, Duration timeout) throws IOException, InterruptedException {
            var github = new GithubActions(url(), "team/counter", "build.yml", "main", "test-token");
            var progress = new ArrayList<String>();
            var temporary = Files.createDirectory(directory.resolve("scratch"));
            var failures = RemoteBuild.collect(github, List.of(WINDOWS, MACOS), REVISION, directory.resolve("targets"),
                    temporary, timeout, timeout, line -> {
                        progress.add(line);
                        if (interruptOnQueue && line.endsWith(" is queued")) {
                            Thread.currentThread().interrupt();
                        }
                    }, Map.of(), target -> {
                        var step = new BuildProgress(directory.resolve("logs"), target, ":goldberryBuildTargets",
                                Logging.getLogger(RemoteBuildTest.class), BuildProgress.Step.COLLECT);
                        assertFalse(logs.containsKey(target));
                        logs.put(target, step.logFile());
                        return step;
                    });
            return new Result(failures, progress);
        }

        List<Map<?, ?>> events(String target) throws IOException {
            var log = logs.get(target);
            var events = Files.readAllLines(log.resolveSibling("events.jsonl"));
            var recorded = events + Files.readString(log);
            assertFalse(recorded.contains("test-token"));
            assertFalse(recorded.contains("://"));
            return events.stream().<Map<?, ?>>map(line -> (Map<?, ?>) new JsonSlurper().parseText(line)).toList();
        }

        private URI url() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        @Override
        public void close() {
            server.stop(0);
        }

        private static Map<String, Object> artifacts(String target, int id) {
            return Map.of("total_count", 1, "artifacts",
                    List.of(Map.of("id", id, "name", HostedArtifacts.artifactName(target), "expired", false)));
        }

        private static void json(HttpExchange exchange, Map<String, ?> data) throws IOException {
            respond(exchange, JsonOutput.toJson(data).getBytes(StandardCharsets.UTF_8));
        }

        private static void respond(HttpExchange exchange, byte[] data) throws IOException {
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
        }

        private static byte[] windowsZip() throws IOException {
            var output = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(output)) {
                entry(zip, "manifest.json", JsonOutput.toJson(Map.of("target", WINDOWS, "revision", REVISION,
                        "executable", "counter.exe", "smoke", "passed")));
                entry(zip, "payload.exe", "image contents");
                entry(zip, "smoke.log", "counter smoke passed");
            }
            return output.toByteArray();
        }

        private static void entry(ZipOutputStream zip, String file, String contents) throws IOException {
            zip.putNextEntry(new ZipEntry(file));
            zip.write(contents.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }
}
