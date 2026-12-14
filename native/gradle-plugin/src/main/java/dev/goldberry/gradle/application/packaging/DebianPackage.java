package dev.goldberry.gradle.application.packaging;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// Builds a root-owned Debian package without privileges. Each operation uses a fresh task workspace.
record DebianPackage(PackageMetadata metadata) implements NativeInstaller {
    DebianPackage {
        var version = metadata.version();
        if (!version.matches("[0-9][A-Za-z0-9.+~-]*") || version.endsWith("-")) {
            throw new GradleException("Set goldberry.packaging.version to a Debian version such as 1.2.0.");
        }
        if (!metadata.executable().matches("[\\p{L}\\p{N}_][\\p{L}\\p{N}_.+ -]*")) {
            throw new GradleException("Set application.applicationName to a safe Linux executable name.");
        }
    }

    @Override
    public void build(Path distribution, Path output, Path work, ExecOperations processes, BuildProgress progress)
            throws IOException {
        Files.move(assemble(distribution, work, processes), output, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public void verify(Path distribution, Path output, Path work, ExecOperations processes) throws IOException {
        // Compare every byte, including permissions and maintainer scripts, without unpacking untrusted paths.
        if (!Files.isRegularFile(output, NOFOLLOW_LINKS)
                || Files.mismatch(assemble(distribution, work, processes), output) != -1) {
            throw new GradleException("Debian package differs from the staged application or its metadata: " + output);
        }
    }

    private Path assemble(Path distribution, Path work, ExecOperations processes) throws IOException {
        var identifier = metadata.identifier();
        var executable = metadata.executable();
        var name = metadata.name();
        var icon = metadata.icon();
        var architecture = switch (metadata.target()) {
            case "linux-x64" -> "amd64";
            case "linux-aarch64" -> "arm64";
            default -> throw new GradleException("Debian packaging requires a Linux host, found " + metadata.target());
        };
        var root = Files.createDirectory(work.resolve("root"));
        var install = root.resolve("usr/lib").resolve(identifier);
        var binary = distribution.resolve(executable);
        if (!Files.isRegularFile(binary, NOFOLLOW_LINKS) || !Files.isExecutable(binary)) {
            throw new GradleException("Missing or non-executable application: " + executable);
        }
        ArchiveFiles.copyTree(distribution, install);
        var share = root.resolve("usr/share");
        var entry = Files.createDirectories(share.resolve("applications")).resolve(identifier + ".desktop");
        var desktop = """
                [Desktop Entry]
                Type=Application
                Name=%s
                Exec="/usr/lib/%s/%s"
                Terminal=false
                """.formatted(name.replace("\\", "\\\\"), identifier, executable);
        if (icon != null) {
            var image = Files.copy(icon, Files.createDirectories(share.resolve("pixmaps")).resolve(identifier + ".png"));
            try (var input = new DataInputStream(Files.newInputStream(image))) {
                if (Files.size(image) < Long.BYTES || input.readLong() != 0x89504e470d0a1a0aL) {
                    throw new GradleException("Set goldberry.packaging.icon to a PNG file.");
                }
            }
            desktop += "Icon=" + identifier + "\n";
        }
        Files.writeString(entry, desktop);
        var debian = Files.createDirectory(root.resolve("DEBIAN"));
        var control = """
                Package: %s
                Version: %s
                Architecture: %s
                Maintainer: %s
                Depends: %s
                Description: %s
                """.formatted(identifier, metadata.version(), architecture, metadata.vendor(),
                        dependencies(work, install, processes), name);
        Files.writeString(debian.resolve("control"), control);
        try (var paths = Files.walk(root)) {
            for (var path : paths.toList()) {
                var runnable = Files.isDirectory(path) || path.equals(install.resolve(executable));
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(runnable ? "rwxr-xr-x" : "rw-r--r--"));
            }
        }
        var archive = work.resolve("result.deb");
        processes.exec(process -> {
            process.environment("SOURCE_DATE_EPOCH", "0");
            process.commandLine("dpkg-deb", "--root-owner-group", "-Zgzip", "--build", root, archive);
            process.setStandardOutput(OutputStream.nullOutputStream());
        });
        var fields = new ByteArrayOutputStream();
        processes.exec(process -> {
            process.commandLine("dpkg-deb", "--field", archive);
            process.setStandardOutput(fields);
        });
        if (!fields.toString(UTF_8).equals(control)) {
            throw new GradleException("dpkg-deb produced unexpected control fields for " + identifier);
        }
        return archive;
    }

    private String dependencies(Path work, Path install, ExecOperations processes) throws IOException {
        var identifier = metadata.identifier();
        var executable = metadata.executable();
        Files.writeString(Files.createDirectory(work.resolve("debian")).resolve("control"),
                "Source: " + identifier + "\n\nPackage: " + identifier + "\nArchitecture: any\n");
        var binaries = new ArrayList<Path>();
        binaries.add(install.resolve(executable));
        var libraries = install.resolve("goldberry-libs");
        if (Files.isDirectory(libraries)) {
            // WebView loads only when requested and its desktop engine remains optional.
            try (var files = Files.walk(libraries)) {
                files.filter(file -> file.toString().endsWith(".so"))
                        .filter(file -> !file.endsWith("libgoldberry-webview.so")).forEach(binaries::add);
            }
        }
        var output = new ByteArrayOutputStream();
        processes.exec(exec -> {
            exec.workingDir(work);
            exec.commandLine("dpkg-shlibdeps", "-O");
            exec.args(binaries);
            exec.setStandardOutput(output);
        });
        var prefix = "shlibs:Depends=";
        var depends = output.toString(UTF_8).lines().filter(line -> line.startsWith(prefix))
                .map(line -> line.substring(prefix.length())).filter(line -> !line.isBlank()).findFirst()
                .orElseThrow(() -> new GradleException("dpkg-shlibdeps found no dependencies for " + executable));
        // Embedded classifiers load the C++ runtime after the executable starts.
        return depends.contains("libstdc++6") ? depends : depends + ", libstdc++6";
    }
}
