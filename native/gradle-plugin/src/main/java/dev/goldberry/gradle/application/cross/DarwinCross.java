package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import groovy.json.JsonOutput;
import org.gradle.api.logging.Logging;

/// Builds and audits an Apple Silicon object, then links and verifies its ad hoc signature on the host.
final class DarwinCross {
    private DarwinCross() {}

    static void build(Path home, Path archive, Path abi, Path work, File projectDir, List<String> args,
            Path output) throws IOException, InterruptedException {
        stage(work);
        var commands = new HostChecks(work);
        var log = Logging.getLogger(DarwinCross.class);
        var driver = List.of(File.separatorChar == '\\' ? "python.exe" : "python3",
                "-I", "-B", "-S", "darwin/gradle_build.py", archive.toString());
        // Both the Python and Native Image command lines can exceed Windows' process limit.
        // Transport the module path and application options as data, without shell expansion.
        writeArguments(work, home.toRealPath(), abi, projectDir, args);
        try {
            log.lifecycle("Compiling macOS ARM64 object. Native Image log at {}", work.resolve("image.log"));
            try {
                commands.run(new ProcessBuilder(driver).directory(work.toFile()), 3600);
            } finally {
                Files.deleteIfExists(work.resolve("application.json"));
            }
            log.lifecycle("Linking macOS ARM64 executable and checking the ad hoc signature");
            var link = new ArrayList<>(driver);
            link.add("--link");
            commands.run(new ProcessBuilder(link).directory(work.toFile()), 300);
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". See output.log, queries.log and image.log in " + work, failure);
        }
        Files.move(work.resolve("linked/application"), output);
    }

    static void writeArguments(Path work, Path home, Path abi, File projectDir, List<String> args) throws IOException {
        Files.writeString(work.resolve("application.json"), JsonOutput.toJson(
                List.of(home.toString(), abi.toString(), projectDir.getAbsolutePath(), args)), StandardOpenOption.CREATE_NEW);
    }

    static void stage(Path work) throws IOException {
        Files.createDirectory(work.resolve("cross"));
        Files.createDirectories(work.resolve("darwin/host"));
        for (var name : List.of("UnixBuilder.java", "WindowsHostBuilder.java", "WindowsHostBuilderTest.java",
                "WindowsHostProviders.java", "UnixFeature.java", "darwin/gradle_build.py", "darwin/cross.py",
                "darwin/compatibility.py", "darwin/linux_link.py", "darwin/linked.py", "darwin/macho.py",
                "darwin/image_drift.py", "darwin/target-files.txt", "darwin/DarwinBuilder.java",
                "darwin/DarwinProviders.java", "darwin/DarwinRuntimeAudit.java", "darwin/DarwinProviderAudit.java",
                "darwin/host/DefaultFileSystemProvider.java", "darwin/host/DefaultSelectorProvider.java",
                "darwin/host/FileDispatcherImpl.java")) {
            try (var source = DarwinCross.class.getResourceAsStream(name)) {
                if (source == null) throw new IOException("Missing macOS builder resource " + name);
                Files.copy(source, work.resolve(name.startsWith("darwin/") ? name : "cross/" + name));
            }
        }
    }
}
