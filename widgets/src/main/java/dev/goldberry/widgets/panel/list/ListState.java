package dev.goldberry.widgets.panel.list;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Host;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.affix.Affix;
import dev.goldberry.widgets.core.scroll.ScrollScope;
import dev.goldberry.widgets.panel.list.measure.BuiltRuns;
import dev.goldberry.widgets.panel.list.measure.MeasuredRow;
import dev.goldberry.widgets.panel.list.measure.MeasuredWindow;
import dev.goldberry.widgets.panel.list.rows.ListBox;
import dev.goldberry.widgets.panel.list.rows.ListRow;
import dev.goldberry.widgets.panel.list.rows.ListSection;
import dev.goldberry.widgets.panel.list.rows.ListSectionHeader;

/// The two things a list remembers, and neither is its value.
///
/// The selection is the application's: data flows down and events flow up, so
/// the list never writes the value it shows. What is kept here is the
/// **anchor** a `Shift` range runs from and the **typeahead** in progress. Both
/// are facts about what the user did a moment ago rather than about the model,
/// which is exactly what a widget's state is for.
///
/// Unlike [dev.goldberry.widgets.panel.tree.Tree], there is no
/// flattened list to keep: a list's rows *are* its items, in order, so every
/// handler reads `widget().items()` and there is no second copy to fall out of
/// step with the one on screen.
final class ListState<T> extends State<ListView<T>> {

    /// The window, for the keyboard moves that land on another row — captured in
    /// `build`, which is the only place a widget is handed one.
    private @Nullable Host host;

    /// How long a typeahead lasts before the next letter starts a new one.
    ///
    /// A second, which is `select`'s figure and `tree`'s and the interval every
    /// desktop list uses: long enough to type "no" and reach Norway
    /// rather than Oman, short enough that coming back a moment later starts
    /// again.
    private static final long TYPEAHEAD_MILLIS = 1000;

    /// The typeahead so far, and when it was last added to.
    private String typed = "";
    private long typedAt;

    /// The row a `Shift` range runs **from** — the last one chosen without it.
    ///
    /// State, because it is exactly what a modifier cannot carry: `Shift` says
    /// "through to here" and the *here it started from* is a fact about what the
    /// user did two gestures ago. Kept as an id, and allowed to go stale — a row
    /// that has left the model simply fails to be found and the range starts at
    /// the pressed row, which is what a reader who has re-sorted the model
    /// underneath their own selection means anyway.
    private @Nullable String anchor;

    /// How many rows beyond each edge of the viewport are built anyway.
    ///
    /// [Located] reports **last frame's** geometry, so a wheel that travels
    /// half a viewport between two frames would show a band of nothing for one of
    /// them. Four rows is the cheapest insurance against that — 128 logical pixels
    /// at the default height, which is more than a detent moves — and it costs
    /// eight built rows on a list of any size.
    private static final int OVERSCAN = 4;

    /// What the first frame builds, before anything has been laid out.
    ///
    /// A guess, and it has to be one: the window is computed from a painted
    /// rectangle and the first frame is what *produces* that rectangle. The
    /// spacers make the guess harmless — the column's total height is right from
    /// the first frame however few rows are in it, so nothing jumps when the
    /// second frame corrects the window.
    private static final int FIRST_GUESS = 40;

    /// The half-open range of item indices currently built, `[first, last)`.
    private int first;
    private int last = FIRST_GUESS;

    /// `--gb-list-row-height`'s default, in logical pixels — the regular
    /// density's, and what a list gets when nothing has styled its tree.
    private static final double ROW_HEIGHT = 32;

    /// The token that overrides it.
    private static final String ROW_HEIGHT_TOKEN = "--gb-list-row-height";

    /// How tall a row is, as the last build resolved it.
    ///
    /// Held rather than read from the widget because
    /// [ListView#rowHeightFromToken()] is an instruction to go and ask rather
    /// than a height, and `located` runs where there is nothing to ask.
    private double rowHeight;

