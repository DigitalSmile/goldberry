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
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final AtomicInteger writes = new AtomicInteger();
    private volatile String location = BASE + "blobs/uploads/1?state=a%2Fb";
    private volatile boolean privatePackage;
    private volatile boolean corruptBlob;
    private volatile boolean moveStableOnDownload;
    private volatile int stableFailure;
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
    void separatesImmutableStagingAndReadOnlyRehearsalFromStablePromotion() throws Exception {
        var root = zip.getParent();
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var route = SignCatalogTest.qualifiedEvidence(zip, root, "linux-x64", "windows-x64");
        var signed = signed(keys, CLOCK, 1, List.of(route), List.of());
        var pin = Catalog.digest(Files.readAllBytes(signed));
        PublishCatalog.stage(registry, signed, WRITER, keys.getPublic(), CLOCK);
        assertEquals(3, writes.get());
        assertFalse(objects.containsKey("manifests/stable"));
        assertFalse(objects.containsKey("manifests/nightly"));
        var output = root.resolve("reviewed").resolve(Catalog.NAME);
        PublishCatalog.verify(registry, pin, output, keys.getPublic(), CLOCK);
        assertEquals(-1, Files.mismatch(signed, output));
        assertEquals(3, writes.get());
        PublishCatalog.promote(registry, output, WRITER, keys.getPublic(), CLOCK);
        assertEquals(4, writes.get());
        assertEquals(pin, registry.pin("stable", WRITER));

        // Stale approvals fail even if the staged ZIP has not expired.
        var withdrawn = signed(keys, CLOCK, 2, List.of(), List.of(route));
        PublishCatalog.stage(registry, withdrawn, WRITER, keys.getPublic(), CLOCK);
        var updated = Catalog.digest(Files.readAllBytes(withdrawn));
        assertThrows(IOException.class, () -> PublishCatalog.verify(registry, updated, output, keys.getPublic(), CLOCK));
        assertEquals(-1, Files.mismatch(signed, output));
        PublishCatalog.promote(registry, withdrawn, WRITER, keys.getPublic(), CLOCK);
        assertThrows(IOException.class, () -> PublishCatalog.verify(registry, pin, output, keys.getPublic(), CLOCK));
        assertEquals(updated, registry.pin("stable", WRITER));
        assertEquals(8, writes.get());
    }

    @Test
    void incompleteOrUnsignedEvidenceCannotBeStagedOrRehearsed() throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var route = SignCatalogTest.evidence(zip, zip.getParent(), "linux-x64", "windows-x64");
        var weak = signed(keys, CLOCK, 1, List.of(route), List.of());
        for (var bad : List.of(zip, weak)) {
            assertThrows(IOException.class, () -> PublishCatalog.stage(registry, bad, WRITER, keys.getPublic(), CLOCK));
        }
        assertEquals(0, writes.get());
        PublishCatalog.publish(registry, zip, WRITER);
        var pin = Catalog.digest(Files.readAllBytes(zip));
        var output = zip.resolveSibling("review.zip");
        assertThrows(IOException.class, () -> PublishCatalog.verify(registry, pin, output, keys.getPublic(), CLOCK));
        assertFalse(Files.exists(output));
        assertFalse(objects.containsKey("manifests/stable"));
        assertEquals(4, writes.get());
    }

    @Test
    void onlyPromotesSignedDecisionsAndLeavesNightlyUntouched() throws Exception {
        PublishCatalog.publish(registry, zip, WRITER);
        var nightly = objects.get("manifests/nightly");
        var root = zip.getParent();
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var route = SignCatalogTest.qualifiedEvidence(zip, root, "linux-x64", "linux-x64");
        var signed = signed(keys, CLOCK, 1, List.of(route), List.of());
        assertThrows(IOException.class, () -> PublishCatalog.publish(registry, signed, WRITER));
        assertThrows(IOException.class, () -> PublishCatalog.promote(registry, zip, WRITER, keys.getPublic(), CLOCK));
        assertEquals(4, writes.get());
        PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), CLOCK);
        var download = root.resolve("download");
        assertEquals(Catalog.digest(Files.readAllBytes(signed)), registry.downloadStable(download));
        assertEquals(1, SignedCatalog.read(download, keys.getPublic(), CLOCK.instant()).revision());
        assertArrayEquals(nightly, objects.get("manifests/nightly"));
        assertEquals(8, writes.get());
        PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), CLOCK);
        assertEquals(8, writes.get());
    }

    @Test
    void refreshCanReuseVerifiedBytesOnServiceFailureButRejectsBadResponses() throws Exception {
        var root = zip.getParent();
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var route = SignCatalogTest.qualifiedEvidence(zip, root, "linux-x64", "windows-x64");
        var signed = signed(keys, CLOCK, 1, List.of(route), List.of());
        PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), CLOCK);
        try (var history = new CatalogHistory(root.resolve("history"), keys.getPublic())) {
            var snapshot = history.stable(CLOCK, false, false, registry::downloadStable);
            assertEquals(Catalog.digest(Files.readAllBytes(signed)), snapshot.pin());
            stableFailure = 503;
            assertEquals(snapshot.pin(), history.stable(CLOCK, false, true, registry::downloadStable).pin());
            for (var status : List.of(403, 404)) {
                stableFailure = status;
                assertThrows(IOException.class, () -> history.stable(CLOCK, false, true, registry::downloadStable));
            }
            stableFailure = 0;
            corruptBlob = true;
            assertThrows(IOException.class, () -> history.stable(CLOCK, false, true, registry::downloadStable));
            assertEquals(snapshot.pin(), history.stable(CLOCK, true, false, registry::downloadStable).pin());
        }
    }

    @Test
    void requiresStableEvidenceAndAValidSignatureBeforeUploading() throws Exception {
        var generator = KeyPairGenerator.getInstance("Ed25519");
        var keys = generator.generateKeyPair();
        var route = SignCatalogTest.evidence(zip, zip.getParent(), "linux-x64", "linux-x64");
        var weak = signed(keys, CLOCK, 1, List.of(route), List.of());
        var failure = assertThrows(IOException.class,
                () -> PublishCatalog.promote(registry, weak, WRITER, keys.getPublic(), CLOCK));
        assertTrue(failure.getMessage().contains("Incomplete stable qualification"));
        SignCatalogTest.qualifiedEvidence(zip, zip.getParent(), "linux-x64", "linux-x64");
        var signed = signed(keys, CLOCK, 1, List.of(route), List.of());
        var other = generator.generateKeyPair().getPublic();
        assertThrows(IOException.class, () -> PublishCatalog.promote(registry, signed, WRITER, other, CLOCK));
        var expired = Clock.fixed(CLOCK.instant().plusSeconds(86400), ZoneOffset.UTC);
        assertThrows(IOException.class, () -> PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), expired));
        assertEquals(0, writes.get());
    }

    @Test
    void higherRevisionCanRecoverAfterExpiryWhileKeepingWithdrawalsAndOtherRoutes() throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var control = SignCatalogTest.qualifiedEvidence(zip, zip.getParent(), "linux-x64", "linux-x64");
        var arm = SignCatalogTest.qualifiedEvidence(zip, zip.getParent(), "linux-x64", "linux-aarch64");
        var first = signed(keys, CLOCK, 2, List.of(control, arm), List.of());
        PublishCatalog.promote(registry, first, WRITER, keys.getPublic(), CLOCK);
        var missing = signed(keys, CLOCK, 3, List.of(control), List.of());
        assertThrows(IOException.class, () -> PublishCatalog.promote(registry, missing, WRITER, keys.getPublic(), CLOCK));
        assertEquals(4, writes.get());
        var withdrawn = signed(keys, CLOCK, 3, List.of(control), List.of(arm));
        PublishCatalog.promote(registry, withdrawn, WRITER, keys.getPublic(), CLOCK);
        var later = Clock.fixed(CLOCK.instant().plusSeconds(86400), ZoneOffset.UTC);
        var rollback = signed(keys, later, 2, List.of(control), List.of(arm));
        var restored = signed(keys, later, 4, List.of(control, arm), List.of());
        for (var invalid : List.of(rollback, restored)) {
            assertThrows(IOException.class, () -> PublishCatalog.promote(registry, invalid, WRITER, keys.getPublic(), later));
        }
        assertEquals(8, writes.get());
        var recovery = signed(keys, later, 4, List.of(control), List.of(arm));
        PublishCatalog.promote(registry, recovery, WRITER, keys.getPublic(), later);
        assertEquals(Catalog.digest(Files.readAllBytes(recovery)), registry.pin("stable", WRITER));
        assertFalse(objects.containsKey("manifests/nightly"));
    }

    @Test
    void failedReadbackAndConcurrentPromotionCannotOverwriteStable() throws Exception {
        PublishCatalog.publish(registry, zip, WRITER);
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var route = SignCatalogTest.qualifiedEvidence(zip, zip.getParent(), "linux-x64", "linux-x64");
        var signed = signed(keys, CLOCK, 1, List.of(route), List.of());
        corruptBlob = true;
        assertThrows(IOException.class, () -> PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), CLOCK));
        assertFalse(objects.containsKey("manifests/stable"));
        corruptBlob = false;
        moveStableOnDownload = true;
        var failure = assertThrows(IOException.class,
                () -> PublishCatalog.promote(registry, signed, WRITER, keys.getPublic(), CLOCK));
        assertTrue(failure.getMessage().contains("changed during promotion"));
        assertArrayEquals(objects.get("manifests/nightly"), objects.get("manifests/stable"));
        assertEquals(7, writes.get());
    }

    private Path signed(KeyPair keys, Clock clock, int revision, List<String> routes, List<String> withdrawals)
            throws IOException, GeneralSecurityException {
        var root = zip.getParent();
        var policy = SignCatalogTest.policy(root, revision, clock.instant(), routes, withdrawals);
        var output = Files.createTempDirectory(root, "signed-").resolve(Catalog.NAME);
        SignCatalog.write(zip, policy, root, output, keys.getPrivate(), keys.getPublic(), clock.instant());
        return output;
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
                if (key.equals("manifests/stable") && stableFailure != 0) {
                    respond(exchange, stableFailure, null);
                    return;
                }
                if (redirect != null && key.startsWith("blobs/")) {
                    exchange.getResponseHeaders().add("Location", redirect);
                    respond(exchange, 307, null);
                    return;
                }
                var body = objects.get(key);
                if (moveStableOnDownload && key.startsWith("blobs/")) {
                    objects.put("manifests/stable", objects.get("manifests/nightly"));
                }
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
