package dev.goldberry.gradle.application.nativeimage;

import java.util.Arrays;

import javax.inject.Inject;

import org.apache.tools.ant.types.Commandline;
import org.gradle.api.DefaultTask;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.options.Option;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

/// Command-line arguments shared by the two ways to launch the application.
@DisableCachingByDefault(because = "Each launch must run the application on the host")
public abstract class NativeApplicationExec extends DefaultTask {

    @Input
    public abstract ListProperty<String> getApplicationArguments();

    @Option(option = "args", description = "Arguments to pass to the main class.")
    public void setArgs(String arguments) {
        getApplicationArguments().set(Arrays.asList(Commandline.translateCommandline(arguments)));
    }

    @Inject
    protected abstract ExecOperations getProcesses();
}
