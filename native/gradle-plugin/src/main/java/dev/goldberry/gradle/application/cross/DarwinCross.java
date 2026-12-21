package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.logging.Logging;

/// Builds and audits an Apple Silicon object before linking and verifying its ad hoc signature on Linux.
final class DarwinCross {
    private DarwinCross() {}

    static void build(Path home, Path archive, Path abi, Path work, File projectDir, List<String> args,
            Path output) throws IOException, InterruptedException {
        stage(work);
        var commands = new HostChecks(work);
        var log = Logging.getLogger(DarwinCross.class);
        var driver = List.of("python3", "-I", "-B", "-S", "darwin/gradle_build.py", archive.toString());
        var compiler = new ArrayList<>(driver);
        compiler.addAll(List.of(home.toRealPath().toString(), abi.toString(), projectDir.getAbsolutePath()));
        compiler.addAll(args);
        try {
            log.lifecycle("Compiling macOS ARM64 object. Native Image log at {}", work.resolve("image.log"));
            commands.run(new ProcessBuilder(compiler).directory(work.toFile()), 3600);
            log.lifecycle("Linking macOS ARM64 executable and checking the ad hoc signature");
            commands.run(new ProcessBuilder(driver).directory(work.toFile()), 300);
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". See output.log, queries.log and image.log in " + work, failure);
        }
        Files.move(work.resolve("linked/application"), output);
    }

    static void stage(Path work) throws IOException {
        Files.createDirectory(work.resolve("cross"));
        Files.createDirectories(work.resolve("darwin/host"));
        for (var name : List.of("UnixBuilder.java", "darwin/gradle_build.py", "darwin/cross.py",
                "darwin/compatibility.py", "darwin/linux_link.py", "darwin/linked.py", "darwin/macho.py",
                "darwin/image_drift.py", "darwin/target-files.txt", "darwin/DarwinBuilder.java",
                "darwin/DarwinProviders.java", "darwin/DarwinRuntimeAudit.java", "darwin/DarwinProviderAudit.java",
                "darwin/host/DefaultFileSystemProvider.java", "darwin/host/DefaultSelectorProvider.java",
                "darwin/host/FileDispatcherImpl.java")) {
            try (var source = DarwinCross.class.getResourceAsStream(name)) {
                if (source == null) throw new IOException("Missing macOS builder resource " + name);
                Files.copy(source, work.resolve(name.equals("UnixBuilder.java") ? "cross/" + name : name));
            }
        }
    }
}
