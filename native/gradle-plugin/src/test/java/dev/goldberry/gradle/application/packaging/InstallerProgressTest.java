package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import groovy.json.JsonSlurper;
import org.gradle.api.Action;
import org.gradle.api.logging.Logging;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;
import org.gradle.process.ExecSpec;
import org.gradle.process.JavaExecSpec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.progress.BuildProgress;

@EnabledOnOs({OS.LINUX, OS.MAC})
class InstallerProgressTest {
    private static final String KEY = "a".repeat(40);
    private static final String PROFILE = "private-test-profile";

    @TempDir
    Path root;

    @Test
    void reportsWindowsPayloadOnceBeforeTheInstaller() throws IOException {
        var metadata = new PackageMetadata("App", "org.example.app", "1.2.0", "Example", "windows-x64", "app.exe", null);
        var installer = new WindowsInstaller(metadata, true, KEY, "https://example.invalid/timestamp");
        var distribution = Files.createDirectory(root.resolve("distribution"));
        Files.writeString(distribution.resolve("app.exe"), "app");
        Files.writeString(distribution.resolve("lib.dll"), "dll");
        try (var progress = new BuildProgress(root, metadata.target(), ":nativePackageMsi",
                Logging.getLogger(getClass()), BuildProgress.Step.MSI)) {
            installer.build(distribution, root.resolve("app.msi"), root, tools(), progress);
            progress.success();
            assertEquals(List.of("native-sign-windows started", "native-sign-windows success",
                    "native-sign-msi started", "native-sign-msi success"), children(progress, "native-package-msi"));
        }
    }

    @Test
    void notarizationOnlySucceedsAfterGatekeeperAcceptsTheSignedDmg() throws IOException {
        var metadata = new PackageMetadata("App", "org.example.app", "1.2.0", "Example", "macos-aarch64", "app", null);
        var installer = new MacInstaller(metadata, true, KEY, true, PROFILE, null, null);
        var distribution = Files.createDirectory(root.resolve("distribution"));
        assertTrue(Files.writeString(distribution.resolve("app"), "app").toFile().setExecutable(true));
        Files.writeString(Files.createDirectories(distribution.resolve("goldberry-libs/core")).resolve("lib.dylib"), "lib");
        try (var progress = new BuildProgress(root, metadata.target(), ":nativePackageDmg",
                Logging.getLogger(getClass()), BuildProgress.Step.DMG)) {
            var failure = assertThrows(IOException.class,
                    () -> installer.build(distribution, root.resolve("app.dmg"), root, tools(), progress));
            assertTrue(failure.getMessage().contains("spctl"), failure::getMessage);
            assertEquals(List.of("native-sign-app started", "native-sign-app success", "native-sign-dmg started",
                    "native-sign-dmg success", "native-notarize started", "native-notarize failed"),
                    children(progress, "native-package-dmg"));
        }
    }

    private static List<String> children(BuildProgress progress, String parent) throws IOException {
        var events = Files.readAllLines(progress.logFile().resolveSibling("events.jsonl"));
        var output = events + Files.readString(progress.logFile());
        assertFalse(output.contains(PROFILE));
        assertFalse(output.contains(KEY));
        var children = new ArrayList<String>();
        for (var line : events) {
            var event = (Map<?, ?>) new JsonSlurper().parseText(line);
            if (parent.equals(event.get("parentId"))) {
                children.add(event.get("stepId") + " " + event.get("status"));
            }
        }
        return children;
    }

    public abstract static class Services {
        @Inject
        public abstract ExecOperations getProcesses();
    }

    private ExecOperations tools() {
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        var processes = project.getObjects().newInstance(Services.class).getProcesses();
        return new ExecOperations() {
            @Override
            public ExecResult exec(Action<? super ExecSpec> configure) {
                return processes.exec(spec -> {
                    configure.execute(spec);
                    if ("/usr/sbin/spctl".equals(spec.getExecutable())) {
                        spec.commandLine("/usr/bin/false");
                    } else {
                        spec.commandLine("/usr/bin/printf", "%s", "{\"status\":\"Accepted\"}");
                    }
                });
            }

            @Override
            public ExecResult javaexec(Action<? super JavaExecSpec> configure) {
                throw new AssertionError();
            }
        };
    }
}
