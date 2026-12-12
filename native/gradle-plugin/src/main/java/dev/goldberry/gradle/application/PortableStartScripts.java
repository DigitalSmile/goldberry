package dev.goldberry.gradle.application;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Pattern;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.provider.Provider;
import org.gradle.jvm.application.tasks.CreateStartScripts;

/// Extends Gradle's modular launchers for portable JVM distributions.
final class PortableStartScripts {
    private static final String FIRST_THREAD = "-XstartOnFirstThread";
    private static final Pattern UNIX_DEFAULT_JVM_OPTS = Pattern.compile("(?m)^DEFAULT_JVM_OPTS=.*$");
    private static final String DARWIN_FIRST_THREAD = """

            if [ "$(uname -s)" = Darwin ]; then
                DEFAULT_JVM_OPTS="$DEFAULT_JVM_OPTS -XstartOnFirstThread"
            fi""";

    private PortableStartScripts() {}

    static void configure(Project project, JavaApplication application, FileCollection distributionClasspath,
            Provider<List<String>> nativeAccessFlags) {
        var defaults = project.getProviders().provider(application::getApplicationDefaultJvmArgs);
        var options = defaults.zip(nativeAccessFlags, PortableStartScripts::portableOptions);
        project.getTasks().named("startScripts", CreateStartScripts.class).configure(scripts -> {
            scripts.setClasspath(distributionClasspath);
            scripts.setDefaultJvmOpts(new JvmOptions(options));
            scripts.doLast(new DarwinFirstThread());
        });
    }

    static List<String> portableOptions(Iterable<String> defaults, List<String> nativeAccessFlags) {
        var options = new ArrayList<String>();
        defaults.forEach(option -> {
            if (!option.equals(FIRST_THREAD)) {
                options.add(option);
            }
        });
        nativeAccessFlags.forEach(flag -> {
            if (!options.contains(flag)) {
                options.add(flag);
            }
        });
        return options;
    }

    static String withDarwinFirstThread(String script) {
        // Gradle's Unix template keeps the DEFAULT_JVM_OPTS assignment as a post-processing anchor.
        var assignment = UNIX_DEFAULT_JVM_OPTS.matcher(script);
        if (!assignment.find()) {
            throw new GradleException(
                    "Goldberry's Unix launcher needs a DEFAULT_JVM_OPTS assignment in startScripts");
        }
        var end = assignment.end();
        return script.substring(0, end) + DARWIN_FIRST_THREAD + script.substring(end);
    }

    // Gradle fingerprints defaultJvmOpts as a list input despite its Iterable setter.
    private static final class JvmOptions extends AbstractList<String> {
        private final Provider<List<String>> options;

        private JvmOptions(Provider<List<String>> options) {
            this.options = options;
        }

        @Override
        public int size() {
            return options.get().size();
        }

        @Override
        public String get(int index) {
            return options.get().get(index);
        }

        @Override
        public Iterator<String> iterator() {
            return options.get().iterator();
        }
    }

    private static final class DarwinFirstThread implements Action<Task> {
        @Override
        public void execute(Task task) {
            var script = ((CreateStartScripts) task).getUnixScript().toPath();
            try {
                Files.writeString(script, withDarwinFirstThread(Files.readString(script)));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not configure Goldberry's Unix launcher " + script, e);
            }
        }
    }
}
