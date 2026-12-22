package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Binds reviewed route checks and two destination comparisons to the exact candidate.
/// The supplemental reports select the routes. Smoke reports alone never confer approval.
record QualifyCatalog(Catalog catalog, String pin, String revision, Path reports) {
    public static void main(String[] args) throws IOException {
        var paths = SignCatalog.path("GOLDBERRY_CATALOG_REPORTS");
        var output = SignCatalog.path("GOLDBERRY_CATALOG_EVIDENCE");
        var pin = System.getenv("GOLDBERRY_CATALOG_SHA256");
        var revision = System.getenv("GOLDBERRY_CATALOG_SOURCE_REVISION");
        write(Path.of(args[0]).resolve(Catalog.NAME), pin, revision, paths, output);
    }

    /// Validate the entire batch before exposing any reports to a separate offline signer.
    static void write(Path candidate, String pin, String revision, Path reports, Path output) throws IOException {
        if (revision == null || !revision.matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
            throw new IOException("Set GOLDBERRY_CATALOG_SOURCE_REVISION to the full tested Git revision.");
        }
        if (!Toolchain.pin(pin).equals(ArchiveFiles.sha256(candidate))) {
            throw new IOException("Candidate digest differs from GOLDBERRY_CATALOG_SHA256.");
        }
        var catalog = Catalog.read(candidate);
        if (catalog.schema() != 2) throw new IOException("Qualification requires a schema 2 candidate.");
        var producer = new QualifyCatalog(catalog, pin, revision, reports);
        var batch = new TreeMap<String, byte[]>();
        int remaining = Catalog.LIMIT;
        try (var files = Files.newDirectoryStream(reports.resolve("supplemental"), "*.json")) {
            for (var file : files) {
                var name = file.getFileName().toString();
                var id = name.substring(0, name.length() - ".json".length());
                SignedCatalog.checkId(id);
                var evidence = producer.qualify(id, SignCatalog.read(file, remaining));
                remaining -= evidence.length;
                if (remaining < 0) throw new IOException("Qualification reports exceed the catalog size limit.");
                batch.put(name, evidence);
            }
        }
        if (batch.isEmpty()) throw new IOException("No supplemental route reports to qualify.");
        // Never merge with stale reports from another run, including after a failed disk write.
        var staging = Files.createTempDirectory(output.toAbsolutePath().getParent(), ".qualification-");
        try {
            for (var entry : batch.entrySet()) {
                Files.write(staging.resolve(entry.getKey()), entry.getValue(), StandardOpenOption.CREATE_NEW);
            }
            Files.move(staging, output);
        } finally {
            if (Files.exists(staging)) {
                for (var name : batch.keySet()) Files.deleteIfExists(staging.resolve(name));
                Files.delete(staging);
            }
        }
        System.out.println("Qualified " + batch.size() + " routes for offline review in " + output);
    }

