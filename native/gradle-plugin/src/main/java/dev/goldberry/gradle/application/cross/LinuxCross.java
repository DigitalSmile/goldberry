package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Experimental glibc builder using a private host JDK and verified target data.
public final class LinuxCross {
    private static final String PREFIX = "graalvm-community-25.6.5.1+2.1/";

    private LinuxCross() {}

    /// Builds private module patches with the host JDK, verifies the application's C queries
    /// and adds the verified ABI cache to the final Native Image invocation.
    public static File configure(Path home, String targetId, Path prepared, Path work, File projectDir,
            List<String> args, Path sysroot) throws IOException {
        var profile = LinuxTarget.of(targetId);
        var host = host();
        var windows = host.equals(CrossCompile.WINDOWS);
        var clang = windows || host.equals(CrossCompile.MAC);
        if (!clang && !host.equals(profile.host())) {
            throw new IOException("No foreign Linux compiler for " + host + " to " + targetId);
        }
        var inputs = CrossBuilder.prepare(home, targetId, prepared, work, host, profile.archive);
        var archive = inputs.archive();
        var commands = new HostChecks(work);
        var jdk = work.resolve("host");
        var target = Files.createDirectory(work.resolve("target"));
        var queries = Files.createDirectory(work.resolve("queries"));
        var cache = work.resolve("cache");
        var compiler = jdk.resolve("bin/native-image");
        var platform = "linux-" + profile.arch;
        try {
            if (windows) {
                ArchiveFiles.copyTree(home.toRealPath(), jdk);
            } else {
                commands.run("cp", "-a", home.toRealPath().toString(), jdk.toString());
            }
            var extract = new ArrayList<>(List.of(windows ? "tar.exe" : "tar", "-xzf", archive.toString(),
                    "-C", target.toString(), "--strip-components=1",
                    PREFIX + "release", PREFIX + "jmods/java.base.jmod", PREFIX + "jmods/java.prefs.jmod",
                    PREFIX + "jmods/jdk.net.jmod", PREFIX + "lib/static/" + platform + "/glibc",
                    PREFIX + "lib/svm/clibraries/" + platform + "/glibc"));
            if (clang) extract.add(PREFIX + "jmods/jdk.sctp.jmod");
            if (windows) extract.add(PREFIX + "conf/security/java.security");
            commands.run(extract.toArray(String[]::new));
            inputs.tool().match(HostChecks.release(target, targetId));
            for (var folder : List.of("lib/static", "lib/svm/clibraries")) {
                var path = Path.of(folder, platform);
                if (!jdk.resolve(folder).toRealPath().startsWith(jdk.toRealPath())) {
                    throw new IOException("Expected a private builder library directory for " + folder);
                }
                Files.move(target.resolve(path), jdk.resolve(path));
            }
            copySources(work, "UnixBuilder.java");
            if (!windows) copySources(work, profile.providers);
            if (clang) {
                new ClangLinuxLink(profile, host).configure(commands, jdk, target, sysroot, args);
            } else {
                copySources(work, "LinuxBuilder.java");
                commands.run(jdk.resolve("bin/javac").toString(), "-d", "builder", "UnixBuilder.java", "LinuxBuilder.java");
                commands.run(jdk.resolve("bin/java").toString(), "-cp", "builder", "dev.goldberry.prototype.LinuxBuilder",
                        "patch", target.resolve("jmods/java.base.jmod").toString(), targetId);
                commands.run(jdk.resolve("bin/javac").toString(), "--add-modules", "org.graalvm.nativeimage",
                        "-d", "substitutions", profile.providers);
                options(profile, args, work, driver(profile.driver));
            }
            var probe = new ArrayList<>(List.of("-H:+UnlockExperimentalVMOptions",
                    "-H:+ExitAfterQueryCodeGeneration", "-H:QueryCodeDir=" + queries, "-H:-UnlockExperimentalVMOptions"));
            probe.addAll(args);
            if (!windows) probe.add(0, compiler.toString());
            var process = new ProcessBuilder(windows ? WindowsHost.driver(jdk, work.resolve("queries.args"), probe) : probe)
                    .directory(projectDir);
            prepareEnvironment(process.environment());
            process.environment().put("JAVA_HOME", jdk.toString());
            process.environment().put("GRAALVM_HOME", jdk.toString());
            if (!commands.run(process, 180).contains("Exiting image generation because of -H:+ExitAfterQueryCodeGeneration")) {
                throw new IOException("Native Image did not confirm query generation for " + targetId);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted preparing Native Image for " + targetId, interrupted);
        }
        LinuxMeasurements.verify(profile, inputs.abi(), queries, jdk, target, cache);
        args.addAll(0, List.of("-H:+UnlockExperimentalVMOptions", "-H:+UseCAPCache", "-H:CAPCacheDir=" + cache,
                "-H:-QueryIfNotInCAPCache", "-H:-UnlockExperimentalVMOptions"));
        if (windows) {
            var command = WindowsHost.driver(jdk, work.resolve("image.args"), args);
            args.clear();
            args.addAll(command.subList(1, command.size()));
            return new File(command.get(0));
        }
        return compiler.toFile();
    }

    private static String host() {
        return HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
    }

    /// Keep the same host SDK and search paths out of both the query and final link commands.
    public static void prepareEnvironment(Map<String, ?> environment) {
        var host = host();
        if (host.equals(CrossCompile.MAC) || host.equals(CrossCompile.WINDOWS)) ClangLinuxLink.clearHostPaths(environment);
    }

    static void copySources(Path work, String... names) throws IOException {
        for (var name : names) {
            try (var source = LinuxCross.class.getResourceAsStream(name)) {
                if (source == null) throw new IOException("Missing builder source " + name);
                var file = work.resolve(name);
                Files.createDirectories(file.getParent());
                Files.copy(source, file);
            }
        }
    }

    static Path driver(String name) throws IOException {
        // The single-variable lookup honors Windows' case-insensitive Path spelling.
        var searchPath = System.getenv("PATH");
        return driver(name, searchPath == null ? new String[0] : searchPath.split(File.pathSeparator));
    }

    static Path driver(String name, String[] directories) throws IOException {
        for (var directory : directories) {
            // Windows PATH entries can include quotes around a directory containing spaces.
            if (directory.length() >= 2 && directory.startsWith("\"") && directory.endsWith("\"")) {
                directory = directory.substring(1, directory.length() - 1);
            }
            try {
                var path = Path.of(directory, name);
                if (path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path)) return path;
            } catch (InvalidPathException ignored) {
                // An unrelated malformed entry must not mask a usable compiler later on PATH.
            }
        }
        throw new IOException("Put " + name + " with its target sysroot on PATH");
    }

    static void options(LinuxTarget profile, List<String> args, Path work, Path driver) throws IOException {
        CrossBuilder.options(args);
        var cp = args.indexOf("-cp");
        args.set(cp + 1, args.get(cp + 1) + File.pathSeparator + work.resolve("substitutions"));
        var linker = profile == LinuxTarget.ARM64 ? "aarch64.linux" : "x64.sysv";
        args.addAll(0, List.of("--target=linux-" + profile.arch, "-J-Dsvm.targetArch=" + profile.arch, "-march=compatibility",
                "--native-compiler-path=" + driver,
                "-J--add-exports=java.base/jdk.internal.foreign.abi." + linker + "=org.graalvm.nativeimage.foreign",
                "-J--patch-module=org.graalvm.nativeimage.foreign=" + work.resolve("patch/foreign"),
                "-J--patch-module=java.base=" + work.resolve("patch/java.base"),
                "-H:+UnlockExperimentalVMOptions", "-H:PageSize=65536", "-H:-UnlockExperimentalVMOptions"));
    }
}
