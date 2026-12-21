package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Selects the Linux ARM64 C toolchain and Native Image overrides for an Apple Silicon host.
final class MacLinuxLink {
    private static final String SETUP = "Install Apple Command Line Tools, put ld.lld and llvm-readelf on PATH, "
            + "and set -Pgoldberry.linuxArm64Sysroot=<directory> to an ARM64 Linux sysroot with glibc, "
            + "GCC startup objects and zlib development files.";

    private MacLinuxLink() {}

    static void configure(HostChecks tools, Path jdk, Path target, Path sysroot, List<String> args)
            throws IOException, InterruptedException {
        var work = tools.work();
        if (sysroot == null) throw new IOException(SETUP);
        var compiler = Path.of(tools.run("xcrun", "--find", "clang").strip());
        options(args, work, compiler, sysroot.toRealPath());
        LinuxCross.copySources(work, "MacLinuxBuilder.java", "MacLinuxProviders.java",
                "mac-linux/DefaultFileSystemProvider.java", "mac-linux/DefaultSelectorProvider.java",
                "mac-linux/FileDispatcherImpl.java");
        var javac = jdk.resolve("bin/javac").toString();
        tools.run(javac, "-d", "builder", "UnixBuilder.java", "MacLinuxBuilder.java");
        tools.run(jdk.resolve("bin/java").toString(), "-cp", "builder", "dev.goldberry.prototype.MacLinuxBuilder",
                "patch", target.resolve("jmods").toString());
        tools.run(javac, "--patch-module", "java.base=mac-linux", "-d", "patch/java.base",
                "mac-linux/DefaultFileSystemProvider.java", "mac-linux/DefaultSelectorProvider.java",
                "mac-linux/FileDispatcherImpl.java");
        tools.run(javac, "--add-modules", "org.graalvm.nativeimage", "-d", "substitutions",
                "LinuxProviders.java", "MacLinuxProviders.java");
    }

    static void options(List<String> args, Path work, Path compiler, Path sysroot) throws IOException {
        for (var arg : args) {
            if (arg.startsWith("--native-compiler-options") || arg.startsWith("-H:CCompilerOption")
                    || arg.startsWith("-H:NativeLinkerOption")) {
                throw new IOException("The Mac to Linux adapter selects the sysroot and linker");
            }
        }
        LinuxCross.options(LinuxTarget.ARM64, args, work, compiler);
        // The Darwin driver omits the glibc subdirectory containing the target's replacement libjvm.
        args.addAll(0, List.of("-J-Dsvm.targetName=Linux",
                "--native-compiler-options=--target=aarch64-linux-gnu", "--native-compiler-options=--sysroot=" + sysroot,
                "-H:+UnlockExperimentalVMOptions",
                "-H:CLibraryPath=" + work.resolve("host/lib/svm/clibraries/linux-aarch64/glibc"),
                "-H:NativeLinkerOption=-fuse-ld=lld", "-H:NativeLinkerOption=-Wl,-z,max-page-size=65536",
                "-H:-UnlockExperimentalVMOptions",
                "-J--patch-module=org.graalvm.nativeimage.objectfile=" + work.resolve("patch/objectfile"),
                "-J--patch-module=jdk.net=" + work.resolve("patch/jdk.net"),
                "-J--patch-module=jdk.sctp=" + work.resolve("patch/jdk.sctp"),
                "--future-defaults=run-time-initialize-file-system-providers",
                "--initialize-at-run-time=dev.goldberry.prototype.linux.MacLinuxProviders,java.net.DefaultInterface,"
                        + "sun.nio.ch.SocketOptionRegistry$LazyInitialization,sun.nio.fs.LinuxNativeDispatcher,sun.nio.ch.EPoll"));
    }