    @Override
    public Widget build(BuildContext context) {
        host = context.host().orElse(null);
        var list = widget();
        // **Nothing is an answer in a `NONE` list**, which is a rule about the
        // selection rather than about any one item -- so it is asked once here
        // rather than per row.
        var selectable = list.selection() != Selection.NONE && list.onSelect() != null;
        var typeahead = list.text() != null;
        var items = list.items();
        // Resolved here and **banked**, because `located` needs the same number
        // and runs from the router with no context at all. Build runs
        // before `located` in every frame, so the banked value is never older
        // than the geometry it is measured against.
        var measuring = list.rowHeights();
        var pitch = list.rowHeightFromToken() ? context.token(ROW_HEIGHT_TOKEN, ROW_HEIGHT) : list.rowHeight();
        if (measuring == null && list.sections() != null && pitch > 0) {
            // A header makes the first row of each section a different height,
            // so a list in sections measures, with the one height as the guess.
            measuring = RowHeights.estimating(pitch);
        }
        if (measuring != null) {
            return buildMeasured(list, measuring, selectable, typeahead);
        }
        measured = null;
        rowHeight = pitch;
        var children = new ArrayList<Widget>();
        if (rowHeight <= 0) {
            var sections = list.sections();
            if (sections != null) {
                return new ListBox(builtSections(list, sections, selectable, typeahead), null, list.attributes());
            }
            for (var item : items) {
                children.add(row(list, item, list.identity().apply(item), selectable, typeahead, 0));
            }
            return new ListBox(children, null, list.attributes());
        }
        var from = Math.min(first, items.size());
        var to = Math.min(last, items.size());
        var at = 0;
        for (var run : BuiltRuns.of(from, to, items.size(), focusedIndex(), reaching)) {
            if (run.from() > at) {
                children.add(new ListBox.ListSpacer((run.from() - at) * rowHeight));
            }
            for (var index = run.from(); index < run.to(); index++) {
                var item = items.get(index);
                // The pitch the spacers are built from, so the row can say when
                // its own height is not that number -- which nothing else is in
                // a position to notice.
                //
                // On the **first** row of the window and zero on the rest.
                // Every row resolves the same height, so asking all of them
                // would be twenty identical answers per frame -- and the check
                // has to be able to tell one frame from the next, which it
                // cannot do if a single frame reports twenty times.
                children.add(row(
                        list, item, list.identity().apply(item), selectable, typeahead, index == from ? rowHeight : 0));
            }
            at = run.to();
        }
        if (at < items.size()) {
            children.add(new ListBox.ListSpacer((items.size() - at) * rowHeight));
        }
        return new ListBox(children, this::located, list.attributes());
    }

    /// Every row of a list that builds them all, in a [ListSection] per run of
    /// one section key, each headed by its header in an [Affix].
    private List<Widget> builtSections(
            ListView<T> list, ListSections<T> sections, boolean selectable, boolean typeahead) {
        var built = new ArrayList<Widget>();
        var rows = new ArrayList<Widget>();
        String current = null;
        for (var item : list.items()) {
            var key = Objects.requireNonNull(sections.sectionOf().apply(item), "a section key");
            if (!key.equals(current)) {
                if (current != null) {
                    built.add(new ListSection(current, List.copyOf(rows)));
                }
                current = key;
                rows.clear();
                rows.add(new Affix(
                        ListSectionHeader.inFlow(key, sections.header().apply(key), _ -> {})));
            }
            rows.add(row(list, item, list.identity().apply(item), selectable, typeahead, 0));
        }
        if (current != null) {
            built.add(new ListSection(current, List.copyOf(rows)));
        }
        return built;
    }

    /// One row, wired back to this list.
    private ListRow row(ListView<T> list, T item, String id, boolean selectable, boolean typeahead, double pitch) {
        return new ListRow(
                rowId(id),
                selectable,
                list.selected().contains(id),
                list.factory().apply(item),
                menuOf(item),
                modifiers -> select(id, modifiers),
                this::moveToEnd,
                direction -> step(id, direction),
                focused -> focusChanged(id, focused),
                typeahead ? text -> typeahead(id, text) : null,
                pitch);
    }

