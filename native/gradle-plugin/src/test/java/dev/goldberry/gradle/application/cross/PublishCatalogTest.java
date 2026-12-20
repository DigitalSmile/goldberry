package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class PublishCatalogTest {
    private static final String WRITER = "Bearer writer";
    private static final String BASIC = "Basic YWN0b3I6dG9rZW4=";
    private static final String BASE = "/v2/" + Ghcr.REPOSITORY + "/";
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final AtomicInteger writes = new AtomicInteger();
    private volatile String location = BASE + "blobs/uploads/1?state=a%2Fb";
    private volatile boolean privatePackage;
    private volatile boolean corruptBlob;
    private volatile String redirect;
    private HttpServer server;
    private Ghcr registry;
    private Path zip;

    @BeforeEach
    void start(@TempDir Path root) throws IOException {
        zip = ToolchainsTest.assemble(root);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::reply);
        server.start();
        registry = new Ghcr(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), HttpClient.newHttpClient());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void verifiesCandidateAnonymouslyAndSkipsWritesForIdenticalCatalog() throws Exception {
        PublishCatalog.publish(registry, zip, WRITER);
        var payload = Files.readAllBytes(zip);
        var pin = Catalog.digest(payload);
        assertArrayEquals(payload, objects.get("blobs/sha256:" + pin));
        var nightly = objects.get("manifests/nightly");
        assertArrayEquals(objects.get("manifests/sha256-" + pin), nightly);
        var annotations = (Map<?, ?>) Toolchain.json(nightly).get("annotations");
        assertEquals("https://github.com/DigitalSmile/goldberry", annotations.get("org.opencontainers.image.source"));
        assertEquals(4, writes.get());
        PublishCatalog.publish(registry, zip, WRITER);
        assertEquals(4, writes.get());
    }

    @Test
    void anonymousReaderCarriesSignedCatalogsButNightlyCannotPublishThem() throws Exception {
        PublishCatalog.publish(registry, zip, WRITER);
        var root = zip.getParent();
        var route = SignCatalogTest.evidence(zip, root, "linux-x64", "linux-x64");
        var now = Instant.parse("2026-12-20T12:00:00Z");
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var signed = root.resolve("signed.zip");
        SignCatalog.write(zip, SignCatalogTest.policy(root, 1, now, List.of(route), List.of()), root, signed,
                keys.getPrivate(), keys.getPublic(), now);
        assertThrows(IOException.class, () -> PublishCatalog.publish(registry, signed, WRITER));
        var bytes = Files.readAllBytes(signed);
        var pin = Catalog.digest(bytes);
        var descriptor = new String(objects.get("manifests/nightly"), StandardCharsets.UTF_8)
                .replace(Catalog.digest(Files.readAllBytes(zip)), pin)
                .replace("\"size\":" + Files.size(zip), "\"size\":" + bytes.length);
        objects.put("manifests/sha256-" + pin, descriptor.getBytes(StandardCharsets.UTF_8));
        objects.put("blobs/sha256:" + pin, bytes);
        var download = root.resolve("download");
        registry.download(pin, download);
        assertEquals(1, SignedCatalog.read(download, keys.getPublic(), now).revision());
        assertEquals(4, writes.get());
    }

    @Test
    void pinnedReaderIgnoresNightlyAndRejectsWrongOrOversizedLayers() throws Exception {
        PublishCatalog.publish(registry, zip, WRITER);
        var pin = Catalog.digest(Files.readAllBytes(zip));
        var key = "manifests/sha256-" + pin;
        var manifest = new String(objects.get(key), StandardCharsets.UTF_8);
        var pending = zip.resolveSibling("pending");
        objects.remove("manifests/nightly");
        registry.download(pin, pending);
        assertEquals(-1, Files.mismatch(zip, pending));
        Files.delete(pending);
        for (var malformed : List.of(manifest.replace(pin, "0".repeat(64)),
                manifest.replace("application/zip", "text/plain"),
                manifest.replace(Catalog.NAME, "other.zip"),
                manifest.replace("\"size\":" + Files.size(zip), "\"size\":" + (Catalog.LIMIT + 1)))) {
            objects.put(key, malformed.getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class, () -> registry.download(pin, pending));
            assertFalse(Files.exists(pending));
        }
    }

    @Test
    void rejectsInsecureBlobRedirectWithoutExposingTheQuery() throws Exception {
        redirect = "http://example.invalid/artifact?private=1";
        var failure = assertThrows(IOException.class, () -> PublishCatalog.publish(registry, zip, WRITER));
        assertEquals("Invalid GHCR blob redirect", failure.getCause().getMessage());
        assertFalse(objects.containsKey("manifests/nightly"));
    }

    @Test
    void exchangesBasicCredentialsForPushAndPreservesAnOpaqueRepositoryPath() throws Exception {
        location = registry.endpoint("uploads/opaque-id").toString();
        var bearer = registry.token(BASIC);
        assertEquals(WRITER, bearer);
        PublishCatalog.publish(registry, zip, bearer);
        assertEquals(4, writes.get());
    }

    @Test
    void corruptPublicBlobDoesNotAdvanceNightly() {
        corruptBlob = true;
        var failure = assertThrows(IOException.class, () -> PublishCatalog.publish(registry, zip, WRITER));
        assertTrue(failure.getMessage().contains("Anonymous pull failed"));
        assertFalse(objects.containsKey("manifests/nightly"));
        assertEquals(3, writes.get());
    }

    @Test
    void failedAnonymousPullLeavesNightlyUntouchedAndCanResume() throws Exception {
        privatePackage = true;
        var failure = assertThrows(IOException.class, () -> PublishCatalog.publish(registry, zip, WRITER));
        assertTrue(failure.getMessage().contains("public"));
        assertFalse(objects.containsKey("manifests/nightly"));
        assertEquals(3, writes.get());
        privatePackage = false;
        PublishCatalog.publish(registry, zip, WRITER);
        assertEquals(4, writes.get());
    }

    @Test
    void rejectsExternalUploadLocationWithoutLoggingTheSignedQuery() {
        location = "https://other.invalid" + BASE + "blobs/uploads/1?token=private";
        var failure = assertThrows(IOException.class, () -> PublishCatalog.publish(registry, zip, WRITER));
        assertTrue(failure.getMessage().contains("location"));
        assertFalse(failure.getMessage().contains("private"));
        assertEquals(0, writes.get());
    }

    private void reply(HttpExchange exchange) throws IOException {
        try (exchange) {
            var uri = exchange.getRequestURI();
            var path = uri.getPath();
            var auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (path.equals("/token")) {
                var scope = "service=ghcr.io&scope=repository:" + Ghcr.REPOSITORY + ":pull";
                if (auth == null && !privatePackage && scope.equals(uri.getQuery())) {
                    respond(exchange, 200, "{\"token\":\"reader\"}".getBytes(StandardCharsets.UTF_8));
                } else if (BASIC.equals(auth) && (scope + ",push").equals(uri.getQuery())) {
                    respond(exchange, 200, "{\"token\":\"writer\"}".getBytes(StandardCharsets.UTF_8));
                } else {
                    respond(exchange, 403, null);
                }
                return;
            }
            var key = path.substring(BASE.length());
            if (exchange.getRequestMethod().equals("GET") && (WRITER.equals(auth) || "Bearer reader".equals(auth))) {
                if (redirect != null && key.startsWith("blobs/")) {
                    exchange.getResponseHeaders().add("Location", redirect);
                    respond(exchange, 307, null);
                    return;
                }
                var body = objects.get(key);
                if (corruptBlob && key.startsWith("blobs/") && body != null) {
                    body = new byte[body.length];
                }
                exchange.getResponseHeaders().add("Content-Type",
                        key.startsWith("manifests/") ? Ghcr.MANIFEST : "application/octet-stream");
                respond(exchange, body == null ? 404 : 200, body);
            } else if (!WRITER.equals(auth)) {
                respond(exchange, 401, null);
            } else if (key.equals("blobs/uploads/") && exchange.getRequestMethod().equals("POST")) {
                exchange.getResponseHeaders().add("Location", location);
                respond(exchange, 202, null);
            } else if (exchange.getRequestMethod().equals("PUT")) {
                var bytes = exchange.getRequestBody().readAllBytes();
                if (!key.startsWith("manifests/")) {
                    var digest = "sha256:" + Catalog.digest(bytes);
                    var expected = URI.create(location + (location.contains("?") ? "&" : "?") + "digest=" + digest);
                    if (!expected.getRawPath().equals(path) || !expected.getRawQuery().equals(uri.getRawQuery())) {
                        respond(exchange, 400, null);
                        return;
                    }
                    key = "blobs/" + digest;
                }
                objects.put(key, bytes);
                writes.incrementAndGet();
                respond(exchange, 201, null);
            } else {
                respond(exchange, 400, null);
            }
        }
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body == null ? -1 : body.length);
        if (body != null) {
            exchange.getResponseBody().write(body);
        }
    }
}
