package dev.goldberry.gradle.application.hosted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import groovy.json.JsonSlurper;
import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class HostedTargetTasksTest {
    @Test
    void reportsSkippedSmokeWhenCollectingALocalExecutable(@TempDir Path directory) throws Exception {
        var project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var collection = project.getTasks().named("goldberryBuildTargets", BuildTargets.class).get();
        collection.getTargets().set(List.of("linux-x64"));
        collection.getHost().set("linux-x64");
        collection.getLocalExecutable().set(Files.writeString(directory.resolve("counter"), "binary").toFile());
        var revision = directory.resolve("revision");
        new GitRevision(null, false).write(revision);
        collection.getRevisionFile().set(revision.toFile());

        collection.collect();

        try (var builds = Files.list(directory.resolve("build/goldberry/logs"))) {
            var events = Files.readAllLines(builds.findFirst().orElseThrow().resolve("linux-x64/events.jsonl"));
            var smoke = events.stream().map(line -> (Map<?, ?>) new JsonSlurper().parseText(line))
                    .filter(event -> "native-smoke".equals(event.get("stepId")))
                    .filter(event -> "collect-native-artifacts".equals(event.get("parentId")))
                    .map(event -> event.get("status")).toList();
            assertEquals(List.of("started", "skipped"), smoke);
        }
    }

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