    /// The rows a list virtualized over [RowHeights] has measured and the window
    /// it builds, or null for every other list.
    private @Nullable MeasuredWindow measured;

    /// Where the frame last put a virtual list and what clipped it, for a reach
    /// or a step that has to scroll from there.
    private @Nullable LogicalRect lastSelf;

    private @Nullable LogicalRect lastClip;

    /// A list whose rows are not all one height: the window's rows, each saying
    /// what height it came out as, between two spacers that are the sums of the
    /// rows they stand for.
    private Widget buildMeasured(ListView<T> list, RowHeights heights, boolean selectable, boolean typeahead) {
        var window = measured;
        if (window == null) {
            window = new MeasuredWindow();
            measured = window;
        }
        rowHeight = 0;
        var items = list.items();
        var sections = list.sections();
        window.sync(items, list.identity(), heights.estimate(), sections == null ? null : sections.sectionOf());
        var tops = window.tops();
        var from = window.first();
        var to = window.last();
        var children = new ArrayList<Widget>();
        var focused = focusedId == null ? -1 : window.index(focusedId);
        var at = 0;
        for (var run : BuiltRuns.of(from, to, items.size(), focused)) {
            if (run.from() > at) {
                children.add(new ListBox.ListSpacer(tops[run.from()] - tops[at]));
            }
            for (var index = run.from(); index < run.to(); index++) {
                var id = window.id(index);
                if (sections != null && window.leads(index)) {
                    var key = window.sectionOf(index);
                    children.add(
                            ListSectionHeader.inFlow(key, sections.header().apply(key), height -> leadOf(id, height)));
                }
                children.add(new MeasuredRow(
                        row(list, items.get(index), id, selectable, typeahead, 0), height -> heightOf(id, height)));
            }
            at = run.to();
        }
        if (at < items.size()) {
            children.add(new ListBox.ListSpacer(tops[items.size()] - tops[at]));
        }
        var pinned = pinnedKey;
        if (sections != null && pinned != null) {
            children.add(ListSectionHeader.pinnedAt(pinned, sections.header().apply(pinned), pinnedTop));
        }
        return new ListBox(children, this::locatedMeasured, list.attributes());
    }

    /// The section whose header is pinned over the viewport's top, or null when
    /// none is: no sections, or the top section's own header is in view.
    private @Nullable String pinnedKey;

    /// Where the pinned header sits below the list's top: the viewport's top
    /// edge, or higher while the next section's header pushes it out.
    private double pinnedTop;

    /// A section header came out `height` tall; counted into its first row's
    /// block, and followed as a row's height is.
    private void leadOf(String id, double height) {
        var window = measured;
        if (window == null) {
            return;
        }
        follow(window.measuredLead(id, height));
    }

    /// Which header is pinned, and where, for a viewport whose top edge is
    /// `above` below the list's top.
    ///
    /// The section is the one the block at the top edge is in. Its header is
    /// pinned once it has scrolled above the edge, and never lower than the
    /// next section's header less its own height, so the next one pushes it
    /// out rather than sliding over it.
    private void pin(MeasuredWindow window, double above) {
        String key = null;
        var top = 0.0;
        if (window.sectioned() && above > 0) {
            var block = window.blockAt(above);
            if (block >= 0) {
                var start = window.sectionStart(block);
                var tops = window.tops();
                if (tops[start] < above - PIN_SLACK) {
                    key = window.sectionOf(start);
                    top = above;
                    var next = window.nextSectionStart(start);
                    if (next >= 0) {
                        top = Math.min(top, tops[next] - window.leadOf(start));
                    }
                }
            }
        }
        if (Objects.equals(key, pinnedKey) && Math.abs(top - pinnedTop) < PIN_SLACK) {
            return;
        }
        var nextKey = key;
        var nextTop = top;
        setState(() -> {
            pinnedKey = nextKey;
            pinnedTop = nextTop;
        });
    }

