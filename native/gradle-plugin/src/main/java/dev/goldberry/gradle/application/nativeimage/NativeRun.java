package dev.goldberry.gradle.application.nativeimage;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/// Runs the application executable on its build host.
@DisableCachingByDefault(because = "Launching the application has no task outputs")
public abstract class NativeRun extends NativeApplicationExec {

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getExecutable();

    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    @TaskAction
    public void launch() {
        getProcesses().exec(process -> {
            process.executable(getExecutable().get().getAsFile());
            process.workingDir(getWorkingDirectory().get().getAsFile());
            process.args(getApplicationArguments().get());
        });
    }
}