    private byte[] qualify(String id, byte[] supplemental) throws IOException {
        var review = Toolchain.json(supplemental);
        var host = Toolchain.field(review, "host");
        var target = Toolchain.field(review, "target");
        var tag = Toolchain.field(review, "tag");
        if (!id.equals(host + "--" + target + "--" + tag) || host.equals(target)
                || !revision.equals(review.get("sourceRevision")) || !pin.equals(review.get("catalogSha256"))
                || !Qualification.passed(supplemental)) {
            throw new IOException("Incomplete or mismatched supplemental qualification for " + id);
        }
        var minimum = os(review, "minimumOs", target);
        var current = os(review, "currentOs", target);
        if (minimum.equals(current)) throw new IOException("Expected distinct minimum and current OS runs for " + id);
        var hostDigest = Catalog.digest(Catalog.require(catalog.payload(), Catalog.manifest(host, tag)));
        var targetBytes = Catalog.require(catalog.payload(), Catalog.manifest(target, tag));
        var tool = Toolchain.parse(target, targetBytes);
        var targetDigest = Catalog.digest(targetBytes);
        var counter = check("counter", host, tool, targetDigest, review);
        var showcase = check("showcase", host, tool, targetDigest, review);
        if (counter.executable().equals(showcase.executable())) {
            throw new IOException("Counter and Showcase must be distinct executables for " + id);
        }
        var result = new TreeMap<String, Object>();
        result.put("host", host);
        result.put("target", target);
        result.put("tag", tag);
        result.put("sourceRevision", revision);
        result.put("catalogSha256", pin);
        result.put("hostManifestSha256", hostDigest);
        result.put("targetManifestSha256", targetDigest);
        result.put("hostOs", counter.hostOs());
        result.put("targetOs", counter.targetOs());
        result.put("minimumOs", minimum);
        result.put("currentOs", current);
        result.put("adapter", SignedCatalog.ADAPTER);
        result.put("link", "local");
        result.put("executableSha256", counter.executable());
        result.put("showcaseSha256", showcase.executable());
        result.put("counterReportSha256", review.get("counterReportSha256"));
        result.put("showcaseReportSha256", review.get("showcaseReportSha256"));
        result.put("supplementalReportSha256", Catalog.digest(supplemental));
        result.put("tests", Qualification.TESTS);
        result.put("result", "passed");
        return Manifests.json(result);
    }

    private record Comparison(String hostOs, String targetOs, String executable) {}

    private static String os(Map<?, ?> data, String field, String platform) throws IOException {
        var os = Toolchain.field(data, field);
        var system = platform.substring(0, platform.indexOf('-'));
        if (!os.toLowerCase(Locale.ROOT).startsWith(system + "-") || os.chars().noneMatch(Character::isDigit)) {
            throw new IOException("Expected " + field + " with a version for " + platform);
        }
        return os;
    }

    private Comparison check(String app, String host, Toolchain tool, String manifest, Map<?, ?> review)
            throws IOException {
        var file = reports.resolve(app).resolve(host + "-to-" + tool.target() + ".json");
        var bytes = SignCatalog.read(file, Catalog.LIMIT);
        var report = Toolchain.json(bytes);
        if (!Catalog.digest(bytes).equals(review.get(app + "ReportSha256"))
                || !app.equals(report.get("application")) || !"passed".equals(report.get("result"))
                || !host.equals(report.get("host")) || !tool.target().equals(report.get("target"))
                || !revision.equals(report.get("sourceRevision")) || !(report.get("build") instanceof Map<?, ?> build)
                || !host.equals(build.get("host")) || !tool.target().equals(build.get("target"))
                || !tool.tag().equals(build.get("release")) || !pin.equals(build.get("catalogSha256"))
                || !manifest.equals(build.get("manifestSha256")) || !tool.abiSha256().equals(build.get("abiSha256"))
                || !(app + (tool.target().startsWith("windows-") ? ".exe" : "")).equals(build.get("executable"))
                || !"linked".equals(build.get("status")) || !"local".equals(build.get("link"))
                || !SignedCatalog.ADAPTER.equals(build.get("adapter"))) {
            throw new IOException("Mismatched destination comparison " + file);
        }
        var presentation = Toolchain.field(report, "presentation");
        var marker = switch (app + "/" + presentation) {
            case "counter/offscreen" -> "Goldberry E2E passed: " + tool.target();
            case "showcase/cpu", "showcase/gpu" ->
                    "Goldberry Showcase passed: " + tool.target() + " " + presentation;
            default -> throw new IOException("Unexpected presentation in " + file);
        };
        for (var field : List.of("controlOutput", "output")) {
            if (Toolchain.field(report, field).lines().noneMatch(marker::equals)) {
                throw new IOException("Missing " + field + " success marker in " + file);
            }
        }
        Toolchain.pin(Toolchain.field(report, "controlSha256"));
        Toolchain.pin(Toolchain.field(report, "inputsSha256"));
        return new Comparison(os(report, "hostOs", host), os(report, "targetOs", tool.target()),
                Toolchain.pin(Toolchain.field(build, "executableSha256")));
    }
}