    /// Below half a logical pixel a header has not moved.
    private static final double PIN_SLACK = 0.5;

    /// A row came out `height` tall. Remembered, and when the row is above the
    /// reader's line, the enclosing `scroll` is moved by the difference so the
    /// line stays where it was drawn.
    private void heightOf(String id, double height) {
        var window = measured;
        if (window == null) {
            return;
        }
        follow(window.measured(id, height));
    }

    /// Moves the enclosing `scroll` by `dy` without moving what is on screen —
    /// unless that `scroll` keeps its reader's line itself, in which case it has
    /// already seen the move and a second correction would count it twice.
    private void follow(double dy) {
        if (dy == 0 || !isMounted()) {
            return;
        }
        ScrollScope.enclosing(context())
                .filter(scope -> !scope.preservesOnPrepend())
                .ifPresent(scope -> scope.shift(0, dy));
    }

    /// [#located]'s twin for a measured list: the same two rectangles, read
    /// through where each row begins rather than through one pitch.
    private void locatedMeasured(LogicalRect self, LogicalRect clip) {
        var window = measured;
        if (window == null || widget().items().isEmpty()) {
            return;
        }
        lastSelf = self;
        lastClip = clip;
        follow(window.widthIs(self.size().width()));
        var preserving = ScrollScope.enclosing(context())
                .map(ScrollScope::preservesOnPrepend)
                .orElse(false);
        if (window.fit(clip.top() - self.top(), clip.size().height(), reaching, preserving)) {
            setState(() -> {});
        }
        pin(window, clip.top() - self.top());
        revealMeasured(window);
    }

    /// Brings [#revealing] whole into view once its height is known.
    private void revealMeasured(MeasuredWindow window) {
        var shown = revealing;
        if (shown == null || !window.isMeasured(shown)) {
            return;
        }
        revealing = null;
        var index = window.index(shown);
        if (index >= 0) {
            var tops = window.tops();
            revealSpan(tops[index], tops[index + 1]);
        }
    }

    /// Scrolls the enclosing `scroll` the least it can to show the part of the
    /// list from `top` to `bottom`, measured from the list's own top, at once.
    ///
    /// A nudge rather than a reveal, which glides: a held arrow key steps a row
    /// per repeat, and a glide restarted on every one never arrives.
    private void revealSpan(double top, double bottom) {
        var self = lastSelf;
        var clip = lastClip;
        if (self == null || clip == null || !isMounted()) {
            return;
        }
        var dy = distance(
                self.top() + top,
                self.top() + bottom,
                clip.top(),
                clip.top() + clip.size().height());
        if (dy != 0) {
            ScrollScope.enclosing(context()).ifPresent(viewport -> viewport.nudge(0, dy));
        }
    }

    /// The same for a list that builds every row, whose rows are where the frame
    /// painted them and nowhere this state could compute.
    private void revealBuilt(String id) {
        if (host == null) {
            return;
        }
        host.anchor(rowId(id)).ifPresent(region -> {
            var clip = region.clip();
            if (clip.isNone() || !(region.owner() instanceof Element element)) {
                return;
            }
            var painted = region.painted();
            var dy = distance(
                    painted.top(), painted.top() + painted.size().height(), clip.top(), clip.top() + clip.height());
            if (dy != 0) {
                ScrollScope.enclosing(element).ifPresent(viewport -> viewport.nudge(0, dy));
            }
        });
    }

    /// The row a reach scrolled to, until it has been measured and can be shown
    /// whole; null otherwise.
    ///
    /// A reach puts the row's top where its estimate said it was, which is right
    /// for the top and says nothing about the bottom: the last row of the model,
    /// put at the bottom edge at an estimate of 64 and measured at 120, would
    /// hang 56 pixels below the viewport. So once its height is known it is
    /// brought the rest of the way, by the least that shows all of it.
    private @Nullable String revealing;

