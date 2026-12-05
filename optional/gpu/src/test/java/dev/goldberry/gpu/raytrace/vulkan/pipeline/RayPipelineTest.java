package dev.goldberry.gpu.raytrace.vulkan.pipeline;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.gpu.raytrace.tier.RayConstants;

@DisplayName("The Vulkan ray tracing pipeline")
class RayPipelineTest {

    @Nested
    @DisplayName("the shader binding table")
    class Table {

        @Test
        @DisplayName("lays out NVIDIA's 32-byte handles on 64-byte regions")
        void nvidia() {
            var table = ShaderBindingTable.of(32, 32, 64, 2, 1);
            assertEquals(new ShaderBindingTable.Region(0, 64, 64, 1), table.raygen());
            assertEquals(new ShaderBindingTable.Region(64, 32, 64, 2), table.miss());
            assertEquals(new ShaderBindingTable.Region(128, 32, 64, 1), table.hit());
            assertEquals(192, table.size());
            assertArrayEquals(new long[] {0, 64, 96, 128}, table.groupOffsets());
        }

        @Test
        @DisplayName("rounds a handle up to its alignment, and each region up to the base")
        void rounding() {
            var table = ShaderBindingTable.of(20, 16, 64, 3, 2);
            assertEquals(32, table.miss().stride());
            assertEquals(64, table.raygen().stride(), "the ray-generation record's stride is the region's");
            assertEquals(128, table.miss().size(), "3 × 32 = 96, rounded up to 128");
            assertEquals(64 + 128, table.hit().offset());
            for (var offset : table.groupOffsets()) {
                assertEquals(0, offset % 16, "every handle on its alignment: " + offset);
            }
            for (var region : List.of(table.raygen(), table.miss(), table.hit())) {
                assertEquals(0, region.offset() % 64, "every region on the base: " + region);
            }
        }

        @Test
        @DisplayName("refuses sizes and counts that are not positive, and records past the end")
        void refuses() {
            assertThrows(IllegalArgumentException.class, () -> ShaderBindingTable.of(0, 32, 64, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> ShaderBindingTable.of(32, 32, 64, 0, 1));
            var table = ShaderBindingTable.of(32, 32, 64, 2, 1);
            assertThrows(IndexOutOfBoundsException.class, () -> table.miss().record(2));
        }
    }

    @Nested
    @DisplayName("the shader library")
    class Library {

        @Test
        @DisplayName("is SPIR-V with the four entry points the pipeline names")
        void entryPoints() {
            var code = RayShaders.trace();
            var text = new String(code, StandardCharsets.ISO_8859_1);
            for (var entry :
                    List.of(RayShaders.RAYGEN, RayShaders.MISS, RayShaders.SHADOW_MISS, RayShaders.CLOSEST_HIT)) {
                assertTrue(text.contains(entry + "\0"), entry + " is an entry point of trace.spv");
            }
            assertThrows(IllegalStateException.class, () -> RayShaders.load("missing.spv"));
        }

        @Test
        @DisplayName("was compiled from trace.lib.hlsl as it is now")
        void fresh() throws IOException, NoSuchAlgorithmException {
            var manifest = new Properties();
            try (var in = RayShaders.class.getResourceAsStream(RayShaders.DIRECTORY + "shaders.properties")) {
                assertTrue(in != null, "shaders.properties is missing: run ./gradlew :optional:gpu:compileRayShaders");
                manifest.load(in);
            }
            var sources = Path.of("src/main/raytrace");
            try (var files = Files.list(sources)) {
                var libraries =
                        files.filter(f -> f.toString().endsWith(".lib.hlsl")).toList();
                assertEquals(1, libraries.size(), "one library: " + libraries);
                for (var source : libraries) {
                    var name = source.getFileName().toString().replace(".lib.hlsl", "");
                    var digest = HexFormat.of()
                            .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source)));
                    assertEquals(
                            manifest.getProperty(name + ".sha256"),
                            digest,
                            source.getFileName()
                                    + " changed since it was compiled: run ./gradlew :optional:gpu:compileRayShaders");
                }
            }
            assertTrue(manifest.getProperty("tools", "").contains("dxcompiler"), "the compiler is recorded");
        }

        @Test
        @DisplayName("writes its hits in the layout the API reads, 24 bytes a pixel")
        void recordLayout() throws IOException {
            var source = Files.readString(Path.of("src/main/raytrace/trace.lib.hlsl"));
            var record = source.substring(
                    source.indexOf("struct HitRecord"), source.indexOf("};", source.indexOf("struct HitRecord")));
            var fields = record.lines()
                    .filter(line -> line.trim().matches("(uint|float) \\w+;.*"))
                    .toList();
            assertEquals(6, fields.size(), "six 32-bit fields: " + fields);
            assertEquals(dev.goldberry.gpu.raytrace.Hits.RECORD_BYTES, fields.size() * 4);
            var constants = source.substring(
                    source.indexOf("struct Constants"), source.indexOf("};", source.indexOf("struct Constants")));
            var float4s = constants
                    .lines()
                    .filter(line -> line.trim().startsWith("float4 "))
                    .count();
            var scalars = constants
                    .lines()
                    .filter(line -> line.trim().matches("(uint|float) \\w+;.*"))
                    .count();
            assertEquals(RayConstants.SIZE, float4s * 16 + scalars * 4);
        }
    }
}
