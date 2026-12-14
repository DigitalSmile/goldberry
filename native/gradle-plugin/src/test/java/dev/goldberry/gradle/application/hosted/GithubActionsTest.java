package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GithubActionsTest {
    private static final String REVISION = "a".repeat(40);
    private static final String TOKEN = "test-token";
    private static final String REPOSITORY = "/repos/team/counter";
    private static final URI RUN_URL = URI.create("https://github.com/team/counter/actions/runs/3000000000");
    private static final GithubActions.Run RUN = new GithubActions.Run(3000000000L, RUN_URL);

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        servers.forEach(server -> server.stop(0));
    }

    @Test
    void verifiesAndDispatchesTheExactRevision() throws IOException, InterruptedException {
        var api = server();
        api.createContext(REPOSITORY + "/commits/" + REVISION, exchange ->
                respond(exchange, 200, JsonOutput.toJson(Map.of("sha", REVISION))));
        var received = new AtomicReference<List<String>>();
        api.createContext(REPOSITORY + "/actions/workflows/build native.yaml/dispatches", exchange -> {
            received.set(List.of(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("X-GitHub-Api-Version"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            respond(exchange, 200, JsonOutput.toJson(Map.of("workflow_run_id", RUN.id(), "html_url", RUN_URL.toString())));
        });

        var actions = client(api);
        actions.verifyRevision(REVISION);
        assertEquals(RUN, actions.dispatch(REVISION, List.of("windows-x64", "macos-aarch64"), false));
        var request = received.get();
        assertEquals(List.of("POST", REPOSITORY + "/actions/workflows/build%20native.yaml/dispatches",
                "Bearer " + TOKEN, "2026-03-10"), request.subList(0, 4));
        assertEquals(Map.of("ref", "automation", "inputs",
                Map.of("sha", REVISION, "targets", "[\"windows-x64\",\"macos-aarch64\"]")),
                new JsonSlurper().parseText(request.get(4)));
        assertEquals(RUN, actions.dispatch(REVISION, List.of("linux-aarch64"), true));
        assertEquals(Map.of("ref", "automation", "inputs",
                Map.of("sha", REVISION, "targets", "[\"linux-aarch64\"]", "packages", "true")),
                new JsonSlurper().parseText(received.get().get(4)));
    }

    @Test
    void missingCommitDiagnosticIdentifiesRevisionAndRepository() throws IOException {
        var api = server();
        api.createContext(REPOSITORY + "/commits/" + REVISION, exchange -> respond(exchange, 404, TOKEN));
        var failure = assertThrows(IOException.class, () -> client(api).verifyRevision(REVISION));
        assertTrue(failure.getMessage().contains(REVISION));
        assertTrue(failure.getMessage().contains("team/counter"));
        assertFalse(failure.getMessage().contains(TOKEN));
    }

    @Test
    void rejectsMalformedCredentialsWithoutExposingTheirValue() {
        var failure = assertThrows(IllegalArgumentException.class, () ->
                new GithubActions("team/counter", "build.yml", "automation", TOKEN + "\n"));
        assertTrue(failure.getMessage().contains("goldberry.githubToken"));
        assertFalse(failure.getMessage().contains(TOKEN));
        assertNull(failure.getCause());
    }

    @Test
    void waitsForFailureAndReportsOnlyStatusChanges() throws IOException, InterruptedException {
        var api = server();
        var polls = new AtomicInteger();
        api.createContext(REPOSITORY + "/actions/runs/" + RUN.id(), exchange -> {
            var status = switch (polls.incrementAndGet()) {
                case 1, 2 -> "queued";
                case 3 -> "in_progress";
                default -> "completed";
            };
            respond(exchange, 200, JsonOutput.toJson(Map.of("status", status, "conclusion", "failure")));
        });
        var statuses = new ArrayList<String>();
        assertEquals("failure", client(api).await(RUN, Duration.ofSeconds(10), Duration.ZERO, statuses::add));
        assertEquals(List.of("queued", "in_progress", "completed"), statuses);
    }

    @Test
    void neverReportsUnrecognizedWorkflowValues() throws IOException, InterruptedException {
        var api = server();
        var polls = new AtomicInteger();
        api.createContext(REPOSITORY + "/actions/runs/" + RUN.id(), exchange -> {
            var status = polls.getAndIncrement() == 0 ? TOKEN : "completed";
            respond(exchange, 200, JsonOutput.toJson(Map.of("status", status, "conclusion", "https://invalid/" + TOKEN)));
        });
        var statuses = new ArrayList<String>();
        assertEquals("unknown", client(api).await(RUN, Duration.ofSeconds(10), Duration.ZERO, statuses::add));
        assertEquals(List.of("unknown", "completed"), statuses);
    }

    @Test
    void expiredWaitLinksTheWorkflowRun() throws IOException {
        var actions = client(server());
        var error = assertThrows(IOException.class,
                () -> actions.await(RUN, Duration.ZERO, Duration.ZERO, ignored -> {}));
        assertTrue(error.getMessage().contains("Timed out"));
        assertTrue(error.getMessage().contains(RUN_URL.toString()));
    }

    @Test
    void paginatesArtifactsAndDownloadsWithNoAuthorizationAtTheRedirect(@TempDir Path directory)
            throws IOException, InterruptedException {
        var api = server();
        var blob = server();
        var firstPage = IntStream.rangeClosed(1, 100)
                .mapToObj(id -> Map.of("id", id, "name", "other-" + id, "expired", true)).toList();
        var secondPage = List.of(Map.of("id", 101, "name", "windows-x64", "expired", false));
        api.createContext(REPOSITORY + "/actions/runs/" + RUN.id() + "/artifacts", exchange -> {
            var entries = switch (exchange.getRequestURI().getRawQuery()) {
                case "per_page=100&page=1" -> firstPage;
                case "per_page=100&page=2" -> secondPage;
                default -> List.of();
            };
            respond(exchange, 200, JsonOutput.toJson(Map.of("artifacts", entries, "total_count", 101)));
        });
        var initialAuth = new AtomicReference<String>();
        api.createContext(REPOSITORY + "/actions/artifacts/101/zip", exchange -> {
            initialAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().set("Location", url(blob) + "/blob?signed=credential");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        var redirectedAuth = new AtomicReference<>("request not received");
        blob.createContext("/blob", exchange -> {
            redirectedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, "archive");
        });
        var actions = client(api);
        var artifacts = actions.artifacts(RUN);
        assertEquals(101, artifacts.size());
        assertTrue(artifacts.get(0).expired());
        var destination = directory.resolve("artifact.zip");
        Files.writeString(destination, "previous longer content");
        actions.download(artifacts.get(100), destination);
        assertEquals("Bearer " + TOKEN, initialAuth.get());
        assertNull(redirectedAuth.get());
        assertEquals("archive", Files.readString(destination));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void rejectsOversizedDownloadsWithOrWithoutAContentLength(boolean declared, @TempDir Path directory)
            throws IOException {
        var api = server();
        api.createContext(REPOSITORY + "/actions/artifacts/101/zip", exchange -> {
            exchange.getResponseHeaders().set("Location", url(api) + "/oversized?signature=secret");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        api.createContext("/oversized", exchange -> {
            try (exchange) {
                var content = "too much content".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, declared ? content.length : 0);
                exchange.getResponseBody().write(content);
            }
        });
        var artifact = new GithubActions.Artifact(101, "windows-x64", false);
        var destination = Files.createFile(directory.resolve("artifact.zip"));
        var failure = assertThrows(IOException.class, () -> client(api).download(artifact, destination, 4));
        assertTrue(failure.getMessage().contains("4 byte download limit"), failure::getMessage);
        assertFalse(failure.getMessage().contains("signature"));
        assertTrue(Files.notExists(destination) || Files.size(destination) <= 4);
    }

    private HttpServer server() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        servers.add(server);
        return server;
    }

    private static GithubActions client(HttpServer api) {
        return new GithubActions(url(api), "team/counter", "build native.yaml", "automation", TOKEN);
    }

    private static URI url(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private static void respond(HttpExchange exchange, int status, String text) throws IOException {
        try (exchange) {
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
