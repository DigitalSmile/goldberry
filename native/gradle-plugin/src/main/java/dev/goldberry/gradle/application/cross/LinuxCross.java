package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.goldberry.gradle.application.HostTarget;

/// Experimental glibc builder using a private host JDK and verified target data.
public final class LinuxCross {
    private static final String PREFIX = "graalvm-community-25.6.5.1+2.1/";

    private LinuxCross() {}

    /// Builds private module patches with the host JDK, verifies the application's C queries
    /// and adds the verified ABI cache to the final Native Image invocation.
    public static File configure(Path home, String targetId, Path prepared, Path work, File projectDir,
            List<String> args, Path sysroot) throws IOException {
        var profile = LinuxTarget.of(targetId);
        var mac = macHost();
        if (mac && profile != LinuxTarget.ARM64) throw new IOException("Expected a Linux ARM64 target on Apple Silicon");
        var inputs = CrossBuilder.prepare(home, targetId, prepared, work, mac ? CrossCompile.MAC : profile.host(), profile.archive);
        var archive = inputs.archive();
        var commands = new HostChecks(work);
        var jdk = work.resolve("host");
        var target = Files.createDirectory(work.resolve("target"));
        var queries = Files.createDirectory(work.resolve("queries"));
        var cache = work.resolve("cache");
        var compiler = jdk.resolve("bin/native-image");
        var platform = "linux-" + profile.arch;
        try {
            commands.run("cp", "-a", home.toRealPath().toString(), jdk.toString());
            var extract = new ArrayList<>(List.of("tar", "-xzf", archive.toString(), "-C", target.toString(), "--strip-components=1",
                    PREFIX + "release", PREFIX + "jmods/java.base.jmod", PREFIX + "jmods/java.prefs.jmod",
                    PREFIX + "jmods/jdk.net.jmod", PREFIX + "lib/static/" + platform + "/glibc",
                    PREFIX + "lib/svm/clibraries/" + platform + "/glibc"));
            if (mac) extract.add(PREFIX + "jmods/jdk.sctp.jmod");
            commands.run(extract.toArray(String[]::new));
            inputs.tool().match(HostChecks.release(target, targetId));
            for (var folder : List.of("lib/static", "lib/svm/clibraries")) {
                var path = Path.of(folder, platform);
                if (!jdk.resolve(folder).toRealPath().startsWith(jdk.toRealPath())) {
                    throw new IOException("Expected a private builder library directory for " + folder);
                }
                Files.move(target.resolve(path), jdk.resolve(path));
            }
            copySources(work, "UnixBuilder.java", profile.providers);
            if (mac) {
                MacLinuxLink.configure(commands, jdk, target, sysroot, args);
            } else {
                copySources(work, "LinuxBuilder.java");
                commands.run(jdk.resolve("bin/javac").toString(), "-d", "builder", "UnixBuilder.java", "LinuxBuilder.java");
                commands.run(jdk.resolve("bin/java").toString(), "-cp", "builder", "dev.goldberry.prototype.LinuxBuilder",
                        "patch", target.resolve("jmods/java.base.jmod").toString(), targetId);
                commands.run(jdk.resolve("bin/javac").toString(), "--add-modules", "org.graalvm.nativeimage",
                        "-d", "substitutions", profile.providers);
                options(profile, args, work, driver(profile.driver));
            }
            var probe = new ArrayList<>(List.of(compiler.toString(), "-H:+UnlockExperimentalVMOptions",
                    "-H:+ExitAfterQueryCodeGeneration", "-H:QueryCodeDir=" + queries, "-H:-UnlockExperimentalVMOptions"));
            probe.addAll(args);
            var process = new ProcessBuilder(probe).directory(projectDir);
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
        return compiler.toFile();
    }

    private static boolean macHost() {
        return CrossCompile.MAC.equals(HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch")));
    }

    /// Keep the same host SDK and search paths out of both the query and final link commands.
    public static void prepareEnvironment(Map<String, ?> environment) {
        if (macHost()) MacLinuxLink.clearHostPaths(environment);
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

    private static Path driver(String name) throws IOException {
        for (var dir : System.getenv("PATH").split(File.pathSeparator)) {
            var path = Path.of(dir, name);
            if (path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path)) return path;
        }
        throw new IOException("Put " + name + " with its target sysroot on PATH");
    }

    static void options(LinuxTarget profile, List<String> args, Path work, Path driver) throws IOException {
        CrossBuilder.options(args);
        var cp = args.indexOf("-cp");
        args.set(cp + 1, args.get(cp + 1) + File.pathSeparator + work.resolve("substitutions"));
        args.addAll(0, List.of("--target=linux-" + profile.arch, "-J-Dsvm.targetArch=" + profile.arch, "-march=compatibility",
                "--native-compiler-path=" + driver,
                "-J--patch-module=org.graalvm.nativeimage.foreign=" + work.resolve("patch/foreign"),
                "-J--patch-module=java.base=" + work.resolve("patch/java.base"),
                "-H:+UnlockExperimentalVMOptions", "-H:PageSize=65536", "-H:-UnlockExperimentalVMOptions"));
    }
}
