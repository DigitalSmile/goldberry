package dev.goldberry.media.engine;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

import dev.goldberry.media.SubtitleSource;
import dev.goldberry.media.Track;
import dev.goldberry.media.subtitle.Cue;

/// The cues of the subtitles showing, by when they start: filled by the demux
/// thread from a container's subtitle track as it reads, or all at once from an
/// external file, and asked by a view what shows now.
///
/// A seekable source keeps its cues for a seek back. On a forward-only
/// stream each new packet retires cues already past the playback clock.
///
/// Thread-safe: the demux thread adds, and the UI thread asks.
final class SubtitleTimeline {

    private final TreeMap<Duration, List<Cue>> byStart = new TreeMap<>();
    private volatile @Nullable SubtitleSource source;
    private long revision;
    /// The longest cue held: how far back a cue that still shows can start.
    private Duration longest = Duration.ZERO;

    @Nullable
    SubtitleSource source() {
        return source;
    }

    int stream() {
        return source instanceof SubtitleSource.Embedded(var track) ? track.index() : -1;
    }

    /// Hiding and loading a file supersede even a selection already taken by the demux thread.
    synchronized long revision() {
        return revision;
    }

    synchronized boolean select(Track track, long requestedAt) {
        if (requestedAt != revision) {
            return false;
        }
        clear();
        source = new SubtitleSource.Embedded(track);
        return true;
    }

    synchronized void replace(SubtitleSource.@Nullable External file, List<Cue> cues) {
        clear();
        cues.forEach(this::add);
        revision++;
        source = file;
    }

    /// A packet parsed outside the lock belongs to the selection that supplied it.
    /// Reselecting the same track creates an equal but distinct selection.
    synchronized void add(SubtitleSource.Embedded selection, Cue cue, @Nullable Duration position) {
        if (source == selection) {
            add(cue);
            if (position != null) {
                byStart.headMap(position, true).values().removeIf(starting -> {
                    starting.removeIf(entry -> entry.end().compareTo(position) <= 0);
                    return starting.isEmpty();
                });
            }
        }
    }

    private void add(Cue cue) {
        Objects.requireNonNull(cue, "cue");
        var starting = byStart.computeIfAbsent(cue.start(), _ -> new ArrayList<>(1));
        if (!starting.contains(cue)) {
            starting.add(cue);
            var length = cue.end().minus(cue.start());
            if (length.compareTo(longest) > 0) {
                longest = length;
            }
        }
    }

    private void clear() {
        byStart.clear();
        longest = Duration.ZERO;
    }

    /// The cues showing at `position`, in the order they start.
    synchronized List<Cue> showing(Duration position) {
        var showing = new ArrayList<Cue>(2);
        for (var starting :
                byStart.subMap(position.minus(longest), true, position, true).values()) {
            for (var cue : starting) {
                if (cue.showsAt(position)) {
                    showing.add(cue);
                }
            }
        }
        return List.copyOf(showing);
    }

    /// How many cues are held.
    synchronized int size() {
        return byStart.values().stream().mapToInt(List::size).sum();
    }
}
