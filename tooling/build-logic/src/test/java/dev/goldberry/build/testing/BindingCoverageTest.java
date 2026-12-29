package dev.goldberry.build.testing;

import dev.goldberry.build.publish.PublishedModule;
import dev.goldberry.build.publish.PublishedModules;
import org.jacoco.core.data.ExecutionDataWriter;
import org.jacoco.core.instr.Instrumenter;
import org.jacoco.core.runtime.LoggerRuntime;
import org.jacoco.core.runtime.RuntimeData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BindingCoverageTest {
    @Test
    void coversPublishedJavaLibrariesPluginAndShowcase() {
        var expected = new HashSet<String>();
        PublishedModules.libraries().stream().map(PublishedModule::projectPath).forEach(expected::add);
        expected.remove(":native:libgoldberry");
        expected.add(":native:gradle-plugin");
        expected.add(":example");
        assertEquals(expected, Set.copyOf(BindingCoverage.PROJECTS));
        assertEquals(expected.size(), BindingCoverage.PROJECTS.size());
    }

    @Test
    void reportsBothExclusiveLinesOnceAcrossDifferentClassIds(@TempDir Path root) throws Exception {
        run(root, "reflective", true, 1);
        run(root, "woven", false, 2);
        var output = root.resolve("reports");
        BindingCoverage.write(List.of(root.toFile()), List.of("reflective", "woven"), output.toFile());

        var xml = Files.readString(output.resolve("testCodeCoverageReport.xml"));
        var covered = Pattern.compile("<line nr=\"([0-9]+)\" mi=\"0\" ci=\"[1-9]")
                .matcher(xml).results().map(match -> match.group(1)).toList();
        assertEquals(List.of("4", "5", "7"), covered, xml);
        var decision = xml.substring(xml.indexOf("<method name=\"both\""));
        assertTrue(decision.substring(0, decision.indexOf("</method>"))
                .contains("type=\"COMPLEXITY\" missed=\"3\" covered=\"0\""), xml);
        assertTrue(Files.exists(output.resolve("html/index.html")));
    }

    @Test
    void rejectsAnInterruptedSecondRun(@TempDir Path root) throws Exception {
        run(root, "reflective", true, 1);
        var data = root.resolve("build/jacoco");
        var snapshot = Files.createDirectory(data.resolve("woven"));
        Files.createFile(data.resolve("test-woven.exec"));
        var roots = List.of(root.toFile());
        var modes = List.of("reflective", "woven");
        var output = root.resolve("report").toFile();
        var empty = assertThrows(IOException.class, () -> BindingCoverage.write(roots, modes, output));
        assertTrue(empty.getMessage().contains("test-woven.exec"), empty.getMessage());
        run(root, "woven", false, 2);
        Files.delete(snapshot.resolve("Model.class"));
        var missing = assertThrows(IOException.class, () -> BindingCoverage.write(roots, modes, output));
        assertTrue(missing.getMessage().contains(snapshot.toString()), missing.getMessage());
    }

    private static void run(Path root, String mode, boolean first, int value) throws Exception {
        var source = Files.createDirectories(root.resolve("src/main/java")).resolve("Model.java");
        Files.writeString(source, """
                public class Model {
                    private Model() {}
                    public static int read(boolean first) {
                        if (first) {
                            return 10;
                        }
                        return %d;
                    }
                    public static boolean both(boolean a, boolean b) { return a && b; }
                }
                """.formatted(value));
        var data = root.resolve("build/jacoco");
        var classes = Files.createDirectories(data.resolve(mode));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", classes.toString(), source.toString()));

        var runtime = new LoggerRuntime();
        var probes = new RuntimeData();
        runtime.startup(probes);
        try (var out = Files.newOutputStream(data.resolve("test-" + mode + ".exec"))) {
            var bytes = new Instrumenter(runtime).instrument(Files.readAllBytes(classes.resolve("Model.class")), "Model");
            var model = new ClassLoader() {
                Class<?> load() {
                    return defineClass("Model", bytes, 0, bytes.length);
                }
            }.load();
            assertEquals(first ? 10 : value, model.getMethod("read", boolean.class).invoke(null, first));
            var writer = new ExecutionDataWriter(out);
            probes.collect(writer, writer, false);
        } finally {
            runtime.shutdown();
        }
    }
}
