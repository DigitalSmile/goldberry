package dev.goldberry.example.logging;

import java.io.IOException;
import java.io.InputStream;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.Configurator;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.spi.ContextAwareBase;
import org.jspecify.annotations.Nullable;

/// Configures logback from the showcase's own `logback.xml`, before logback
/// goes looking for one.
///
/// logback runs every [Configurator] it finds through `ServiceLoader` before
/// its default one, and stops at the first that answers
/// `DO_NOT_INVOKE_NEXT_IF_ANY`. This one does, once the file has been read.
///
/// ## Why the default search is skipped
///
/// The default search, having found `logback.xml`, checks whether the class path
/// has more than one by putting every URL for that name into a `HashSet`. A
/// `URL`'s hash code resolves its host. In a native image a resource in a
/// module has the module's name as its host, so every start asked the DNS stub
/// for `dev.goldberry.example`, twice, and waited for a no. That was 70 of the
/// 100 milliseconds before the toolkit's first line. On the JVM a module
/// resource's URL has no host and nothing was resolved, which is why the image
/// alone paid.
///
/// The module supplies its own stream to `JoranConfigurator`. A file that
/// is missing or does not parse lets the default run, which then says why.
///
/// Read more: [Logging and diagnostics](https://goldberry.dev/docs/guide/logging.html#a-logback-configuration).
public final class ShowcaseLogging extends ContextAwareBase implements Configurator {

    /// The file, at the root of this module.
    static final String RESOURCE = "/logback.xml";

    /// For `ServiceLoader`, which is the only caller.
    public ShowcaseLogging() {}

    @Override
    public ExecutionStatus configure(LoggerContext context) {
        return configure(context, ShowcaseLogging.class.getResourceAsStream(RESOURCE));
    }

    /// Takes ownership of the configuration stream.
    ExecutionStatus configure(LoggerContext context, @Nullable InputStream input) {
        if (input == null) {
            addWarn("the showcase has no " + RESOURCE + "; leaving it to logback's own search");
            return ExecutionStatus.INVOKE_NEXT_IF_ANY;
        }
        try (input) {
            var joran = new JoranConfigurator();
            joran.setContext(context);
            joran.doConfigure(input);
        } catch (JoranException | IOException e) {
            addError("could not read " + RESOURCE + "; leaving it to logback's own search", e);
            return ExecutionStatus.INVOKE_NEXT_IF_ANY;
        }
        return ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY;
    }
}
