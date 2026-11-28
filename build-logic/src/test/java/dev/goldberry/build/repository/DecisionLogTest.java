package dev.goldberry.build.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// The decision log keeps each assigned number unique across the active log,
/// release staging and the retirement register. Every published record also
/// has a status and one entry in the index.
///
/// Read more: [Recording a decision](https://goldberry.dev/docs/contributing/decisions.html).
@DisplayName("the decision log")
class DecisionLogTest {

    private static final Pattern NUMBERED = Pattern.compile("^(\\d{4})-[a-z0-9-]+\\.md$");
    private static final Pattern INDEX_ENTRY = Pattern.compile("(?m)^- \\[ADR-(\\d{4}) .*?]\\((\\d{4}-[a-z0-9-]+\\.md)\\)");
    private static final Pattern RETIRED_RANGE = Pattern.compile("(?m)^\\| (\\d{4})(?:–(\\d{4}))? \\|");
    private static final Pattern LOCAL_RECORD_LINK = Pattern.compile("\\]\\((\\d{4}-[a-z0-9-]+\\.md)(?:#[^)]*)?\\)");
    private static final Pattern STATUS =
            Pattern.compile("(\\*\\*Status:\\*\\*|^## Status|^\\*(Accepted|Proposed|Superseded))", Pattern.MULTILINE);

    private static final Path RECORDS = Repository.root().resolve("book/src/adr");
    private static final Path STAGED = Repository.root().resolve("docs/snapshot/adr");

    private static List<Path> records(Path directory) {
        if (Files.notExists(directory)) {
            return List.of();
        }
        try (var files = Files.list(directory)) {
            return files.filter(path -> NUMBERED.matcher(path.getFileName().toString()).matches())
                    .filter(path -> !path.getFileName().toString().startsWith("0000-"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + directory, e);
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + path, e);
        }
    }

    @Test
    @DisplayName("each record states its status and has the same number in its filename and title")
    void recordsIdentifyThemselves() {
        for (var record : Stream.concat(records(RECORDS).stream(), records(STAGED).stream()).toList()) {
            var file = record.getFileName().toString();
            var number = file.substring(0, 4);
            var lines = read(record).lines().limit(14).toList();
            var heading = lines.isEmpty() ? "" : lines.getFirst();
            assertTrue(heading.contains("ADR-" + number) || heading.startsWith("# " + Integer.parseInt(number) + "."),
                    () -> file + " has the wrong heading: " + heading);
            assertTrue(STATUS.matcher(String.join("\n", lines)).find(), () -> file + " has no status");
        }
    }

    @Test
    @DisplayName("the index lists each published record once with its assigned number")
    void indexMatchesPublishedRecords() {
        var indexed = INDEX_ENTRY.matcher(read(RECORDS.resolve("README.md"))).results().map(match -> {
            assertEquals(match.group(2).substring(0, 4), match.group(1), match.group());
            return match.group(2);
        }).sorted().toList();
        var published = records(RECORDS).stream().map(path -> path.getFileName().toString()).toList();
        assertEquals(published, indexed);
    }

    @Test
    @DisplayName("every allocated number belongs to one active, staged or retired record")
    void numbersStayReserved() {
        var allocated = new TreeSet<Integer>();
        var allFiles = Stream.concat(records(RECORDS).stream(), records(STAGED).stream());
        allFiles.forEach(file -> reserve(allocated, Integer.parseInt(file.getFileName().toString().substring(0, 4))));
        var ranges = RETIRED_RANGE.matcher(read(RECORDS.resolve("retired.md"))).results().toList();
        for (var entry : ranges) {
            var first = Integer.parseInt(entry.group(1));
            var last = entry.group(2) == null ? first : Integer.parseInt(entry.group(2));
            assertTrue(first <= last, () -> "invalid retired range " + entry.group());
            IntStream.rangeClosed(first, last).forEach(number -> reserve(allocated, number));
        }
        var missing = IntStream.rangeClosed(1, allocated.getLast())
                .filter(number -> !allocated.contains(number))
                .boxed()
                .toList();
        assertTrue(missing.isEmpty(), () -> "unallocated numbers below the end of the log: " + missing);
    }

    @Test
    @DisplayName("local record links in the published log resolve")
    void recordLinksResolve() {
        var broken = new ArrayList<String>();
        for (var record : records(RECORDS)) {
            LOCAL_RECORD_LINK.matcher(read(record)).results()
                    .map(match -> match.group(1))
                    .filter(target -> Files.notExists(RECORDS.resolve(target)))
                    .forEach(target -> broken.add(record.getFileName() + " -> " + target));
        }
        assertTrue(broken.isEmpty(), () -> "missing records; link retired decisions to their history: " + broken);
    }

    private static void reserve(Set<Integer> allocated, int number) {
        assertTrue(number > 0 && allocated.add(number), () -> "invalid or reused decision number " + number);
    }
}
