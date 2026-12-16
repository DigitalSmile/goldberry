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
import org.gradle.api.BuildCancelledException;
import org.gradle.api.GradleException;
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
    void namesAMissingToolWithoutInventingAnExitOrLeakingArguments() throws IOException {
        var progress = new BuildProgress(root, "windows-x64", ":nativePackageMsi",
                Logging.getLogger(getClass()), BuildProgress.Step.MSI);
        var failure = assertThrows(IOException.class, () -> InstallerTools.report(simulatedProcesses(), progress,
                tools -> tools.run("/opt/missing/wix", KEY)));
        assertTrue(failure.getMessage().contains("Cannot run wix"));
        var text = Files.readString(progress.logFile());
        var events = Files.readString(progress.logFile().resolveSibling("events.jsonl"));
        for (var log : List.of(text, events)) {
            assertTrue(log.contains("Cannot run wix") && log.contains("PATH"));
            assertFalse(log.contains("/opt/missing") || log.contains(KEY) || log.contains("exitCode"));
        }
    }

    @Test
    void reportsTheFinishedArtifactOnceWhenTheInstallerScopeCloses() throws IOException {
        var progress = new BuildProgress(root, "linux-x64", ":nativePackageDeb",
                Logging.getLogger(getClass()), BuildProgress.Step.PACKAGE);
        var file = Files.writeString(root.resolve("counter.deb"), "deb");
        InstallerTools.report(simulatedProcesses(), progress, tools -> tools.artifact(file));
        var events = Files.readString(progress.logFile().resolveSibling("events.jsonl"));
        assertEquals(1, events.lines().filter(line -> line.contains("\"status\":\"success\"")).count());
        assertTrue(events.contains("\"artifactBytes\":3"));
        assertFalse(events.contains("\"status\":\"failed\""));
    }

    @Test
    void cancellationStopsSigningAndItsParentOnce() throws IOException {
        for (var tool : List.of("interrupted", "terminated")) {
            var progress = new BuildProgress(root, "windows-x64", ":nativePackageMsi",
                    Logging.getLogger(getClass()), BuildProgress.Step.MSI);
            assertThrows(BuildCancelledException.class, () -> InstallerTools.report(simulatedProcesses(), progress,
                    tools -> tools.step(BuildProgress.Step.SIGN_MSI, child -> child.run(tool))));
            var events = Files.readString(progress.logFile().resolveSibling("events.jsonl"));
            assertEquals(2, events.lines().filter(line -> line.contains("\"status\":\"cancelled\"")).count());
            assertFalse(events.contains("\"status\":\"failed\"") || events.contains(KEY));
            assertEquals(tool.equals("terminated") ? List.of("native-sign-msi terminated 143") : List.of(),
                    toolExits(progress));
        }
    }

    @Test
    void reportsWindowsPayloadOnceBeforeTheInstaller() throws IOException {
        var metadata = new PackageMetadata("App", "org.example.app", "1.2.0", "Example", "windows-x64", "app.exe", null);
        var installer = new WindowsInstaller(metadata, true, KEY, "https://example.invalid/timestamp");
        var distribution = Files.createDirectory(root.resolve("distribution"));
        Files.writeString(distribution.resolve("app.exe"), "app");
        Files.writeString(distribution.resolve("lib.dll"), "dll");
        try (var progress = new BuildProgress(root, metadata.target(), ":nativePackageMsi",
                Logging.getLogger(getClass()), BuildProgress.Step.MSI)) {
            var tools = new InstallerTools(simulatedProcesses(), progress);
            installer.build(distribution, root.resolve("app.msi"), root, tools);
            progress.success();
            assertEquals(List.of("native-sign-windows started", "native-sign-windows success",
                    "native-sign-msi started", "native-sign-msi success"), children(progress, "native-package-msi"));
            assertEquals(List.of("native-sign-windows signtool 0", "native-sign-windows signtool 0",
                    "native-sign-windows powershell.exe 0", "native-sign-windows signtool 0",
                    "native-sign-windows signtool 0", "native-sign-windows powershell.exe 0",
                    "native-package-msi wix 0", "native-sign-msi signtool 0", "native-sign-msi signtool 0",
                    "native-sign-msi powershell.exe 0"), toolExits(progress));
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
            var tools = new InstallerTools(simulatedProcesses(), progress);
            var failure = assertThrows(IOException.class,
                    () -> installer.build(distribution, root.resolve("app.dmg"), root, tools));
            assertTrue(failure.getMessage().contains("spctl"), failure::getMessage);
            assertEquals(List.of("native-sign-app started", "native-sign-app success", "native-sign-dmg started",
                    "native-sign-dmg success", "native-notarize started", "native-notarize failed"),
                    children(progress, "native-package-dmg"));
            assertEquals(List.of("native-sign-app codesign 0", "native-sign-app codesign 0",
                    "native-sign-app codesign 0", "native-package-dmg hdiutil 0",
                    "native-sign-dmg codesign 0", "native-sign-dmg codesign 0",
                    "native-notarize xcrun 0", "native-notarize xcrun 0", "native-notarize xcrun 0",
                    "native-notarize spctl 1"), toolExits(progress));
        }
    }

    @Test
    void reportsDetachWhenTheMountedImageHasNoApplication() throws IOException {
        var metadata = new PackageMetadata("App", "org.example.app", "1.2.0", "Example", "macos-aarch64", "app", null);
        var installer = new MacInstaller(metadata, false, null, false, null, null, null);
        var distribution = Files.createDirectory(root.resolve("distribution"));
        assertTrue(Files.writeString(distribution.resolve("app"), "app").toFile().setExecutable(true));
        var image = Files.writeString(root.resolve("app.dmg"), "dmg");
        try (var progress = new BuildProgress(root, metadata.target(), ":nativeVerify",
                Logging.getLogger(getClass()), BuildProgress.Step.VERIFY)) {
            var tools = new InstallerTools(simulatedProcesses(), progress);
            assertThrows(IOException.class, () -> installer.verify(distribution, image, root, tools));
            assertEquals(List.of("native-verify hdiutil 0", "native-verify hdiutil 0", "native-verify hdiutil 0"),
                    toolExits(progress));
        }
    }

    private static List<String> children(BuildProgress progress, String parent) throws IOException {
        var events = Files.readAllLines(progress.logFile().resolveSibling("events.jsonl"));
        var output = events + Files.readString(progress.logFile());
        assertFalse(output.contains(PROFILE));
        assertFalse(output.contains(KEY));
        assertFalse(output.contains("https://example.invalid/timestamp"));
        assertFalse(output.contains("GB_SIGNER"));
        assertFalse(output.contains("Accepted"));
        var children = new ArrayList<String>();
        for (var line : events) {
            var event = (Map<?, ?>) new JsonSlurper().parseText(line);
            if (parent.equals(event.get("parentId")) && !"progress".equals(event.get("status"))) {
                children.add(event.get("stepId") + " " + event.get("status"));
            }
        }
        return children;
    }

    static List<String> toolExits(BuildProgress progress) throws IOException {
        var exits = new ArrayList<String>();
        for (var line : Files.readAllLines(progress.logFile().resolveSibling("events.jsonl"))) {
            var event = (Map<?, ?>) new JsonSlurper().parseText(line);
            if (event.containsKey("tool")) {
                assertEquals("progress", event.get("status"));
                exits.add(event.get("stepId") + " " + event.get("tool") + " " + event.get("exitCode"));
            }
        }
        return exits;
    }

    public abstract static class Services {
        @Inject
        public abstract ExecOperations getProcesses();
    }

    private ExecOperations simulatedProcesses() {
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        var processes = project.getObjects().newInstance(Services.class).getProcesses();
        return new ExecOperations() {
            @Override
            public ExecResult exec(Action<? super ExecSpec> configure) {
                return processes.exec(spec -> {
                    configure.execute(spec);
                    switch (spec.getExecutable()) {
                        case "/opt/missing/wix" -> throw new GradleException("Cannot run with " + KEY);
                        case "interrupted" -> throw new GradleException(KEY, new InterruptedException());
                        case "terminated" -> spec.commandLine("/bin/sh", "-c", "exit 143");
                        case "/usr/sbin/spctl" -> spec.commandLine("/usr/bin/false");
                        default -> spec.commandLine("/usr/bin/printf", "%s", "{\"status\":\"Accepted\"}");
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
