package dev.goldberry.widgets.panel.list.measure;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import dev.goldberry.widgets.panel.list.RowHeights;

/// What a list virtualized over [RowHeights] remembers: the height each row came
/// out as, where every row begins, which rows are built, and which row the
/// reader is on.
///
/// ## Where a row begins
///
/// [#tops] holds one more entry than there are rows: entry `i` is where row `i`
/// begins below the list's top, and the last is the list's whole height. A row
/// that has been measured counts at its measurement and every other row at the
/// estimate, so the spacers the list builds out of these are exactly as tall as
/// the rows they stand for were counted — which is what keeps the column the
/// same height whichever rows are built, and the window from oscillating.
///
/// Recomputed in one pass when anything under it changed and not before it is
/// read, so a frame that measures twenty rows pays for one sum rather than
/// twenty.
///
/// ## The reader's line
///
/// The row the reader is looking at is the first one that begins at or below
/// the viewport's top edge — the line a reader would put a finger on, and the
/// one `scroll`'s own preservation picks. A height that changes **above** it moves
/// it on screen by exactly the change, and that change is what [#measured]
/// returns, for the list to hand to the enclosing `scroll`. A height that changes
/// below it moves nothing the reader can see.
///
/// The reader is re-read from the geometry only on a frame that corrected
/// nothing, for the reason `scroll`'s preservation re-picks only on a quiet
/// frame: until the correction has landed, the row at the top edge is the one
/// the jump put there, and re-reading it would measure the correction a second
/// time.
public final class MeasuredWindow {

    /// How many rows beyond each edge of the viewport are built anyway — the
    /// fixed-height path's figure, for its reason.
    static final int OVERSCAN = 4;

    /// What the first build holds, before any geometry has been seen. A guess,
    /// harmless for the fixed-height path's reason: the spacers are right from
    /// the first frame however few rows are in the window.
    private static final int FIRST_GUESS = 40;

    /// Below half a logical pixel a height has not changed: it is float
    /// arithmetic out of layout, not a row that grew.
    private static final double STILL = 0.5;

    /// The height each item's row came out as, by the item's identity.
    private final Map<String, Double> heights = new HashMap<>();

    /// The height each section's header came out as, by the identity of the
    /// item it heads. A header is counted into its first row's block: the
    /// block begins at the header's top and ends at the row's bottom.
    private final Map<String, Double> leads = new HashMap<>();

    /// Each item's section key, or null when the list has no sections.
    private String @Nullable [] sections;
    private int[] starts = {};

    /// What a header not yet measured counts as: the last header measured, or
    /// the row estimate before any has been.
    private double leadEstimate = Double.NaN;

    /// The model and functions the arrays below describe.
    private List<?> items = List.of();
    private @Nullable Function<?, String> identity;
    private @Nullable Function<?, String> sectionOf;

    private double estimate = Double.NaN;
    private String[] ids = new String[0];
    private Map<String, Integer> indexOf = Map.of();
    private double[] tops = {0};
    private boolean stale = true;

    /// The rows built, `[first, last)`.
    private int first;

    private int last = FIRST_GUESS;

    /// The reader's row, by identity, so that a prepend does not move it.
    private @Nullable String reader;

    /// Whether a correction has been handed out since the reader was last read.
    private boolean correcting;

    /// How far the reader's line has moved in the list since the window was last
    /// fitted, and is about to be followed by the viewport: the corrections
    /// [#measured] handed out, and the ones [#widthIs] did.
    private double corrected;

    /// How far rows inserted or removed above the reader's line moved it since
    /// the window was last fitted — which a viewport that preserves its reader's
    /// line is about to follow, and any other is not.
    private double inserted;

    /// The width the heights were measured at, or NaN before the first frame.
    private double width = Double.NaN;

