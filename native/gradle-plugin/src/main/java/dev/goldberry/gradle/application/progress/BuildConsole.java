package dev.goldberry.gradle.application.progress;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import javax.inject.Inject;

import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.configuration.ConsoleOutput;
import org.gradle.api.logging.configuration.ConsoleUnicodeSupport;
import org.gradle.api.logging.configuration.LoggingConfiguration;
import org.gradle.util.GradleVersion;

/// Presents one target's live or replayed events. Gradle owns the cursor and groups concurrent task output.
class BuildConsole {
    private static final int BAR_WIDTH = 10;
    private static final long REFRESH_MILLIS = 250;
    private record Meter(Object task, Object step, Object unit, long total) {}

    private final Map<Meter, Long> lastUpdate = new HashMap<>();
    private final Map<String, Long> artifacts = new LinkedHashMap<>();
    private final boolean rich;
    private final boolean unicode;
    private final boolean color;
    private final boolean verbose;
    private boolean failed;

    /// Resolve the client's current mode when the stream opens, including on configuration cache reuse.
    @Inject
    public BuildConsole(LoggingConfiguration logging) {
        this(logging.getConsoleOutput(), logging.getLogLevel(), System.getenv("NO_COLOR") == null, unicode(logging));
    }

    // Gradle exposes the client's Unicode preference only through this incubating API from 9.6.
    @SuppressWarnings("UnstableApiUsage")
    private static boolean unicode(LoggingConfiguration logging) {
        return GradleVersion.current().getBaseVersion().compareTo(GradleVersion.version("9.6")) >= 0
                && logging.getConsoleUnicodeSupport() != ConsoleUnicodeSupport.Disable;
    }

    static BuildConsole plain() {
        return new BuildConsole(ConsoleOutput.Plain, LogLevel.LIFECYCLE, false, false);
    }

    BuildConsole(ConsoleOutput mode, LogLevel level, boolean color, boolean unicode) {
        rich = decorated(mode);
        this.unicode = unicode;
        this.color = color;
        verbose = level == LogLevel.INFO || level == LogLevel.DEBUG;
    }

    // Colored is still incubating. Auto gives the daemon no information about the client's terminal.
    @SuppressWarnings("UnstableApiUsage")
    private static boolean decorated(ConsoleOutput mode) {
        return switch (mode) {
            case Rich, Verbose, Colored -> true;
            default -> false;
        };
    }

    void event(String target, Map<?, ?> event, Consumer<String> output) {
        var message = LogRedaction.line((String) event.get("message"));
        var status = event.get("status") instanceof String value ? value : "";
        recordOutcome(status, event);
        var prefix = "[" + target + "] ";
        if (!rich || !message.startsWith(prefix)) {
            output.accept(message);
            return;
        }
        var elapsed = event.get("elapsedMillis") instanceof Number time ? Math.max(0, time.longValue()) : 0;
        var detail = message.substring(prefix.length());
        var indent = event.get("parentId") == null ? "" : unicode ? "  └─ " : "  +- ";
        var symbol = symbol(status);
        if (status.equals("progress")) {
            if (!verbose && event.get("exitCode") instanceof Number code && code.longValue() == 0) {
                return;
            }
            if (event.get("completed") instanceof Number count && !event.containsKey("exitCode")) {
                var total = event.get("total") instanceof Number limit ? limit.longValue() : -1;
                var meter = new Meter(event.get("task"), event.get("stepId"), event.get("unit"), total);
                if (!refresh(meter, count.longValue(), elapsed)) {
                    return;
                }
                symbol = bar(count.longValue(), total);
            }
        } else if (!status.equals("started")) {
            detail += "  " + (elapsed < 1000 ? elapsed + " ms" : String.format(Locale.ROOT, "%.1f s", elapsed / 1000.0));
        }
        output.accept(prefix + indent + symbol + " " + detail);
    }

    private void recordOutcome(String status, Map<?, ?> event) {
        // A cancelled shared queue can still return a verified artifact for this target.
        if (event.get("parentId") != null) {
            return;
        }
        if (status.equals("failed") || status.equals("cancelled")) {
            failed = true;
        }
        if (status.equals("success") && event.get("output") instanceof String path) {
            var size = event.containsKey("artifactBytes") ? event.get("artifactBytes") : event.get("executableBytes");
            if (size instanceof Number bytes && bytes.longValue() >= 0) {
                artifacts.put(LogRedaction.line(path), bytes.longValue());
            }
        }
    }

    private boolean refresh(Meter meter, long count, long elapsed) {
        var last = lastUpdate.get(meter);
        if (!verbose && last != null && elapsed - last < REFRESH_MILLIS && count != meter.total()
                && !"phases".equals(meter.unit())) {
            return false;
        }
        lastUpdate.put(meter, elapsed);
        return true;
    }

    private String symbol(String status) {
        return switch (status) {
            case "started" -> icon(36, "▸", ">");
            case "success" -> icon(32, "✓", "+");
            case "cached", "up-to-date" -> icon(36, "↺", "=");
            case "skipped", "cancelled" -> icon(33, "−", "-");
            case "failed" -> icon(31, "✗", "!");
            default -> icon(36, "·", ".");
        };
    }

    private String icon(int code, String glyph, String ascii) {
        var symbol = unicode ? glyph : ascii;
        return color ? "\u001b[" + code + "m" + symbol + "\u001b[0m" : symbol;
    }

    private String bar(long count, long total) {
        if (total <= 0 || count < 0 || count > total) {
            return "[   ...    ]";
        }
        int filled = (int) (BAR_WIDTH * (double) count / total);
        return "[" + (unicode ? "█" : "#").repeat(filled) + (unicode ? "░" : "-").repeat(BAR_WIDTH - filled) + "]";
    }

    void artifacts(String target, Consumer<String> output) {
        if (!failed) {
            artifacts.forEach((path, bytes) -> output.accept("[" + target + "] Output " + path + " (" + bytes + " bytes)"));
        }
    }
}
