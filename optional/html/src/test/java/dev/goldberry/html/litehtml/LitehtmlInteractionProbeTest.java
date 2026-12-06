package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import dev.goldberry.paint.TestFrames;

class LitehtmlInteractionProbeTest {

    private static final int WIDTH = 640;
    private static final int HEIGHT = 300;
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 400;
    private static final int LINK_INK = 0xffb00035;
    private static final String PLAYBOOK = "playbook";
    private static final Map<String, String> DESTINATIONS = Map.of(PLAYBOOK, "../ops/readiness", "notes", "#handoff");
    private static final List<Semantic> SEMANTICS = List.of(
            new Semantic("guide", "", "main", 0, "Incident guide"),
            new Semantic("title", "guide", "heading", 1, "Incident handoff"),
            new Semantic(PLAYBOOK, "guide", "link", 0, "Open the regional readiness playbook"),
            new Semantic("notes", "guide", "link", 0, "Handoff notes"),
            new Semantic("handoff", "guide", "heading", 2, "What to hand off"));

    @Test
    void linksAndSemanticsFollowTheRetainedLayoutAfterResize() throws Throwable {
        captureSnapshots();
    }

    static List<Snapshot> captureSnapshots() throws Throwable {
        var observer = new InteractionObserver();
        try (var probe = new LitehtmlProbe(LitehtmlProbe.library(), resource("links.html"), resource("links.css"))) {
            probe.renderInteractiveFrames(WIDTH, HEIGHT, NARROW_WIDTH, NARROW_HEIGHT, observer);
        }
        return List.copyOf(observer.snapshots);
    }

    private static final class InteractionObserver implements DocumentPaint.Observer {

        private final List<Semantic> semantics = new ArrayList<>();
        private final Map<String, String> destinations = new LinkedHashMap<>();
        private final List<Region> regions = new ArrayList<>();
        private final List<Check> checks = new ArrayList<>();
        private final List<Hit> hits = new ArrayList<>();
        private final List<Snapshot> snapshots = new ArrayList<>(2);
        private @Nullable Point widePoint;
        private int width;
        private int height;

        @Override
        public void begin(int width, int height) {
            assertEquals(widePoint == null ? WIDTH : NARROW_WIDTH, width);
            assertEquals(widePoint == null ? HEIGHT : NARROW_HEIGHT, height);
            this.width = width;
            this.height = height;
            semantics.clear();
            destinations.clear();
            regions.clear();
            checks.clear();
            hits.clear();
        }

        @Override
        public void ready() {}

        @Override
        public double interaction(String command, String[] fields) {
            switch (command) {
                case "SEMANTIC" ->
                    semantics.add(
                            new Semantic(fields[1], fields[2], fields[3], Integer.parseInt(fields[4]), fields[5]));
                case "LINK" -> assertNull(destinations.put(fields[1], fields[2]), "duplicate link " + fields[1]);
                case "REGION" ->
                    regions.add(new Region(
                            fields[1],
                            Double.parseDouble(fields[2]),
                            Double.parseDouble(fields[3]),
                            Double.parseDouble(fields[4]),
                            Double.parseDouble(fields[5])));
                case "POINT_COUNT" -> {
                    prepareChecks();
                    return checks.size();
                }
                case "POINT_X" -> {
                    return checks.get(Integer.parseInt(fields[1])).point().x();
                }
                case "POINT_Y" -> {
                    return checks.get(Integer.parseInt(fields[1])).point().y();
                }
                case "HIT" -> {
                    assertEquals(hits.size(), Integer.parseInt(fields[1]), "hit result order");
                    hits.add(new Hit(fields[2], fields[3]));
                }
                default -> throw new AssertionError(command);
            }
            return 0;
        }