    /// Takes the current model and estimate, keeping the window on the same
    /// items when rows are inserted or removed around it. `sectionOf` gives
    /// each item's section key, or is null for an unsectioned list.
    public <T> void sync(
            List<T> model, Function<T, String> identity, double guess, @Nullable Function<T, String> sectionOf) {
        var rowsChanged = model != items || identity != this.identity;
        var sectionsChanged = rowsChanged || sectionOf != this.sectionOf;
        if (!sectionsChanged && guess == estimate) {
            return;
        }
        var firstId = first < ids.length ? ids[first] : null;
        var span = last - first;
        var line = reader == null ? -1 : index(reader);
        var lineWas = line < 0 ? Double.NaN : tops()[line];
        var previousIndex = indexOf;
        var previousSections = sections;
        if (rowsChanged) {
            var next = new String[model.size()];
            var index = new HashMap<String, Integer>(Math.max(16, model.size() * 2));
            for (var i = 0; i < next.length; i++) {
                next[i] = identity.apply(model.get(i));
                index.putIfAbsent(next[i], i);
            }
            ids = next;
            indexOf = index;
            items = model;
            this.identity = identity;
            heights.keySet().retainAll(index.keySet());
            var moved = firstId == null ? null : indexOf.get(firstId);
            if (moved != null) {
                first = moved;
                last = moved + span;
            }
        }
        if (sectionsChanged) {
            this.sectionOf = sectionOf;
            if (sectionOf == null) {
                sections = null;
                starts = new int[0];
                leads.clear();
                leadEstimate = Double.NaN;
            } else {
                var keys = new String[model.size()];
                var boundaries = new int[keys.length];
                var count = 0;
                for (var i = 0; i < keys.length; i++) {
                    keys[i] = Objects.requireNonNull(sectionOf.apply(model.get(i)), "a section key");
                    if (i == 0 || !keys[i].equals(keys[i - 1])) {
                        boundaries[count++] = i;
                    }
                }
                sections = keys;
                starts = Arrays.copyOf(boundaries, count);
                leads.keySet().removeIf(id -> {
                    var was = previousIndex.get(id);
                    var now = indexOf.get(id);
                    return was == null
                            || now == null
                            || !leads(now)
                            || previousSections == null
                            || !keys[now].equals(previousSections[was]);
                });
            }
        }
        estimate = guess;
        stale = true;
        line = reader == null ? -1 : index(reader);
        if (line >= 0 && !Double.isNaN(lineWas)) {
            var moved = tops()[line] - lineWas;
            if (moved != 0) {
                inserted += moved;
                correcting = true;
            }
        }
    }

    /// Where every row begins, with the list's height last.
    public double[] tops() {
        if (stale) {
            if (tops.length != ids.length + 1) {
                tops = new double[ids.length + 1];
            }
            var at = 0.0;
            for (var i = 0; i < ids.length; i++) {
                tops[i] = at;
                var measured = heights.get(ids[i]);
                at += (measured == null ? estimate : measured) + leadOf(i);
            }
            tops[ids.length] = at;
            stale = false;
        }
        return tops;
    }

    public String id(int index) {
        return ids[index];
    }

    public int index(String id) {
        var found = indexOf.get(id);
        return found == null ? -1 : found;
    }

    /// The first row built, clamped to the model.
    public int first() {
        return Math.min(first, ids.length);
    }

    /// One past the last row built, clamped to the model.
    public int last() {
        return Math.max(first(), Math.min(last, ids.length));
    }

    /// Whether the item at `index` begins a section, so its block begins with
    /// the section's header.
    public boolean leads(int index) {
        var keys = sections;
        return keys != null && index < keys.length && (index == 0 || !keys[index].equals(keys[index - 1]));
    }

    /// Whether the list has sections.
    public boolean sectioned() {
        return sections != null;
    }

    /// The section key of the item at `index`.
    public String sectionOf(int index) {
        return Objects.requireNonNull(sections, "a list with no sections")[index];
    }

    /// How tall the header at the top of `index`'s block is counted: zero for
    /// an item that begins no section.
    public double leadOf(int index) {
        if (!leads(index)) {
            return 0;
        }
        var measured = leads.get(ids[index]);
        if (measured != null) {
            return measured;
        }
        return Double.isNaN(leadEstimate) ? estimate : leadEstimate;
    }

    /// The first item of the section `index` is in.
    public int sectionStart(int index) {
        var next = after(index);
        return next == 0 ? 0 : starts[next - 1];
    }

    /// The first item of the section after `index`'s, or -1 for the last.
    public int nextSectionStart(int index) {
        var next = after(index);
        return next == starts.length ? -1 : starts[next];
    }

    private int after(int index) {
        var found = Arrays.binarySearch(starts, index);
        return found >= 0 ? found + 1 : ~found;
    }

    /// The block whose top is the last at or above `y`, below the list's top.
    public int blockAt(double y) {
        return ids.length == 0 ? -1 : rowAt(tops(), y);
    }

