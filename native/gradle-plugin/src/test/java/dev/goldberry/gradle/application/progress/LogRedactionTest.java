package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;

class LogRedactionTest {
    @Test
    void suppressesCredentialsAndEnvironmentValuesWithoutHidingOrdinaryDiagnostics() {
        var environment = Map.of("APP_API_KEY", "fake-value", "SIGNING_SECRET", "first-line\nsecond-line",
                "LANG", "example");
        for (var unsafe : List.of("failed: fake-value", "first-line", "key data: second-line",
                "authorization: Basic abc", "Bearer example", "--password example", "cookie=session",
                "{\"token\": \"example\"}", "https://user:pass@example.org/", "https://example.org/?X-Amz-Signature=abc",
                "https://example.org/pkg?a=1&sig=abc", "to\u001b[32mken=abc", "\u001b]0;example\u0007",
                "fake\nnew log line", "fake\u202enew log line")) {
            assertEquals("[redacted]", LogRedaction.line(unsafe, environment));
        }
        assertEquals("example: unknown type", LogRedaction.line("\u001b[31mexample:\u001b[0m unknown type", environment));
    }

    @Test
    void keepsSecretsOutOfGradlesCommandLog() {
        for (var unsafe : List.of("-Dtoken=private-value", "-J-Djavax.net.ssl.keyStorePassword=private-value",
                "--password", "--api-key=private-value", "https://example.org/package?signature=private-value",
                "-Dfeature=on\nprivate-value")) {
            var failure = assertThrows(GradleException.class, () -> LogRedaction.checkArguments(List.of(unsafe)));
            assertFalse(failure.getMessage().contains("private-value"));
        }
        LogRedaction.checkArguments(List.of("-Ob", "-Dfeature=enabled", "-Ddocs=https://example.org/docs",
                "-H:ConfigurationFileDirectories=folder with spaces", "--initialize-at-build-time=example.Tokenizer"));
    }
}
