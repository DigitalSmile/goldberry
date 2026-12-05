package dev.goldberry.build.ci;

import dev.goldberry.build.repository.Repository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("the Nightly workflow")
class NightlyWorkflowTest {

    @Test
    @DisplayName("skips a scheduled run only after the latest run succeeded on the same commit")
    void checksTheLatestConclusion() {
        var nightly = Repository.workflow("nightly.yml");
        // Select the latest completed run before checking its conclusion.
        var latestSucceeded = Pattern.compile("\\]\\[0]\\s*\\| select\\(\\.conclusion == \"success\"\\)\\.head_sha");
        assertAll(
                () -> assertTrue(nightly.contains("event=schedule&status=completed")),
                () -> assertTrue(latestSucceeded.matcher(nightly).find()),
                () -> assertTrue(nightly.contains("if [ \"$last\" = \"$GITHUB_SHA\" ]; then")),
                () -> assertTrue(nightly.contains("if [ \"$EVENT\" != \"schedule\" ]; then")));
    }
}