    /// Takes the height the header of `id`'s section came out as, and answers how
    /// far the reader's line moved because of it, as [#measured] does for a row.
    public double measuredLead(String id, double height) {
        var at = index(id);
        if (at < 0 || !leads(at)) {
            return 0;
        }
        var was = leadOf(at);
        var guess = Double.isNaN(leadEstimate) ? estimate : leadEstimate;
        leads.put(id, height);
        leadEstimate = height;
        var delta = moved(id, height, was);
        if (Math.abs(height - guess) >= STILL && leads.size() < starts.length) {
            stale = true;
            var line = reader == null ? -1 : index(reader);
            for (var start : starts) {
                if (start >= line) {
                    break;
                }
                if (!leads.containsKey(ids[start])) {
                    delta += moved(ids[start], height, guess);
                }
            }
        }
        return delta;
    }

    /// Takes a row's height, and answers how far the reader's line moved because
    /// of it — zero unless the row is above that line and changed.
    public double measured(String id, double height) {
        var known = heights.put(id, height);
        var was = known == null ? estimate : known;
        return moved(id, height, was);
    }

    /// The correction for a block whose height went from `was` to `height`.
    private double moved(String id, double height, double was) {
        if (Math.abs(height - was) < STILL) {
            return 0;
        }
        stale = true;
        var at = indexOf.get(id);
        var line = reader == null ? null : indexOf.get(reader);
        if (at == null || line == null || at >= line) {
            return 0;
        }
        correcting = true;
        corrected += height - was;
        return height - was;
    }

    /// Forgets the heights measured at another width, apart from the rows built
    /// now, which the frame that changed the width has just measured again — and
    /// answers how far that moved the reader's line.
    public double widthIs(double value) {
        if (Double.isNaN(width) || Math.abs(value - width) < STILL) {
            width = value;
            return 0;
        }
        width = value;
        var line = reader == null ? -1 : index(reader);
        var moved = 0.0;
        for (var i = 0; i < ids.length; i++) {
            if (i >= first() && i < last()) {
                continue;
            }
            var forgotten = heights.remove(ids[i]);
            if (forgotten != null && i < line) {
                moved += estimate - forgotten;
            }
            // A header wraps too, so its height at another width is as stale.
            var lead = leads.remove(ids[i]);
            if (lead != null && i < line) {
                moved += leadOf(i) - lead;
            }
        }
        stale = true;
        if (moved != 0) {
            correcting = true;
            corrected += moved;
        }
        return moved;
    }

    /// The window a viewport `height` tall needs when its top edge is `above`
    /// pixels below the list's top — with `reaching` kept inside it when it is
    /// not negative. True when it changed.
    ///
    /// `above` is where the viewport **was painted**, and a viewport about to
    /// follow a correction is about to be somewhere else: the corrections handed
    /// out since the last fit, and an insertion above the line when the viewport
    /// preserves its line, are added before anything is read. Without that, a
    /// page of history prepended above would fit the window to the rows that
    /// slid under the old offset for one frame — and the row the viewport keeps
    /// its line by would not be built on the frame it needs to be.
    public boolean fit(double above, double height, int reaching, boolean preserving) {
        var at = tops();
        var count = ids.length;
        var ahead = corrected + (preserving ? inserted : 0);
        corrected = 0;
        inserted = 0;
        if (count == 0) {
            return false;
        }
        above += ahead;
        if (!correcting) {
            var line = rowAt(at, Math.max(0, above));
            if (at[line] < above && line + 1 < count) {
                line++;
            }
            reader = ids[line];
        }
        correcting = false;
        var from = Math.max(0, rowAt(at, Math.max(0, above)) - OVERSCAN);
        var to = Math.min(count, rowAt(at, Math.max(0, above + height)) + 1 + OVERSCAN);
        if (reaching >= 0) {
            from = Math.min(from, reaching);
            to = Math.max(to, reaching + 1);
        }
        if (from == first && to == last) {
            return false;
        }
        first = from;
        last = to;
        return true;
    }

    /// Moves the window to start at `index`, with enough rows below it for a
    /// viewport `height` tall, and makes it the reader's row: the list is about
    /// to scroll it to the top edge, and it is the line that has to stay put
    /// while the rows around it are measured.
    public void jumpTo(int index, double height) {
        first = index;
        last = Math.min(ids.length, index + (int) Math.ceil(height / estimate) + 1 + OVERSCAN);
        reader = ids[index];
        correcting = true;
    }

    /// Whether the row for `id` has been measured.
    public boolean isMeasured(String id) {
        return heights.containsKey(id);
    }

    /// The last row that begins at or above `y`.
    private static int rowAt(double[] at, double y) {
        var low = 0;
        var high = at.length - 2;
        while (low < high) {
            var mid = (low + high + 1) >>> 1;
            if (at[mid] <= y) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }
}
