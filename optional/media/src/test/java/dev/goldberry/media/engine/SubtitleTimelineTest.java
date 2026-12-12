package dev.goldberry.media.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.media.SubtitleSource;
import dev.goldberry.media.Track;
import dev.goldberry.media.codec.CodecId;
import dev.goldberry.media.codec.TrackParams;
import dev.goldberry.media.io.Source;
import dev.goldberry.media.subtitle.Cue;

/// The cues held for the subtitles showing: what shows when, overlaps, a cue
/// long enough to start well before the ones around it, and a cue read twice.
@DisplayName("SubtitleTimeline")
class SubtitleTimelineTest {

    private static final SubtitleSource.External FILE =
            new SubtitleSource.External(Source.of(URI.create("mem:///a.srt")));
    private static final Track TRACK =
            new Track(1, CodecId.SUBRIP, "subrip", new TrackParams.Subtitle(), Optional.empty(), false, false);

    private static Cue cue(long from, long to, String text) {
        return new Cue(Duration.ofMillis(from), Duration.ofMillis(to), text);
    }

    private static List<String> at(SubtitleTimeline timeline, long millis) {
        return timeline.showing(Duration.ofMillis(millis)).stream()
                .map(Cue::text)
                .toList();
    }

    @Test
    @DisplayName("shows what covers the position, overlaps in the order they start, and nothing in a gap")
    void showing() {
        var timeline = new SubtitleTimeline();
        timeline.replace(FILE, List.of(cue(1_000, 3_000, "one"), cue(2_000, 4_000, "two"), cue(6_000, 7_000, "three")));
        assertEquals(List.of(), at(timeline, 999));
        assertEquals(List.of("one"), at(timeline, 1_000));
        assertEquals(List.of("one", "two"), at(timeline, 2_500));
        assertEquals(List.of("two"), at(timeline, 3_000));
        assertEquals(List.of(), at(timeline, 5_000));
        assertEquals(List.of("three"), at(timeline, 6_999));
    }

    @Test
    @DisplayName("finds a long cue that started long before the short ones around it")
    void longCue() {
        var timeline = new SubtitleTimeline();
        var embedded = select(timeline);
        timeline.add(embedded, cue(0, 60_000, "a sign on the wall"), null);
        for (var i = 1; i < 50; i++) {
            timeline.add(embedded, cue(i * 1_000, i * 1_000 + 500, "line " + i), null);
        }
        assertEquals(List.of("a sign on the wall", "line 30"), at(timeline, 30_200));
        assertEquals(List.of("a sign on the wall"), at(timeline, 30_700));
    }

    @Test
    void forwardOnlyPlaybackRetiresOnlyExpiredCues() {
        var timeline = new SubtitleTimeline();
        var embedded = select(timeline);
        timeline.add(embedded, cue(0, 60_000, "sign"), Duration.ZERO);
        timeline.add(embedded, cue(0, 500, "brief"), Duration.ZERO);
        for (var i = 1; i <= 50; i++) {
            var start = i * 1_000L;
            timeline.add(embedded, cue(start, start + 1_000, "line " + i), Duration.ofMillis(start - 1_000));
        }
        assertEquals(3, timeline.size());
        assertEquals(List.of("sign", "line 49"), at(timeline, 49_000));
        assertEquals(List.of("sign", "line 50"), at(timeline, 50_000));
    }

    @Test
    @DisplayName("keeps a cue read twice once, and replaces or clears everything at once")
    void dedupeAndReplace() {
        var timeline = new SubtitleTimeline();
        var embedded = select(timeline);
        timeline.add(embedded, cue(0, 1_000, "x"), null);
        timeline.add(embedded, cue(0, 1_000, "x"), null);
        timeline.add(embedded, cue(0, 1_000, "y"), null);
        assertEquals(2, timeline.size());
        timeline.replace(FILE, List.of(cue(5_000, 6_000, "z")));
        assertEquals(List.of(), at(timeline, 500));
        assertEquals(List.of("z"), at(timeline, 5_500));
        timeline.replace(null, List.of());
        assertEquals(0, timeline.size());
    }

    @Test
    @DisplayName("a packet finishing after a file load cannot add itself to the new selection")
    void latePacket() {
        var timeline = new SubtitleTimeline();
        var original = select(timeline);
        var late = cue(0, 1_000, "old");

        timeline.replace(FILE, List.of(cue(0, 1_000, "file")));
        timeline.add(original, late, null);
        assertEquals(List.of("file"), at(timeline, 500));

        var again = select(timeline);
        timeline.add(original, late, null);
        timeline.add(again, cue(0, 1_000, "new"), null);
        assertEquals(List.of("new"), at(timeline, 500));
    }

    @Test
    @DisplayName("hiding or loading a file supersedes a selection already being prepared")
    void staleSelection() {
        var timeline = new SubtitleTimeline();
        var beforeHide = timeline.revision();
        timeline.replace(null, List.of());
        assertFalse(timeline.select(TRACK, beforeHide));
        var beforeFile = timeline.revision();
        timeline.replace(FILE, List.of(cue(0, 1_000, "file")));
        assertFalse(timeline.select(TRACK, beforeFile));
        assertEquals(FILE, timeline.source());
        assertEquals(List.of("file"), at(timeline, 500));
    }

    private static SubtitleSource.Embedded select(SubtitleTimeline timeline) {
        assertTrue(timeline.select(TRACK, timeline.revision()));
        return assertInstanceOf(SubtitleSource.Embedded.class, timeline.source());
    }
}