    /// How far `near`..`far` has to move to lie inside `clipNear`..`clipFar` —
    /// the least it can, with the near edge winning for a row taller than the
    /// viewport, which is a reveal's rule everywhere in the toolkit.
    private static double distance(double near, double far, double clipNear, double clipFar) {
        if (near < clipNear) {
            return near - clipNear;
        }
        if (far > clipFar) {
            return Math.min(far - clipFar, near - clipNear);
        }
        return 0;
    }

    /// Told where the frame put the list and what clips it — the whole of the
    /// virtualization, and it is two divisions.
    ///
    /// `self.top()` is where the list has been **scrolled to** rather than where
    /// it was laid out, so the distance from it down to the clip's top is exactly
    /// how far into the model the viewport has reached.
    ///
    /// It changes what is *built* and never what this node *measures*, which is
    /// what keeps it from oscillating: the spacers absorb every row the window
    /// leaves out, so the rectangle reported by the next frame is the one that
    /// produced this window.
    private void located(LogicalRect self, LogicalRect clip) {
        lastSelf = self;
        lastClip = clip;
        var list = widget();
        var height = rowHeight;
        if (height <= 0 || list.items().isEmpty()) {
            return;
        }
        var above = clip.top() - self.top();
        var wantedFirst = (int) Math.max(0, Math.floor(above / height) - OVERSCAN);
        var visible = (int) Math.ceil(clip.size().height() / height) + 1 + 2 * OVERSCAN;
        var wantedLast = Math.min(list.items().size(), wantedFirst + visible);
        if (wantedFirst == first && wantedLast == last) {
            return;
        }
        var nextFirst = wantedFirst;
        var nextLast = wantedLast;
        setState(() -> {
            first = nextFirst;
            last = nextLast;
        });
    }

    /// The index the keyboard is on its way to, or -1.
    ///
    /// **The one thing virtualization breaks and has to put back.** `Home`, `End`
    /// and the typeahead all move the focus by *name* through `host.focus`,
    /// and a name resolves against the element tree — so a virtual
    /// list asked for its last row was asking for a row that does not exist, and
    /// `End` did nothing at all.
    ///
    /// So the move is two steps: build the row, then focus it. This holds the
    /// index between them, and the build pins it ([BuiltRuns]) so that a frame
    /// arriving in the middle cannot take it away again. The measured list's
    /// window widens to it instead, in [MeasuredWindow#fit].
    private int reaching = -1;

    // A rebuild can put a different row at the same index before the timer fires.
    private long focusAttempt;

    /// How many turns of the loop a reach will wait for its row to be built.
    ///
    /// **Two, and it is a retry rather than a delay**, because the order is not
    /// guaranteed: the frame loop fires its timers *after* the platform pump, and
    /// whether the repaint a `setState` asked for was drawn inside that pump or is
    /// still queued depends on the pacer. So the reach asks, and asks again if the
    /// tree has not caught up — which is decidable, because
    /// [dev.goldberry.Host#focus] answers whether it found
    /// anything.
    ///
    /// Bounded, so an id that names no row at all costs two turns and stops rather
    /// than re-arming a timer for the life of the window.
    private static final int REACH_ATTEMPTS = 2;

    /// Focuses the row for `id`, building it first when it is outside the window.
    ///
    /// The cheap path is the common one: a row already in the window is focused
    /// on the spot, which is what every arrow key does. Only a jump to a row the
    /// window does not hold — `End` on ten thousand, or a typeahead reaching the
    /// far end — has to widen the window and wait for the rebuild.
    private void reach(String id) {
        reaching = -1;
        if (host == null) {
            return;
        }
        var window = measured;
        if (window != null) {
            // By the window's own index rather than a walk over the model.
            reachMeasured(window, id, window.index(id));
            return;
        }
        if (rowHeight <= 0) {
            host.focus(rowId(id), true);
            revealBuilt(id);
            return;
        }
        var index = id.equals(focusedId) ? focusedIndex() : indexOf(id);
        if (index < 0) {
            return;
        }
        if ((index >= first && index < last) || index == focusedIndex()) {
            host.focus(rowId(id), true);
            revealSpan(index * rowHeight, (index + 1) * rowHeight);
            return;
        }
        // Pinned rather than reached by widening the window, which from the top
        // of ten thousand rows to the last would build all of them for a frame.
        // Where the row is does not wait for it to be built: it is `index`
        // pitches down, so the viewport moves now and the window follows it.
        reaching = index;
        setState(() -> {});
        revealSpan(index * rowHeight, (index + 1) * rowHeight);
        reachAgain(id, REACH_ATTEMPTS);
    }

