package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Compiles only the selected bridges against the image builder's own GraalVM SDK.
final class StaticLink {
    private static final String LINK = "-H:NativeLinkerOption=";
    private static final String BRIDGE = """
            package dev.goldberry.link;

            import java.util.function.LongUnaryOperator;
            import org.graalvm.nativeimage.c.function.CFunction;

            public final class %s implements LongUnaryOperator {
                @CFunction("goldberry_find_%s")
                private static native long address(long name);

                @Override
                public long applyAsLong(long name) {
                    return address(name);
                }
            }
            """;

    private StaticLink() {}

    static void configure(List<String> args, String target, Path libraries, Path work, Path javac,
            ExecOperations processes) throws IOException {
        ArchiveFiles.removeOutput(work);
        var classes = Files.createDirectories(work.resolve("classes"));
        var compile = new ArrayList<>(List.of("--add-modules", "org.graalvm.nativeimage", "-proc:none",
                "-classpath", classes.toString(), "-d", classes.toString()));
        args.addAll(List.of("-cp", classes.toString(), "-Dgoldberry.staticLibraries=" + libraries,
                "--initialize-at-build-time=dev.goldberry.link", "-H:+UnlockExperimentalVMOptions"));
        for (var module : List.of("core", "media", "vector", "html")) {
            var directory = libraries.resolve(module);
            if (!module.equals("core") && !Files.isDirectory(directory)) {
                continue;
            }
            var archive = directory.resolve(switch (module) {
                case "core" -> "libgoldberry.a";
                case "html" -> "libgoldberry_litehtml.a";
                default -> "libgoldberry-" + module + ".a";
            });
            if (!Files.isRegularFile(archive)) {
                throw new GradleException("Missing static Goldberry archive " + archive);
            }
            var name = module.toUpperCase(Locale.ROOT);
            compile.add(Files.writeString(work.resolve(name + ".java"), BRIDGE.formatted(name, module)).toString());
            args.add(LINK + archive);
        }
        addSystemLibraries(args, target);
        args.add("-H:-UnlockExperimentalVMOptions");
        processes.exec(process -> {
            process.executable(javac.toFile());
            process.args(compile);
        });
    }

    static void addSystemLibraries(List<String> args, String target) {
        switch (target) {
            case "linux-x64", "linux-aarch64" ->
                args.addAll(List.of(LINK + "-lstdc++", LINK + "-lm", LINK + "-lpthread", LINK + "-ldl", LINK + "-lrt"));
            case "macos-aarch64" -> {
                args.addAll(List.of(LINK + "-lc++", LINK + "-liconv", LINK + "-lobjc"));
                for (var framework : List.of("CoreMedia", "CoreVideo", "Cocoa", "UniformTypeIdentifiers", "IOKit",
                        "ForceFeedback", "Carbon", "CoreAudio", "AudioToolbox", "AVFoundation", "CoreGraphics",
                        "Foundation", "GameController", "Metal", "QuartzCore", "CoreHaptics")) {
                    args.add(LINK + "-framework");
                    args.add(LINK + framework);
                }
            }
            default -> throw new GradleException("No static Goldberry linker settings for " + target);
        }
    }
}
