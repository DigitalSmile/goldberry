package dev.goldberry.build.ci;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedJavaWorkflowTest {
    @ParameterizedTest
    @CsvSource({
            "linux-x64, 'java, linux-x64, webview-x64'",
            "linux-arm, 'java, linux-arm, webview-arm'",
            "macos, 'java, macos'",
            "windows, 'java, windows'",
    })
    void aPlatformCanTestAsSoonAsItsOwnArtifactsExist(String platform, String prerequisites) {
        var workflow = Repository.workflow("shared-java-trial.yml");
        assertTrue(workflow.contains("  verify-" + platform + ":\n    needs: [" + prerequisites + "]"),
                "Verification should wait only for the shared Java bundle and its own native libraries");
        var publication = workflow.substring(workflow.indexOf("\n  package:\n"));
        assertTrue(publication.lines().filter(line -> line.startsWith("    needs:"))
                .anyMatch(line -> line.contains("verify-" + platform)));
    }
}
