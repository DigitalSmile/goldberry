package dev.goldberry;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// What the system asked an application to open, as a URI: a URL as it came,
/// and a file's path as a `file:` URI. A flag, or text that is neither, is
/// nothing to open.
final class OpenTargets {

    private OpenTargets() {}

    /// Resolve files in the launching process. A missing name could identify
    /// an unrelated file in the running copy's working directory.
    static List<String> forHandoff(List<String> arguments) {
        var targets = new ArrayList<String>();
        for (var argument : arguments) {
            if (argument.startsWith("-")) {
                targets.add(argument);
            } else {
                of(argument).map(URI::toString).ifPresent(targets::add);
            }
        }
        return targets;
    }

    /// `target` as something to open, or empty.
    ///
    /// A URL has a scheme of two letters or more, so `C:\notes.txt` on Windows
    /// is a path and not a URL with the scheme `c`. A path is opened only when
    /// the file is there: anything else on a command line is the application's
    /// own argument.
    static Optional<URI> of(String target) {
        if (target.isBlank() || target.startsWith("-")) {
            return Optional.empty();
        }
        try {
            var uri = new URI(target.strip());
            var scheme = uri.getScheme();
            if (scheme != null && scheme.length() > 1) {
                return Optional.of(uri);
            }
        } catch (URISyntaxException e) {
            // Not a URL; perhaps a path with a space in it.
        }
        try {
            var path = Path.of(target);
            return Files.exists(path) ? Optional.of(path.toAbsolutePath().toUri()) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
