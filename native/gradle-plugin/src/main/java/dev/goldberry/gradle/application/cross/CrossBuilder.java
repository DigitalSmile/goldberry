package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.nativeimage.NativeCompile;

/// Rechecks the target archive and ABI before preparing a private CE 25i6 builder on the host.
public record CrossBuilder(Toolchain tool, Path archive, Path abi) {

    /// Compiles and links an application that needs a separate platform linker.
    public static void link(NativeCompile task, List<String> args, Path output) throws IOException, InterruptedException {
        var home = task.getGraalvmHome().get().getAsFile().toPath();
        var target = task.getTarget().get();
        var prepared = task.getCrossAbi().get().getAsFile().toPath().getParent();
        var work = task.getTemporaryDir().toPath().resolve(target);
        var project = task.getWorkingDirectory().get().getAsFile();
        var pin = switch (target) {
            case CrossCompile.WINDOWS -> "1f534c46337f838880553c47f973a3d769b4058036288afcec930e2abddf06a1";
            case CrossCompile.MAC -> "19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0";
            default -> throw new IOException("No local linker for " + target);
        };
        options(args);
        // A target archive can be shared. Its approval still belongs to one host and target.
        var host = HostTarget.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        CrossCompile.selectTargets(host, List.of(target));
        var inputs = prepare(home, target, prepared, work, host, pin);
        if (target.equals(CrossCompile.WINDOWS)) {
            WindowsCross.build(home, inputs.archive(), inputs.abi(), work, project, args, output,
                    task.getWindowsCrt().get().getAsFile().toPath(), task.getWindowsSdk().get().getAsFile().toPath());
        } else {
            DarwinCross.build(home, inputs.archive(), inputs.abi(), work, project, args, output);
        }
    }

    static CrossBuilder prepare(Path home, String targetId, Path prepared, Path work, String host, String pin)
            throws IOException {
        var tool = Toolchain.parse(targetId, Files.readAllBytes(prepared.resolve("manifest.json")));
        tool.match(HostChecks.release(home, host));
        var inputs = Toolchain.json(Files.readAllBytes(prepared.resolve("inputs.json")));
        if (!host.equals(inputs.get("host")) || !targetId.equals(inputs.get("target"))) {
            throw new IOException("Expected prepared inputs for " + host + " to " + targetId);
        }
        var archive = Path.of(Toolchain.field(inputs, "jdk"));
        var abi = prepared.resolve("abi.zip");
        if (!pin.equals(tool.sha256()) || !tool.tag().equals("graal-25.6.5.1")) {
            throw new IOException("Cross-compilation requires GraalVM CE 25.6.5.1 (25i6) and its matching target archive");
        }
        if (!pin.equals(ArchiveFiles.sha256(archive)) || !tool.abiSha256().equals(ArchiveFiles.sha256(abi))) {
            throw new IOException(targetId + " inputs changed after preparation");
        }
        resetWorkspace(home, work);
        Files.createDirectory(work);
        return new CrossBuilder(tool, archive, abi);
    }

    static void resetWorkspace(Path home, Path work) throws IOException {
        var realHome = home.toRealPath();
        var scratch = work.getParent().toRealPath().resolve(work.getFileName());
        if (Files.isSymbolicLink(work) || scratch.startsWith(realHome) || realHome.startsWith(scratch)) {
            throw new IOException("The private build directory and installed host JDK must be separate");
        }
        ArchiveFiles.removeOutput(work);
    }

    static void options(List<String> args) throws IOException {
        var cp = args.indexOf("-cp");
        if (cp < 0 || cp + 1 >= args.size() || args.get(cp + 1).isBlank()) {
            throw new IOException("Cross-compilation needs embedded target classifiers");
        }
        for (var arg : args) {
            if (arg.startsWith("--target") || arg.startsWith("-march") || arg.startsWith("-J-Dsvm.")
                    || arg.startsWith("-J--patch-module") || arg.startsWith("--native-compiler-path")
                    || arg.startsWith("-H:CCompilerPath") || arg.startsWith("-H:PageSize")
                    || arg.startsWith("-H:CLibraryPath") || arg.startsWith("@") || arg.equals("--shared")
                    || arg.startsWith("-J-Djava.security.properties") || arg.startsWith("-J-Dgoldberry.windows.security")
                    || arg.startsWith("-J-Dgoldberry.unix.security")
                    || arg.startsWith("-H:QueryCodeDir") || arg.startsWith("-H:TempDirectory")
                    || arg.startsWith("-H:Path=") || arg.startsWith("-H:Name=")
                    || arg.startsWith("-H:") && arg.contains("CAPCache")) {
                throw new IOException("The cross adapter selects the compiler, CPU, JDK patches, output and ABI cache");
            }
        }
        // Both sets of holders cache unbound handles from the running JVM's linker.
        // Keep the descriptor metadata, but create these handles on the destination.
        args.addAll(0, List.of("--exclude-config", ".*goldberry-(natives|vector)-.*[.]jar", ".*native-image[.]properties",
                "--initialize-at-run-time=dev.goldberry.natives,dev.goldberry.vector.thorvg"));
    }
}