    /// [#reach] for a measured list, which **scrolls** to the row as well.
    ///
    /// The fixed-height path widens its window to take in the row; here that
    /// would build every row between the viewport and the one reached, which on
    /// a long timeline is the whole model. So the window moves to the row
    /// instead, and the enclosing `scroll` is moved to put the row's top at its
    /// top edge — where the row begins is known, measured or estimated, without
    /// building anything above it. The row is the reader's line from then on, so
    /// the rows built above it as the window settles move the viewport and not
    /// the row.
    private void reachMeasured(MeasuredWindow window, String id, int index) {
        var focusing = Objects.requireNonNull(host, "reach() goes on only with a host");
        if (index < 0) {
            return;
        }
        if ((index >= window.first() && index < window.last()) || id.equals(focusedId)) {
            focusing.focus(rowId(id), true);
            revealing = id;
            revealMeasured(window);
            return;
        }
        var self = lastSelf;
        var clip = lastClip;
        var tops = window.tops();
        var viewport = clip == null ? 0 : clip.size().height();
        reaching = index;
        revealing = id;
        setState(() -> window.jumpTo(index, viewport));
        if (self != null && clip != null && isMounted()) {
            var dy = self.top() + tops[index] - clip.top();
            ScrollScope.enclosing(context()).ifPresent(scope -> scope.nudge(0, dy));
        }
        reachAgain(id, REACH_ATTEMPTS);
    }

    /// One attempt at the focus, with the ones that are left.
    ///
    /// Releases [#reaching] as soon as the focus lands or the attempts run out —
    /// holding it would pin a row nobody is looking at in the window for ever.
    private void reachAgain(String id, int attemptsLeft) {
        var window = Objects.requireNonNull(host, "reach() goes on only with a host");
        var attempt = ++focusAttempt;
        window.after(Duration.ZERO, () -> {
            if (!isMounted() || reaching < 0 || attempt != focusAttempt) {
                return;
            }
            if (window.focus(rowId(id), true) || attemptsLeft <= 1) {
                reaching = -1;
                return;
            }
            reachAgain(id, attemptsLeft - 1);
        });
    }

    /// `Up` and `Down`: the row before or after `id`, wrapping at the ends as the
    /// scope's roving did.
    private void step(String id, int direction) {
        var items = widget().items();
        if (items.isEmpty() || host == null) {
            return;
        }
        var window = measured;
        int here;
        if (window != null) {
            here = window.index(id);
        } else {
            here = id.equals(focusedId) ? focusedIndex() : indexOf(id);
        }
        if (here < 0) {
            return;
        }
        var next = Math.floorMod(here + direction, items.size());
        reach(window != null ? window.id(next) : widget().identity().apply(items.get(next)));
    }

    /// The identity of the row the keyboard is on, while it is on one of this
    /// list's rows, and null otherwise.
    ///
    /// **The one row a virtual list keeps however far it is scrolled from.** A
    /// wheel or a scrollbar can carry the focused row out of the window, and an
    /// unmounted row is one the router lets go of, so the next arrow key went
    /// nowhere. Pinned, it is built on its own between spacers ([BuiltRuns]):
    /// one row, not the rows between it and the viewport.
    private @Nullable String focusedId;

    /// Where [#focusedId] was last found in the model, or -1. A guess checked
    /// before it is used, so a model reordered underneath it costs one walk.
    private int focusedAt = -1;

