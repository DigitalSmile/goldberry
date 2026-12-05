package dev.goldberry.gpu.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.gpu.ShaderFormat;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuShaderFormat;

/// The committed shader bytecode is the bytecode of the committed sources, and
/// every shader the code names is there in the three formats. Needs no device
/// and no DXC: it reads files. Read more: [Shaders](https://goldberry.dev/docs/components/gpu.html#shaders).
@DisplayName("the shipped shaders")
class ShaderManifestTest {

    /// Gradle runs tests in the project directory.
    private static final Path SOURCES = Path.of("src/main/shaders");

    /// Where `:optional:gpu:compileShaders` writes the tests' own shaders, which do not
    /// ship ([dev.goldberry.gpu] tests draw a mesh with them).
    private static final Path TEST_SOURCES = Path.of("src/test/shaders");

    private static final String TEST_DIRECTORY = "/dev/goldberry/gpu/testshaders/";

    private static Properties manifest(String directory) throws IOException {
        var properties = new Properties();
        try (var in = ShaderLibrary.class.getResourceAsStream(directory + "shaders.properties")) {
            assertTrue(
                    in != null,
                    directory + "shaders.properties is missing: run ./gradlew :optional:gpu:compileShaders");
            properties.load(in);
        }
        return properties;
    }

    @Test
    @DisplayName("were compiled from the sources as they are now")
    void compiledFromTheseSources() throws IOException, NoSuchAlgorithmException {
        assertCompiledFrom(SOURCES, manifest(ShaderLibrary.DIRECTORY));
    }

    @Test
    @DisplayName("and the tests' own were compiled from theirs")
    void testShadersCompiledFromTheirSources() throws IOException, NoSuchAlgorithmException {
        assertCompiledFrom(TEST_SOURCES, manifest(TEST_DIRECTORY));
    }

    private static void assertCompiledFrom(Path directory, Properties manifest)
            throws IOException, NoSuchAlgorithmException {
        var sources = new TreeSet<String>();
        try (var files = Files.list(directory)) {
            // A shader is recorded by its name, an include by its file name.
            for (var source : files.filter(
                            f -> f.toString().endsWith(".hlsl") || f.toString().endsWith(".hlsli"))
                    .toList()) {
                var file = source.getFileName().toString();
                var name = file.endsWith(".hlsl") ? file.substring(0, file.length() - ".hlsl".length()) : file;
                sources.add(name);
                var digest = HexFormat.of()
                        .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source)));
                assertEquals(
                        manifest.getProperty(name + ".sha256"),
                        digest,
                        file + " changed since the shaders were compiled: run ./gradlew :optional:gpu:compileShaders");
            }
        }
        var recorded = manifest.stringPropertyNames().stream()
                .filter(key -> key.endsWith(".sha256"))
                .map(key -> key.replace(".sha256", ""))
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(sources, recorded, "a shader was compiled with no source, or a source never compiled");
        assertTrue(manifest.getProperty("tools", "").contains("spirv-cross"), "the tools are recorded");
    }

    @Test
    @DisplayName("are named in BuiltInShader or BuiltInComputeShader, each of them, and nothing else is")
    void everySourceHasAnEntry() throws IOException {
        var graphics = Arrays.stream(BuiltInShader.values())
                .map(BuiltInShader::fileName)
                .collect(Collectors.toCollection(TreeSet::new));
        var compute = Arrays.stream(BuiltInComputeShader.values())
                .map(BuiltInComputeShader::fileName)
                .collect(Collectors.toCollection(TreeSet::new));
        try (var files = Files.list(SOURCES)) {
            var sources = files.map(f -> f.getFileName().toString())
                    .filter(name -> name.endsWith(".hlsl"))
                    .map(name -> name.replace(".hlsl", ""))
                    .collect(Collectors.toCollection(TreeSet::new));
            assertEquals(
                    sources.stream().filter(name -> !name.endsWith(".comp")).collect(Collectors.toSet()), graphics);
            assertEquals(sources.stream().filter(name -> name.endsWith(".comp")).collect(Collectors.toSet()), compute);
        }
    }

    @ParameterizedTest
    @EnumSource(BuiltInComputeShader.class)
    @DisplayName("load the compute shaders in each format the toolkit ships, with the entry point each names")
    void computeLoadsInEveryFormat(BuiltInComputeShader shader) {
        var code = shader.code();
        assertEquals(Set.of(ShaderFormat.SPIRV, ShaderFormat.DXIL, ShaderFormat.MSL), code.formats());
        assertEquals("main0", code.bytecode().get(ShaderFormat.MSL).entryPoint());
        assertEquals("main", code.bytecode().get(ShaderFormat.SPIRV).entryPoint());
        assertEquals(shader.threadsX(), code.threadsX());
        assertEquals(shader.threadsY(), code.threadsY());
    }

    @ParameterizedTest
    @EnumSource(BuiltInShader.class)
    @DisplayName("load in each format the toolkit ships, with its declared counts and entry point")
    void loadsInEveryFormat(BuiltInShader shader) {
        for (var format : ShaderLibrary.PREFERENCE) {
            var code = ShaderLibrary.code(shader, format);
            assertTrue(code.size() > 0);
            assertEquals(shader.stage(), code.stage());
            assertEquals(shader.samplers(), code.samplers());
            assertEquals(shader.uniformBuffers(), code.uniformBuffers());
            assertEquals(format == SdlGpuShaderFormat.MSL ? "main0" : "main", code.entryPoint());
        }
        var msl = new String(
                ShaderLibrary.code(shader, SdlGpuShaderFormat.MSL).code(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(msl.contains(" main0("), "SPIRV-Cross names the entry point main0");
    }

    @Test
    @DisplayName("choose the format a device takes, and none it does not")
    void choosesAFormat() {
        assertEquals(Optional.of(SdlGpuShaderFormat.MSL), ShaderLibrary.formatFor(EnumSet.of(SdlGpuShaderFormat.MSL)));
        assertEquals(
                Optional.of(SdlGpuShaderFormat.SPIRV), ShaderLibrary.formatFor(EnumSet.of(SdlGpuShaderFormat.SPIRV)));
        assertEquals(
                Optional.of(SdlGpuShaderFormat.DXIL),
                ShaderLibrary.formatFor(EnumSet.of(SdlGpuShaderFormat.DXBC, SdlGpuShaderFormat.DXIL)));
        assertEquals(Optional.empty(), ShaderLibrary.formatFor(EnumSet.of(SdlGpuShaderFormat.METALLIB)));
        assertThrows(IllegalArgumentException.class, () -> ShaderLibrary.extension(SdlGpuShaderFormat.DXBC));
    }
}
