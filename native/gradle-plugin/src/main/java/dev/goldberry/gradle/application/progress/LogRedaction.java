package dev.goldberry.gradle.application.progress;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.gradle.api.GradleException;

/// Removes terminal markup and withholds credential-bearing lines before they reach a reporter.
public final class LogRedaction {
    private static final String SENSITIVE = "pass(?:word|wd|phrase)|token|secret|credentials?|authorization|cookie"
            + "|(?:access|api|private|signing|secret)[._-]?key";
    private static final Pattern ENVIRONMENT = Pattern.compile(
            "(?i)(?:^|[._-])(?:" + SENSITIVE + "|key|pat|pass|auth)(?:$|[._-])");
    private static final Pattern CREDENTIAL = Pattern.compile("(?i)(?:" + SENSITIVE + ")[\"']?\\s*[:=]"
            + "|--?(?:" + SENSITIVE + ")(?:\\s|$)|\\b(?:basic|bearer)\\s+\\S"
            + "|://[^\\s/]+@|[?&](?:sig(?:nature)?|x-amz-[a-z-]+|x-goog-[a-z-]+)="
            + "|-----[A-Z ]*PRIVATE KEY-----|\\b(?:github_pat_|gh[pousr]_|glpat-|AKIA)[a-z0-9_-]+");
    private static final Pattern COLOR = Pattern.compile("\u001b\\[[0-9;:]*m");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");

    private LogRedaction() {}

    /// Returns plain text or a fixed replacement. Sensitive environment values are scoped to the current build.
    public static String line(String text) {
        return line(text, System.getenv());
    }

    static String line(String text, Map<String, String> environment) {
        var plain = COLOR.matcher(text).replaceAll("").replace('\t', ' ');
        if (CONTROL.matcher(plain).find() || CREDENTIAL.matcher(plain).find()) {
            return "[redacted]";
        }
        for (var variable : environment.entrySet()) {
            if (ENVIRONMENT.matcher(variable.getKey()).find()
                    && variable.getValue().lines().anyMatch(value -> !value.isBlank() && plain.contains(value))) {
                return "[redacted]";
            }
        }
        return plain;
    }

    /// Gradle can print the complete process command at info level, before any stream filters run.
    public static void checkArguments(List<String> arguments) {
        for (var argument : arguments) {
            if (!line(argument).equals(argument)) {
                throw new GradleException("Remove credentials, signed URLs and controls from goldberry.compiler.nativeImageArgs. "
                        + "Gradle can print the compiler command.");
            }
        }
    }
}
