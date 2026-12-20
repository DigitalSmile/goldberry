package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Experimental glibc builder between x64 and ARM64 Linux. Only the host's tools are executed.
public final class LinuxCross {
    private static final String PREFIX = "graalvm-community-25.6.5.1+2.1/";

    private LinuxCross() {}

    /// Builds private module patches with the host JDK, verifies the application's C queries
    /// and adds the verified ABI cache to the final Native Image invocation.
    public static File configure(Path home, String targetId, Path prepared, Path work, File projectDir,
            List<String> args) throws IOException {
        var profile = LinuxTarget.of(targetId);
        var tool = Toolchain.parse(targetId, Files.readAllBytes(prepared.resolve("manifest.json")));
        tool.match(HostChecks.release(home, profile.host()));
        var inputs = Toolchain.json(Files.readAllBytes(prepared.resolve("inputs.json")));
        if (!profile.host().equals(inputs.get("host")) || !targetId.equals(inputs.get("target"))) {
            throw new IOException("Expected prepared inputs for " + profile.host() + " to " + targetId);
        }
        var archive = Path.of(Toolchain.field(inputs, "jdk"));
        var abi = prepared.resolve("abi.zip");
        if (!profile.archive.equals(tool.sha256()) || !tool.tag().equals("graal-25.6.5.1")) {
            throw new IOException("Linux cross-compilation requires GraalVM CE 25.6.5.1 (25i6) and its matching target archive");
        }
        if (!profile.archive.equals(ArchiveFiles.sha256(archive)) || !tool.abiSha256().equals(ArchiveFiles.sha256(abi))) {
            throw new IOException(targetId + " inputs changed after preparation");
        }
        resetWorkspace(home, work);
        var commands = new HostChecks(Files.createDirectories(work));
        var jdk = work.resolve("host");
        var target = Files.createDirectory(work.resolve("target"));
        var queries = Files.createDirectory(work.resolve("queries"));
        var cache = work.resolve("cache");
        var compiler = jdk.resolve("bin/native-image");
        var driver = driver(profile.driver);
        var platform = "linux-" + profile.arch;
        try {
            commands.run("cp", "-a", home.toRealPath().toString(), jdk.toString());
            commands.run("tar", "-xzf", archive.toString(), "-C", target.toString(), "--strip-components=1",
                    PREFIX + "release", PREFIX + "jmods/java.base.jmod", PREFIX + "jmods/java.prefs.jmod",
                    PREFIX + "jmods/jdk.net.jmod", PREFIX + "lib/static/" + platform + "/glibc",
                    PREFIX + "lib/svm/clibraries/" + platform + "/glibc");
            tool.match(HostChecks.release(target, targetId));
            for (var folder : List.of("lib/static", "lib/svm/clibraries")) {
                var path = Path.of(folder, platform);
                if (!jdk.resolve(folder).toRealPath().startsWith(jdk.toRealPath())) {
                    throw new IOException("Expected a private builder library directory for " + folder);
                }
                Files.move(target.resolve(path), jdk.resolve(path));
            }
            for (var name : List.of("UnixBuilder.java", "LinuxBuilder.java", profile.providers)) {
                try (var source = LinuxCross.class.getResourceAsStream(name)) {
                    if (source == null) throw new IOException("Missing builder source " + name);
                    Files.copy(source, work.resolve(name));
                }
            }
            commands.run(jdk.resolve("bin/javac").toString(), "-d", "builder", "UnixBuilder.java", "LinuxBuilder.java");
            commands.run(jdk.resolve("bin/java").toString(), "-cp", "builder", "dev.goldberry.prototype.LinuxBuilder",
                    "patch", target.resolve("jmods/java.base.jmod").toString(), targetId);
            commands.run(jdk.resolve("bin/javac").toString(), "--add-modules", "org.graalvm.nativeimage",
                    "-d", "substitutions", profile.providers);
            options(profile, args, work, driver);
            var probe = new ArrayList<>(List.of(compiler.toString(), "-H:+UnlockExperimentalVMOptions",
                    "-H:+ExitAfterQueryCodeGeneration", "-H:QueryCodeDir=" + queries, "-H:-UnlockExperimentalVMOptions"));
            probe.addAll(args);
            var process = new ProcessBuilder(probe).directory(projectDir);
            process.environment().put("JAVA_HOME", jdk.toString());
            process.environment().put("GRAALVM_HOME", jdk.toString());
            if (!commands.run(process, 180).contains("Exiting image generation because of -H:+ExitAfterQueryCodeGeneration")) {
                throw new IOException("Native Image did not confirm query generation for " + targetId);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted preparing Native Image for " + targetId, interrupted);
        }
        LinuxMeasurements.verify(profile, abi, queries, jdk, target, cache);
        args.addAll(0, List.of("-H:+UnlockExperimentalVMOptions", "-H:+UseCAPCache", "-H:CAPCacheDir=" + cache,
                "-H:-QueryIfNotInCAPCache", "-H:-UnlockExperimentalVMOptions"));
        return compiler.toFile();
    }

    static void resetWorkspace(Path home, Path work) throws IOException {
        var realHome = home.toRealPath();
        var scratch = work.getParent().toRealPath().resolve(work.getFileName());
        if (Files.isSymbolicLink(work) || scratch.startsWith(realHome) || realHome.startsWith(scratch)) {
            throw new IOException("The private build directory and installed host JDK must be separate");
        }
        ArchiveFiles.removeOutput(work);
    }

    private static Path driver(String name) throws IOException {
        for (var dir : System.getenv("PATH").split(File.pathSeparator)) {
            var path = Path.of(dir, name);
            if (path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path)) return path;
        }
        throw new IOException("Put " + name + " with its target sysroot on PATH");
    }

    static void options(LinuxTarget profile, List<String> args, Path work, Path driver) throws IOException {
        var cp = args.indexOf("-cp");
        if (cp < 0 || cp + 1 >= args.size() || args.get(cp + 1).isBlank()) {
            throw new IOException("Linux cross-compilation needs embedded target classifiers");
        }
        for (var arg : args) {
            if (arg.startsWith("--target") || arg.startsWith("-march") || arg.startsWith("-J-Dsvm.")
                    || arg.startsWith("-J--patch-module") || arg.startsWith("--native-compiler-path")
                    || arg.startsWith("-H:CCompilerPath") || arg.startsWith("-H:PageSize")
                    || arg.startsWith("-H:CLibraryPath") || arg.startsWith("@")
                    || arg.startsWith("-H:") && arg.contains("CAPCache")) {
                throw new IOException("The Linux adapter selects the compiler, CPU, JDK patches and ABI cache");
            }
        }
        args.set(cp + 1, args.get(cp + 1) + File.pathSeparator + work.resolve("substitutions"));
        args.addAll(0, List.of("--target=linux-" + profile.arch, "-J-Dsvm.targetArch=" + profile.arch, "-march=compatibility",
                "--native-compiler-path=" + driver,
                "-J--patch-module=org.graalvm.nativeimage.foreign=" + work.resolve("patch/foreign"),
                "-J--patch-module=java.base=" + work.resolve("patch/java.base"),
                "--exclude-config", ".*goldberry-natives-.*[.]jar", ".*native-image[.]properties",
                "--initialize-at-run-time=dev.goldberry.natives",
                "-H:+UnlockExperimentalVMOptions", "-H:PageSize=65536", "-H:-UnlockExperimentalVMOptions"));
    }
}