        private void prepareChecks() {
            assertEquals(SEMANTICS, semantics);
            assertEquals(DESTINATIONS, destinations);
            var playbook = regions.stream()
                    .filter(region -> region.id().equals(PLAYBOOK))
                    .toList();
            assertTrue(regions.stream().anyMatch(region -> region.id().equals("notes")), "notes has a hit region");
            if (width == WIDTH) {
                assertEquals(1, playbook.size(), "the wide link fits on one line");
            } else {
                assertEquals(2, playbook.size(), "the narrow link wraps onto two hit regions");
            }

            for (var region : regions) {
                assertTrue(
                        region.x() >= 0
                                && region.y() >= 0
                                && region.width() > 0
                                && region.height() > 0
                                && region.right() <= width
                                && region.bottom() <= height,
                        () -> "offscreen hit region " + region);
                var point = region.center();
                if (width == WIDTH && region.id().equals(PLAYBOOK)) {
                    assertTrue(
                            point.x() < NARROW_WIDTH && point.y() < NARROW_HEIGHT, "saved point stays in the viewport");
                    widePoint = point;
                }
                checks.add(
                        new Check(point, new Hit(region.id(), Objects.requireNonNull(destinations.get(region.id())))));
            }

            if (width == NARROW_WIDTH) {
                var stale = Objects.requireNonNull(widePoint);
                assertFalse(
                        regions.stream().anyMatch(region -> region.contains(stale, 0)), "the old hit point is stale");
                checks.add(new Check(stale, Hit.MISS));
                checks.add(new Check(gapIn(playbook), Hit.MISS));
            }
        }

        private Point gapIn(List<Region> fragments) {
            double left = fragments.stream().mapToDouble(Region::x).min().orElseThrow();
            double right = fragments.stream().mapToDouble(Region::right).max().orElseThrow();
            for (var region : fragments) {
                for (int x = (int) Math.ceil(left + 2); x < right - 2; x++) {
                    var point = new Point(x, region.center().y());
                    if (regions.stream().noneMatch(candidate -> candidate.contains(point, 1))) {
                        return point;
                    }
                }
            }
            throw new AssertionError("the wrapped link should have a non-clickable gap inside its union bounds");
        }

        @Override
        public void end(DocumentPaint paint) {
            assertFalse(checks.isEmpty(), "native input requested the hit checks");
            assertEquals(checks.stream().map(Check::expected).toList(), hits);
            assertEquals(width == WIDTH ? 1 : 0, paint.calls("CSS"), "the resize retains the parsed document");
            var target = TestFrames.of(width, height, 1, 0);
            try {
                paint.replay(target.frame());
            } finally {
                target.end();
            }
            verifyInk(target);
            snapshots.add(new Snapshot(
                    width, height, List.copyOf(semantics), Map.copyOf(destinations), List.copyOf(regions)));
        }

        private void verifyInk(TestFrames.Target target) {
            var buffer = target.buffer();
            var pixels =
                    buffer.pixels().duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            var stride = buffer.stride() / Integer.BYTES;
            var ink = new boolean[regions.size()];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (pixels.get(y * stride + x) != LINK_INK) {
                        continue;
                    }
                    boolean covered = false;
                    var point = new Point(x + 0.5, y + 0.5);
                    for (int i = 0; i < regions.size(); i++) {
                        if (regions.get(i).contains(point, 1)) {
                            ink[i] = true;
                            covered = true;
                        }
                    }
                    assertTrue(covered, () -> "link ink outside the layout fragments at " + point);
                }
            }
            for (int i = 0; i < ink.length; i++) {
                assertTrue(ink[i], "link fragment has no painted ink " + regions.get(i));
            }
        }
    }

    record Snapshot(
            int width, int height, List<Semantic> semantics, Map<String, String> destinations, List<Region> regions) {}

    record Semantic(String id, String parent, String role, int level, String name) {}

    private record Point(double x, double y) {}

    record Region(String id, double x, double y, double width, double height) {

        double right() {
            return x + width;
        }

        double bottom() {
            return y + height;
        }

        Point center() {
            return new Point(x + width / 2, y + height / 2);
        }

        boolean contains(Point point, double tolerance) {
            return point.x() >= x - tolerance
                    && point.x() < right() + tolerance
                    && point.y() >= y - tolerance
                    && point.y() < bottom() + tolerance;
        }
    }

    private record Check(Point point, Hit expected) {}

    private record Hit(String id, String destination) {
        private static final Hit MISS = new Hit("", "");
    }
}
