package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class HostedTargetTasksTest {
    @ParameterizedTest
    @CsvSource({"windows-x64,false", "macos-aarch64,false", "macos-aarch64,true"})
    void rejectsRemoteSigningBeforeDispatchAndClearsOldResults(String target, boolean notarize, @TempDir Path directory)
            throws IOException {
        var project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var options = project.getExtensions().getByType(GoldberryWeaveExtension.class).getPackaging();
        if (target.equals("windows-x64")) {
            options.getWindows().getSigning().set(true);
        } else {
            options.getMacos().getSigning().set(!notarize);
            options.getMacos().getNotarization().set(notarize);
        }
        var prepare = project.getTasks().named("goldberryPreparePackageTargets", PrepareTargetBuild.class).get();
        prepare.getHost().set("linux-x64");
        prepare.getTargets().set(List.of(target));
        var results = Files.createDirectories(directory.resolve("build/goldberry/packages").resolve(target));
        Files.writeString(results.resolve("old"), "stale");
        var failure = assertThrows(GradleException.class, prepare::prepare);
        assertTrue(failure.getMessage().contains("unsigned packages only"));
        assertFalse(Files.exists(results));
    }
}
