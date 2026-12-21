package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;

import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.progress.BuildProgress.Step;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class NativeBuildReportTest {
    @Test
    void mapsGradleCompletionEventsToOneCrossTargetAndIgnoresAggregateTasks() {
        var project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var selected = List.of("linux-x64", "linux-aarch64", "windows-x64", "macos-aarch64");
        project.getExtensions().getByType(GoldberryWeaveExtension.class).getTargets().set(selected);
        var report = project.getTasks().named("nativeCompile", ReportingTask.class).get().getBuildReport().get();
        var steps = Map.of("goldberryCrossResourceMetadata", Step.METADATA,
                "goldberryCrossNativeImage", Step.COMPILE, "goldberryCrossCompile", Step.DISTRIBUTE);
        steps.forEach((prefix, step) -> {
            assertNull(report.taskStep(prefix));
            for (var target : HostTarget.values()) {
                var name = project.getTasks().named(prefix + target.taskSuffix()).getName();
                var operation = report.taskStep(name);
                assertEquals(step, operation.step());
                assertEquals(List.of(target.classifier()), operation.targets());
            }
        });
        assertEquals(selected, report.taskStep("goldberryBuildTargets").targets());
        assertEquals(List.of(report.getParameters().getHost().get()), report.taskStep("nativeCompile").targets());
    }
}
