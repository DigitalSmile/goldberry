package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.guest.library.StageNativeLibraries;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

@EnabledOnOs(OS.LINUX)
@Timeout(value = 1, unit = TimeUnit.MINUTES)
class GuestPackageTest {
    @TempDir
    Path root;

    private Project application() {
        var app = ProjectBuilder.builder().withName("hello").withProjectDir(root.toFile()).build();
        app.getPluginManager().apply("application");
        app.getPluginManager().apply("dev.goldberry.application");
        assertFalse(app.getTasks().getNames().contains(GuestPackage.TASK));
        return app;
    }

    private GuestPackage register(Project app, boolean nativeImage, List<String> args) {
        GuestPackage.register(app, nativeImage, app.provider(() -> args),
                app.provider(() -> nativeImage ? "hello" : "bin/hello"));
        var task = app.getTasks().named(GuestPackage.TASK, GuestPackage.class).get();
        var dependencies = task.getTaskDependencies().getDependencies(task).stream().map(Task::getName).toList();
        assertTrue(dependencies.containsAll(List.of("test", nativeImage ? "nativeDistribution" : "installDist")));
        task.getDistribution().fileValue(root.resolve("install").toFile());
        task.getResult().fileValue(root.resolve("goldberry-guest-result").toFile());
        task.getTestReports().fileValue(root.resolve("test-results").toFile());
        return task;
    }

    @Test
    void checksTheMovedJvmLauncherAndCollectsOnlyXmlReports() throws IOException {
        var task = register(application(), false, List.of("--smoke", "two words"));
        var launcher = Files.createDirectories(root.resolve("install/bin")).resolve("hello");
        assertTrue(Files.writeString(launcher, """
                #!/bin/sh
                set -eu
                test "$1" = --smoke
                test "$2" = "two words"
                test -f "$(dirname "$0")/../lib/app.jar"
                case "$0" in */distribution/bin/hello) exit 0 ;; *) exit 1 ;; esac
                """).toFile().setExecutable(true));
        Files.createFile(Files.createDirectory(root.resolve("install/lib")).resolve("app.jar"));
        var tests = Files.createDirectory(root.resolve("test-results"));
        Files.writeString(tests.resolve("TEST-Hello.xml"), "<testsuite/>");
        Files.createDirectory(tests.resolve("binary"));
        task.assemble();
        var result = root.resolve("goldberry-guest-result");
        assertTrue(Files.isExecutable(result.resolve("distribution/bin/hello")));
        assertEquals("<testsuite/>", Files.readString(result.resolve("reports/junit/TEST-Hello.xml")));
        assertFalse(Files.exists(result.resolve("reports/junit/binary")));
        assertEquals("executable=bin/hello\njunitXmlReports=1\nsmoke=passed\n",
                Files.readString(result.resolve("reports/build.txt")));
        assertFalse(Files.exists(result.resolve("report.txt")));
    }

    @Test
    @EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")
    void movesDeclaredLibrariesWithTheJvmLauncherAndKeepsSpacesInOneArgument() throws IOException, InterruptedException {
        var app = application();
        var files = Files.createDirectory(root.resolve("inputs"));
        Files.writeString(files.resolve("libcounter.so"), "entry");
        Files.writeString(files.resolve("libsupport.so"), "support");
        app.getExtensions().getByType(GoldberryWeaveExtension.class).getNativeLibraries().runtime("counter", library ->
                library.getVariants().linuxX64(variant -> {
                    variant.from("inputs");
                    variant.getEntryFile().set("libcounter.so");
                }));
        var task = register(app, false, List.of());
        var stage = app.getTasks().named("goldberryStageNativeLibraries", StageNativeLibraries.class).get();
        assertTrue(task.getTaskDependencies().getDependencies(task).contains(stage));
        stage.stage();
        var bin = Files.createDirectories(root.resolve("install/bin"));
        var original = bin.resolve("hello");
        assertTrue(Files.writeString(original, "#!/bin/sh\nexit 1\n").toFile().setExecutable(true));
        assertThrows(IOException.class, task::assemble);
        var script = """
                #!/bin/sh
                APP_HOME=$(cd -P "$(dirname "$0")/.." && pwd)
                JAVACMD=$APP_HOME/bin/java
                exec "$JAVACMD" "$@"
                """;
        Files.writeString(original, script);
        var java = Files.writeString(bin.resolve("java"), "#!/bin/sh\nprintf '%s\\n' \"$@\"\n");
        assertTrue(java.toFile().setExecutable(true));
        task.assemble();
        assertEquals(script, Files.readString(original));
        var moved = Files.move(root.resolve("goldberry-guest-result/distribution"), root.resolve("Ada's $ demo"));
        var libraries = moved.resolve("goldberry-native-libraries");
        assertEquals("entry", Files.readString(libraries.resolve("libcounter.so")));
        assertEquals("support", Files.readString(libraries.resolve("libsupport.so")));
        assertTrue(Files.readString(libraries.resolve("goldberry-native-libraries.tsv"))
                .contains("counter\tlibcounter.so\tlibsupport.so\n"));
        var process = new ProcessBuilder(moved.resolve("bin/hello").toString(), "--smoke", "two words")
                .directory(root.toFile()).start();
        assertEquals(0, process.waitFor());
        try (var output = process.inputReader()) {
            assertEquals(List.of("-Dgoldberry.native.root=" + libraries, "--smoke", "two words"), output.lines().toList());
        }
    }

    @Test
    void stagesNativeWithoutLaunchingOrClaimingTestsWhenNeitherWasRequested() throws IOException {
        var app = application();
        var task = register(app, true, List.of());
        var args = app.getExtensions().getByType(GoldberryWeaveExtension.class).getNativeImageArgs().get();
        assertTrue(args.containsAll(List.of("-Ob", "-march=compatibility", "--parallelism=2", "-J-Xmx3g")));
        var launcher = Files.createDirectory(root.resolve("install")).resolve("hello");
        assertTrue(Files.writeString(launcher, "#!/bin/sh\nexit 1\n").toFile().setExecutable(true));
        task.assemble();
        assertEquals("executable=hello\njunitXmlReports=0\nsmoke=skipped\n",
                Files.readString(root.resolve("goldberry-guest-result/reports/build.txt")));
    }

    @Test
    void keepsCompilerOptionsAndPublishesNothingAfterFailedSmoke() throws IOException {
        var app = application();
        var args = app.getExtensions().getByType(GoldberryWeaveExtension.class).getNativeImageArgs();
        args.set(List.of("-O2"));
        var task = register(app, true, List.of("--smoke"));
        assertEquals(List.of("-O2"), args.get());
        var launcher = Files.createDirectory(root.resolve("install")).resolve("hello");
        assertThrows(IOException.class, task::assemble);
        assertTrue(Files.writeString(launcher, "#!/bin/sh\nexit 5\n").toFile().setExecutable(true));
        assertThrows(GradleException.class, task::assemble);
        assertFalse(Files.exists(root.resolve("goldberry-guest-result")));
    }

    @Test
    void rejectsSecretsAndEscapingLaunchersBeforeStartingTheApplication() {
        var task = register(application(), false, List.of("--token=private"));
        var error = assertThrows(GradleException.class, task::assemble);
        assertFalse(error.getMessage().contains("private"));
        task.getSmokeArgs().set(List.of("--smoke"));
        task.getExecutable().set("../other");
        assertThrows(IOException.class, task::assemble);
        assertFalse(Files.exists(root.resolve("goldberry-guest-result")));
    }
}