    /// A row gained or lost the focus.
    private void focusChanged(String id, boolean focused) {
        if (focused) {
            reaching = -1;
            focusedId = id;
            focusedAt = -1;
        } else if (id.equals(focusedId)) {
            focusedId = null;
            focusedAt = -1;
        }
    }

    /// Where the focused row is in the model, or -1.
    private int focusedIndex() {
        var id = focusedId;
        if (id == null) {
            return -1;
        }
        var items = widget().items();
        var guess = focusedAt;
        if (guess < 0
                || guess >= items.size()
                || !widget().identity().apply(items.get(guess)).equals(id)) {
            guess = indexOf(id);
            focusedAt = guess;
        }
        return guess;
    }

    /// The item's context menu, as attributes on the row.
    ///
    /// [Attributes#NONE] when the item names none, which is also what a list with
    /// no `itemMenu` gives every row — an attributes object that says nothing is
    /// the same answer as no attributes, and one branch is cheaper to read than
    /// two.
    private Attributes menuOf(T item) {
        var itemMenu = widget().itemMenu();
        if (itemMenu == null) {
            return Attributes.NONE;
        }
        var named = itemMenu.apply(item);
        return named == null || named.isBlank() ? Attributes.NONE : Attributes.NONE.contextMenu(named);
    }

    /// A row's focus name, **scoped to its list**.
    ///
    /// `host.focus` takes a name that is global to the window, so
    /// two lists showing items with the same identity name the same rows.
    /// Prefixing with the list's own `id` tells them apart wherever the
    /// application gave one — which is the case a screen with two lists on it
    /// already has, because a stylesheet needs to tell them apart too.
    ///
    /// **Two unnamed lists are settled elsewhere**, by the router: a name is
    /// resolved inside the composite the keyboard is in before the window, and a
    /// `list` is a composite. So the prefix is no longer what keeps
    /// `End` in one list out of the other, and it stays for what it was always
    /// also doing — giving a row a name that means something from *outside* any
    /// list, to a stylesheet or to an application that wants to focus one.
    private String rowId(String itemId) {
        var attributes = widget().attributes();
        var own = attributes.key() instanceof ListBox.RowScope(var prefix) ? prefix : attributes.id();
        return (own == null ? "list" : own) + "-" + itemId;
    }

    /// `Home` and `End`: the first and last rows of the model.
    private void moveToEnd(int direction) {
        var items = widget().items();
        if (items.isEmpty() || host == null) {
            return;
        }
        var item = direction < 0 ? items.getFirst() : items.getLast();
        // Through #reach rather than straight to the host: on a virtual list the
        // last row is exactly the one that is not built.
        reach(widget().identity().apply(item));
    }

    /// Type-to-select, over the rows as they are on screen.
    ///
    /// The three cases are `select`'s and `tree`'s, and the middle one is why
    /// this is not a string concatenation: the **same letter again** asks for the
    /// next row beginning with it rather than searching for "dd". Wrapping,
    /// because the rows are a cycle to a reader pressing one key repeatedly.
    ///
    /// It moves the **focus** and does not select. A list reports what the user
    /// asked for and selects nothing itself, and typing is a way of
    /// getting somewhere rather than a way of choosing — `Enter` is still what
    /// chooses, which is the same split `select`'s open list draws.
    private void typeahead(String from, String text) {
        var items = widget().items();
        if (items.isEmpty() || host == null) {
            return;
        }
        var now = now();
        var stale = now - typedAt > TYPEAHEAD_MILLIS;
        typedAt = now;
        if (stale || (text.length() == 1 && typed.equals(text))) {
            typed = text;
        } else {
            typed = typed + text;
        }

        var here = indexOf(from);
        // A repeated single letter steps on from where the focus is; a longer
        // prefix starts from the current row, because "no" then "nor" must not
        // skip Norway for having matched it once already.
        var start = typed.length() == 1 ? here + 1 : Math.max(0, here);
        var match = matching(start);
        if (match == null && start > 0) {
            match = matching(0);
        }
        if (match != null && !match.equals(from)) {
            reach(match);
        }
    }

