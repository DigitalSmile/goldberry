package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.HostTarget;

class CatalogTest {
    private static final String STANDARD = "jdk-25.0.2";
    private static final String INNOVATION = "graal-25.6.5.1";

    @TempDir Path root;

    @Test
    void pinnedSchemaOneStillSuppliesTheOriginalManifest() throws IOException {
        var files = entries("candidate");
        var catalog = Catalog.read(write(1, files));
        var selected = catalog.select("linux-x64", host("25.6.5.1", "25.0.5.1"));
        assertArrayEquals(files.get("manifests/windows-x64/candidate.json"), catalog.manifest(selected.get("windows-x64")));
        assertThrows(IOException.class, () -> Catalog.read(write(2, files)));
    }

    @Test
    void selectsTheInstalledReleaseAndRejectsUnknownOrMismatchedHosts() throws IOException {
        var files = entries(STANDARD, INNOVATION);
        var catalog = Catalog.read(write(2, files));
        var host = host("25.0.2", "25.0.2");
        var standard = catalog.select("linux-x64", host);
        var innovation = catalog.select("linux-x64", host("25.6.5.1", "25.0.5.1"));
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            assertArrayEquals(files.get(Catalog.manifest(target, STANDARD)), catalog.manifest(standard.get(target)));
            assertArrayEquals(files.get(Catalog.manifest(target, INNOVATION)), catalog.manifest(innovation.get(target)));
        }
        var error = assertThrows(IOException.class, () -> catalog.select("linux-x64", host("25.1.3", "25.0.3")));
        assertTrue(error.getMessage().contains("25.1.3"));
        assertTrue(error.getMessage().contains("25.0.2"));
        host.setProperty("SOURCE", ".:git:123+ compiler:changed substratevm:789");
        assertThrows(IOException.class, () -> catalog.select("linux-x64", host));
    }

    @Test
    void abiContentMustMatchItsManifestEvenWhenTheIndexMatchesTheFile() throws IOException {
        var files = entries(STANDARD);
        files.replaceAll((name, data) -> name.startsWith("abi/") ? new byte[]{4} : data);
        assertThrows(IOException.class, () -> Catalog.read(write(2, files)));
    }

    @Test
    void everyReleaseRequiresFourMatchingTargetsEvenWhenAnotherSetIsComplete() throws IOException {
        var files = entries(STANDARD, INNOVATION);
        var path = Catalog.manifest("linux-aarch64", STANDARD);
        var missing = files.remove(path);
        assertThrows(IOException.class, () -> Catalog.read(write(2, files)));
        files.put(path, files.get(Catalog.manifest("linux-aarch64", INNOVATION)));
        assertThrows(IOException.class, () -> Catalog.read(write(2, files)));
        files.remove(path);
        files.put(Catalog.manifest("linux-aarch64", "../" + STANDARD), missing);
        assertThrows(IOException.class, () -> Catalog.read(write(2, files)));
    }

    private static Properties host(String graal, String java) {
        var release = new Properties();
        release.setProperty("GRAALVM_VERSION", graal);
        release.setProperty("JAVA_VERSION", java);
        release.setProperty("SOURCE", ".:git:123+ compiler:456 substratevm:789");
        return release;
    }

    private static Map<String, byte[]> entries(String... tags) {
        var files = new HashMap<String, byte[]>();
        var abi = new byte[]{1, 2, 3};
        files.put("abi/" + Catalog.digest(abi) + ".zip", abi);
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            for (var tag : tags) {
                var text = ToolchainsTest.manifest(target);
                if (tag.equals(STANDARD)) {
                    text = text.replace(INNOVATION, STANDARD).replace("25.6.5.1", "25.0.2")
                            .replace("25i6-", "").replace("25.0.5.1", "25.0.2");
                }
                files.put(Catalog.manifest(target, tag), text.getBytes(StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    private Path write(int schema, Map<String, byte[]> files) throws IOException {
        var zip = root.resolve(Catalog.NAME);
        var hashes = new HashMap<String, String>();
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (var entry : files.entrySet()) {
                hashes.put(entry.getKey(), Catalog.digest(entry.getValue()));
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
            }
            out.putNextEntry(new ZipEntry("catalog.json"));
            var index = Map.of("schema", schema, "status", "candidate", "members", hashes);
            out.write(JsonOutput.toJson(index).getBytes(StandardCharsets.UTF_8));
        }
        return zip;
    }
}
