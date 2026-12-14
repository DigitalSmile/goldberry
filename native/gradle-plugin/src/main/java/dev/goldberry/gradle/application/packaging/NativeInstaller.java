package dev.goldberry.gradle.application.packaging;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.process.ExecOperations;

/// Each host tool gets a fresh workspace for producing or inspecting one installer.
sealed interface NativeInstaller permits DebianPackage, WindowsInstaller, MacInstaller {
    void build(Path distribution, Path output, Path work, ExecOperations processes) throws IOException;

    void verify(Path distribution, Path output, Path work, ExecOperations processes) throws IOException;
}