    static void check(HostChecks tools, Path sysroot) throws IOException, InterruptedException {
        if (sysroot == null || !Files.isDirectory(sysroot)) {
            throw new IOException((sysroot == null ? "Missing Linux ARM64 sysroot" : "Invalid sysroot " + sysroot)
                    + ". " + SETUP);
        }
        try {
            var root = sysroot.toRealPath();
            if (root.getParent() == null) throw new IOException("The host filesystem cannot serve as a Linux sysroot");
            var compiler = tools.run("xcrun", "--find", "clang").strip();
            var builtin = Path.of(tools.run(compiler, "-print-resource-dir").strip()).resolve("include").toRealPath();
            // Reference both libraries so a linker using --as-needed cannot discard zlib.
            Files.writeString(tools.work().resolve("probe.c"), """
                    #include <stdio.h>
                    #include <zlib.h>
                    int main(void) { return puts(zlibVersion()) < 0; }
                    """);
            var headers = clang(tools, compiler, root, "-H", "-c", "probe.c", "-o", "probe.o");
            checkHeaders(root, builtin, headers);
            var trace = clang(tools, compiler, root, "-fuse-ld=lld", "-Wl,--trace,-v,-z,max-page-size=65536",
                    "probe.o", "-lz", "-o", "probe");
            checkTrace(root, trace);
            var image = tools.work().resolve("probe");
            var target = LinuxTarget.ARM64.id;
            CrossCompile.checkImage(target, image);
            checkLibraries(LinuxElf.inspect(target, image, tools.work(), "llvm-readelf"));
        } catch (IOException failure) {
            throw new IOException(failure.getMessage() + ". " + SETUP, failure);
        }
    }

    private static String clang(HostChecks tools, String compiler, Path root, String... args)
            throws IOException, InterruptedException {
        var command = new ArrayList<>(List.of(compiler, "--target=aarch64-linux-gnu", "--sysroot=" + root));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).directory(tools.work().toFile());
        clearHostPaths(process.environment());
        return tools.run(process, 30);
    }

    static void clearHostPaths(Map<String, ?> environment) {
        environment.keySet().removeAll(Set.of("SDKROOT", "MACOSX_DEPLOYMENT_TARGET", "CPATH",
                "C_INCLUDE_PATH", "LIBRARY_PATH", "COMPILER_PATH"));
    }

    /// Clang supplies builtin headers such as stddef.h. Other includes must come from the target.
    static void checkHeaders(Path root, Path builtin, String output) throws IOException {
        var stdio = false;
        var zlib = false;
        for (var line : output.lines().toList()) {
            if (!line.startsWith(".")) continue;
            var header = Path.of(line.replaceFirst("^\\.+ ", "")).toRealPath();
            if (header.startsWith(root)) {
                stdio |= header.endsWith("stdio.h");
                zlib |= header.endsWith("zlib.h");
            } else if (!header.startsWith(builtin)) {
                throw new IOException("Header outside the Linux sysroot and Clang resource directory: " + header);
            }
        }
        if (!stdio || !zlib) throw new IOException("Expected stdio.h and zlib.h from the Linux sysroot");
    }

    /// LLD can follow absolute symlinks in a copied sysroot. Inspect the resolved inputs.
    static void checkTrace(Path root, String trace) throws IOException {
        var lines = trace.lines().toList();
        if (lines.size() < 3 || !lines.get(0).startsWith("LLD ") || !lines.contains("probe.o")) {
            throw new IOException("Expected an LLVM LLD link trace for probe.o");
        }
        for (var line : lines.subList(1, lines.size())) {
            if (line.equals("probe.o")) continue;
            var input = Path.of(line);
            if (!input.isAbsolute() || !input.toRealPath().startsWith(root)) {
                throw new IOException("Link input outside the Linux sysroot: " + line);
            }
        }
    }

    static void checkLibraries(Map<String, Object> requirements) throws IOException {
        if (!(requirements.get("needed") instanceof List<?> libraries) || !libraries.contains("libz.so.1")) {
            throw new IOException("Expected the Linux ARM64 probe to require libz.so.1");
        }
    }
}
