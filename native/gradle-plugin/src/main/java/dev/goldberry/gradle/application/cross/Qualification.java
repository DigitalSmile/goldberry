package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;

/// The evidence required to advance or consume the stable catalog.
final class Qualification {
    static final List<String> TESTS = List.of("minimal-main", "counter", "native-library", "native-control",
            "binary-inspection", "relocation", "minimum-os", "current-os", "file-operations", "non-ascii-paths",
            "network", "ffm", "offscreen", "visible-click", "reset");

    private Qualification() {}

    static boolean passed(byte[] report) throws IOException {
        var data = Toolchain.json(report);
        if (!"passed".equals(data.get("result")) || !(data.get("tests") instanceof List<?> tests)) return false;
        var missing = new HashSet<>(TESTS);
        for (var test : tests) {
            if (test instanceof String name) missing.remove(name);
        }
        return missing.isEmpty();
    }

    static void require(SignedCatalog signed) throws IOException {
        for (var entry : signed.evidence().entrySet()) {
            if (!passed(entry.getValue())) {
                throw new IOException("Incomplete stable qualification for " + entry.getKey());
            }
        }
    }

    static void require(SignedCatalog next, SignedCatalog previous) throws IOException {
        require(next);
        if (previous == null) return;
        for (var entry : previous.links().entrySet()) {
            var id = entry.getKey();
            if (next.withdrawals().contains(id)) continue;
            var link = next.links().get(id);
            if (link == null || entry.getValue().equals("local") && !link.equals("local")) {
                throw new IOException("Cannot drop a supported route without withdrawing it: " + id);
            }
        }
    }
}