    /// Where an id sits in the model, or -1.
    private int indexOf(String id) {
        var items = widget().items();
        for (var i = 0; i < items.size(); i++) {
            if (widget().identity().apply(items.get(i)).equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /// The identity of the first item from `start` onwards whose text begins with
    /// what has been typed, or null.
    private @Nullable String matching(int start) {
        var list = widget();
        var wanted = typed.toLowerCase(Locale.ROOT);
        var items = list.items();
        var reading = Objects.requireNonNull(list.text(), "only a list with text has a typeahead");
        for (var i = Math.max(0, start); i < items.size(); i++) {
            var item = items.get(i);
            var text = reading.apply(item);
            if (text.toLowerCase(Locale.ROOT).startsWith(wanted)) {
                return list.identity().apply(item);
            }
        }
        return null;
    }

    /// Asks for a selection. It does **not** select — the value is the
    /// application's, and comes back down as the next `selected`.
    ///
    /// **What goes out is the whole set**, even in single-selection mode where it
    /// always holds one. A `Shift` range is computed over the rows, which only
    /// this class can see, so an id on its own would be an answer the application
    /// could not turn back into a selection. [ListView#selected(String, Consumer)]
    /// unwraps it again for the callers that have one value.
    private void select(String id, Modifiers modifiers) {
        var list = widget();
        if (list.onSelect() == null || list.selection() == Selection.NONE) {
            return;
        }
        if (list.selection() == Selection.SINGLE) {
            // Modifiers are ignored rather than refused: `Ctrl` and `Shift` mean
            // "and also" and "through to", and a control holding one row has
            // nothing to say to either. Reporting the row is the whole answer.
            anchor = id;
            list.onSelect().accept(java.util.Set.of(id));
            return;
        }
        var next = new LinkedHashSet<String>();
        if (modifiers.shift()) {
            // **Replaces rather than adds.** A shifted press is "the range from
            // there to here", and a reader who over-shoots presses `Shift` again
            // one row back and gets the range they meant -- which is only true if
            // the second press is not adding to the first. The anchor is
            // deliberately not moved, so a run of them sweeps from one end.
            next.addAll(rangeTo(id));
        } else if (modifiers.control()) {
            // The only way to take a row *out* of a selection, which is why the
            // toggle lives on `Ctrl` and not on a plain press.
            next.addAll(list.selected());
            if (!next.remove(id)) {
                next.add(id);
            }
            anchor = id;
        } else {
            next.add(id);
            anchor = id;
        }
        list.onSelect().accept(Collections.unmodifiableSet(next));
    }

    /// Every row from the anchor through `id`, in the order they are on screen.
    private List<String> rangeTo(String id) {
        var to = indexOf(id);
        if (to < 0) {
            return List.of();
        }
        var from = anchor == null ? to : indexOf(anchor);
        if (from < 0) {
            // The anchor has left the model. The pressed row is the range.
            from = to;
        }
        var items = widget().items();
        var out = new ArrayList<String>(Math.abs(to - from) + 1);
        for (var i = Math.min(from, to); i <= Math.max(from, to); i++) {
            out.add(widget().identity().apply(items.get(i)));
        }
        return out;
    }

    /// How long ago the previous keystroke arrived, on the window's clock.
    ///
    /// The **host's** and not `System.nanoTime()`, which is what this used to
    /// read. A typeahead measured against the real clock is the one behaviour in
    /// this catalog a test cannot drive: asserting that a gap longer than the
    /// window starts a fresh search meant sleeping for it and hoping, so nothing
    /// asserted it. Against a `Clock.virtual()` it is `advance(600)` and a
    /// keystroke.
    ///
    /// Falls back to the system clock when there is no host, which is a widget
    /// built and driven outside a window. Typeahead still works there; it is
    /// simply not drivable, and there is nothing else to read.
    private long now() {
        return (long)
                (host == null
                        ? dev.goldberry.motion.Clock.system().nowMillis()
                        : host.clock().nowMillis());
    }
}
