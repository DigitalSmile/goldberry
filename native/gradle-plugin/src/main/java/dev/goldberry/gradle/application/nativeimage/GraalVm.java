package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;

import org.gradle.api.GradleException;
import org.gradle.api.file.FileCollection;

final class GraalVm {
    private GraalVm() {}

    record Compiler(File executable, String javaVersion) {}

    static Compiler nativeImage(File home, boolean windows) throws IOException {
        var release = new File(home, "release");
        var properties = new Properties();
        if (release.isFile()) {
            try (var input = Files.newBufferedReader(release.toPath())) {
                properties.load(input);
            }
        }
        var version = properties.getProperty("JAVA_VERSION", "").replace("\"", "");
        var bin = new File(home, "bin");
        for (var name : windows ? List.of("native-image.exe", "native-image.cmd") : List.of("native-image")) {
            var executable = new File(bin, name);
            if (executable.isFile() && version.split("[.+-]", 2)[0].equals("25")) {
                return new Compiler(executable, version);
            }
        }
        throw new GradleException("No GraalVM for JDK 25 with native-image at " + home
                + ". Set goldberry.compiler.graalvmHome or GRAALVM_HOME to a GraalVM JDK 25 installation.");
    }

    static List<String> moduleArguments(FileCollection modulePath, String module, String mainClass) {
        return List.of("--module-path", modulePath.getAsPath(), "--module", module + "/" + mainClass);
    }
}
