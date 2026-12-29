package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class NativeBuildReportTest {
    @Test
    void reportsOnlyTheHostForNativeCompileAndAllSelectedTargetsForCollection() {
        var project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("application");
        project.getPluginManager().apply("dev.goldberry.application");
        var selected = List.of("linux-x64", "linux-aarch64", "windows-x64", "macos-aarch64");
        project.getExtensions().getByType(GoldberryWeaveExtension.class).getCompiler().getTargets().set(selected);
        var report = project.getTasks().named("nativeCompile", ReportingTask.class).get().getBuildReport().get();
        assertEquals(selected, report.taskStep("goldberryBuildTargets").targets());
        assertEquals(List.of(report.getParameters().getHost().get()), report.taskStep("nativeCompile").targets());
    }
}
