package dev.goldberry.gradle.application;

import java.util.List;

import org.gradle.api.GradleException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PortableStartScriptsTest {
    @Test
    @DisplayName("keeps application options and supplies native access without a host-specific first-thread flag")
    void portableOptions() {
        var core = "--enable-native-access=dev.goldberry.natives";
        var media = "--enable-native-access=dev.goldberry.media";
        var user = "-Dlabel=contains spaces";
        assertEquals(List.of(user, core, media), PortableStartScripts.portableOptions(
                List.of(user, "-XstartOnFirstThread", core), List.of(core, media)));
    }

    @Test
    @DisplayName("sets the first-thread flag after default JVM options only on Darwin")
    void withDarwinFirstThread() {
        var script = """
                #!/bin/sh
                DEFAULT_JVM_OPTS='"-Dlabel=contains spaces"'
                exec "$JAVACMD" "$@"
                """;
        assertEquals("""
                #!/bin/sh
                DEFAULT_JVM_OPTS='"-Dlabel=contains spaces"'
                if [ "$(uname -s)" = Darwin ]; then
                    DEFAULT_JVM_OPTS="$DEFAULT_JVM_OPTS -XstartOnFirstThread"
                fi
                exec "$JAVACMD" "$@"
                """, PortableStartScripts.withDarwinFirstThread(script));
    }

    @Test
    @DisplayName("reports an incompatible Unix script instead of omitting the required macOS option")
    void incompatibleScript() {
        assertThrows(GradleException.class, () -> PortableStartScripts.withDarwinFirstThread("#!/bin/sh\n"));
    }
}
