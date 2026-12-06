package dev.goldberry.markdown.view;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Host;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.handler.Located;
import dev.goldberry.input.handler.Measured;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.input.key.Key;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.core.scroll.ScrollAxis;
import dev.goldberry.widgets.core.scroll.ScrollScope;

/// Mounts a measured window over the document's top-level blocks.
record VirtualMarkdown(
        List<Widget> blocks,
        Attributes attributes,
        Widget overlay,
        BiConsumer<Integer, Integer> mounted,
        Actions actions)
        implements Widget.Stateful {

    VirtualMarkdown {
        blocks = List.copyOf(blocks);
    }

    @Override
    public State<?> createState() {
        return new Viewport();
    }

    static void tab(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED
                || event.key() != Key.TAB
                || event.modifiers().control()
                || event.modifiers().alt()
                || event.modifiers().meta()) {
            return;
        }
        var target = event.target();
        if (target == null) {
            return;
        }
        var viewport = target.findAncestorState(Viewport.class).orElse(null);
        if (viewport != null) {
            viewport.tab(event, target, false);
        } else if (!event.modifiers().shift()) {
            for (var child : target.children()) {
                if (child.state().orElse(null) instanceof Viewport content) {
                    content.tab(event, target, true);
                    return;
                }
            }
        }
    }

    static final class Actions {

        private final String prefix;
        private final int[] starts;

        Actions(String prefix, int[] starts) {
            this.prefix = prefix;
            this.starts = starts.clone();
        }

        int size() {
            return starts[starts.length - 1];
        }

        int firstAt(int block) {
            return starts[Math.min(block, starts.length - 1)];
        }

        int blockOf(int action) {
            var low = 0;
            var high = starts.length - 2;
            while (low < high) {
                var middle = (low + high + 1) >>> 1;
                if (starts[middle] <= action) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return low;
        }

        String id(int action) {
            return prefix + action;
        }

        int ordinal(@Nullable String id) {
            return id != null && id.startsWith(prefix) ? Integer.parseInt(id.substring(prefix.length())) : -1;
        }
    }

    private static final class Viewport extends State<VirtualMarkdown> {

        private static final double ESTIMATED_HEIGHT = 36;
        private static final double OVERSCAN = 160;
        private static final double STILL = 0.25;

        private int first;
        private int last = 24;
        private int focused = -1;
        private int pending = -1;
        private int reader;
        private int builtFirst = -1;
        private int builtLast = -1;
        private boolean repaintWindow;
        private double width;
        private double gap;
        private double inset;
        private double offset;
        private @Nullable LogicalRect lastClip;
        private final HashMap<Integer, LogicalRect> bounds = new HashMap<>();
        private List<Widget> measured = List.of();
        private double[] heights = {};
        private double[] tops = {0};
        private boolean stale = true;

        @Override
        public Widget build(BuildContext context) {
            var document = widget();
            var count = document.blocks().size();
            if (count != heights.length) {
                var previous = heights.length;
                heights = Arrays.copyOf(heights, count);
                if (count > previous) {
                    Arrays.fill(heights, previous, count, ESTIMATED_HEIGHT);
                }
                tops = new double[count + 1];
                stale = true;
                if (count > 0 && first >= count) {
                    first = Math.max(0, count - 24);
                    last = count;
                }
                if (focused >= count) {
                    focused = -1;
                }
            }
            var updated = document.blocks();
            if (updated != measured) {
                for (int index = 0; index < Math.min(updated.size(), measured.size()); index++) {
                    // A kept element reports only changed bounds, so keep its last height until then.
                    if ((index < builtFirst || index >= builtLast)
                            && index != focused
                            && updated.get(index) != measured.get(index)) {
                        heights[index] = ESTIMATED_HEIGHT;
                    }
                }
                measured = updated;
                stale = true;
                pending = -1;
            }
            positions();
            var from = Math.min(first, count);
            var to = Math.max(from, Math.min(last, count));
            repaintWindow |= from != builtFirst || to != builtLast;
            builtFirst = from;
            builtLast = to;
            document.mounted().accept(from, to);
            var children = new ArrayList<Widget>(to - from + 8);
            children.add(document.overlay());
            var reaching = pending < 0 ? -1 : document.actions().blockOf(pending);
            bounds.keySet().removeIf(index -> (index < from || index >= to) && index != focused && index != reaching);
            var extra = new int[] {focused, reaching};
            Arrays.sort(extra);
            var at = 0;
            for (var index : extra) {
                if (index >= at && index < from) {
                    add(children, at, index);
                    at = index + 1;
                }
            }
            if (at < from) {
                children.add(spacer(at, from));
            }
            for (var index = from; index < to; index++) {
                children.add(new Cell(index, document.blocks().get(index), this));
            }
            at = to;
            for (var index : extra) {
                if (index >= at && index < count) {
                    add(children, at, index);
                    at = index + 1;
                }
            }
            if (at < count) {
                children.add(spacer(at, count));
            }
            return new Page(List.copyOf(children), document.attributes(), this);
        }

        private void add(List<Widget> children, int from, int index) {
            if (from < index) {
                children.add(spacer(from, index));
            }
            children.add(new Cell(index, widget().blocks().get(index), this));
        }

        private Spacer spacer(int from, int to) {
            return new Spacer(Math.max(0, tops[to] - tops[from] - gap));
        }

        private void positions() {
            if (!stale) {
                return;
            }
            for (var index = 0; index < heights.length; index++) {
                tops[index + 1] = tops[index] + heights[index] + gap;
            }
            stale = false;
        }

        private int blockAt(double y) {
            var low = 0;
            var high = heights.length - 1;
            while (low < high) {
                var middle = (low + high + 1) >>> 1;
                if (tops[middle] <= y) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return low;
        }

        private void styled(ComputedStyle style) {
            var nextGap = Length.resolve(style.rowGap(), 0);
            inset = Length.resolve(style.padding().top(), (float) width)
                    + style.decoration().border().top().width();
            if (Math.abs(nextGap - gap) >= STILL) {
                gap = nextGap;
                stale = true;
                setState(() -> {});
            }
        }

        private void measured(int index, double height) {
            var change = height - heights[index];
            if (Math.abs(change) >= STILL) {
                heights[index] = height;
                stale = true;
                setState(() -> {});
            }
        }

        private void located(LogicalRect self, LogicalRect clip) {
            if (heights.length == 0) {
                ScrollScope.enclosing(context()).ifPresent(scope -> scope.shift(0, 0));
                return;
            }
            lastClip = clip;
            var above = clip.top() - self.top() - inset;
            var viewport = clip.size().height();
            var previousReader = blockAt(Math.max(0, above));
            var previousTop = tops[previousReader];
            var previousTotal = tops[heights.length];
            var newWidth = self.size().width();
            if (Math.abs(newWidth - width) >= STILL) {
                if (width > 0) {
                    for (int index = 0; index < heights.length; index++) {
                        if (!bounds.containsKey(index)) {
                            heights[index] = ESTIMATED_HEIGHT;
                        }
                    }
                    stale = true;
                    setState(() -> {});
                }
                width = newWidth;
            }
            positions();
            var requestedEnd = above > 0 && above + viewport >= previousTotal - gap - STILL;
            var shift = requestedEnd ? tops[heights.length] - previousTotal : tops[previousReader] - previousTop;
            ScrollScope.enclosing(context()).ifPresent(scope -> scope.shift(0, shift));
            offset = Math.clamp(above + shift, 0, Math.max(0, tops[heights.length] - gap - viewport));
            reader = blockAt(offset);
            var from = blockAt(Math.max(0, offset - OVERSCAN));
            var to = blockAt(offset + viewport + OVERSCAN) + 1;
            if (from != first || to != last) {
                setState(() -> {
                    first = from;
                    last = to;
                });
            }
        }

        private void focusChanged(int index, boolean within, boolean fromKeyboard) {
            if (within) {
                focused = index;
                if (fromKeyboard && pending < 0 && lastClip != null) {
                    var row = bounds.get(index);
                    if (row != null) {
                        reveal(row, lastClip);
                    }
                }
            } else if (focused == index) {
                focused = -1;
                setState(() -> {});
            }
        }

        private void tab(KeyEvent event, Element target, boolean fromDocument) {
            var actions = widget().actions();
            if (actions.size() == 0) {
                return;
            }
            var backwards = event.modifiers().shift();
            var ordinal = actions.ordinal(target.id());
            int action;
            if (fromDocument) {
                action = actions.firstAt(reader);
            } else if (ordinal >= 0) {
                action = ordinal + (backwards ? -1 : 1);
            } else if (focused >= 0) {
                action = backwards ? actions.firstAt(focused) - 1 : actions.firstAt(focused + 1);
            } else {
                return;
            }
            if (action < 0 || action >= actions.size()) {
                return;
            }
            var index = actions.blockOf(action);
            var inWindow = index >= builtFirst && index < builtLast;
            if (inWindow && (fromDocument || (focused >= builtFirst && focused < builtLast))) {
                return;
            }
            var host = context().host().orElse(null);
            if (host == null || lastClip == null) {
                return;
            }
            if (inWindow) {
                if (!focus(host, action, lastClip)) {
                    return;
                }
            } else {
                pending = action;
                setState(() -> {});
                ScrollScope.enclosing(context()).ifPresent(scope -> scope.nudge(0, tops[index] - offset));
            }
            event.consume();
        }

        private void cellLocated(int index, LogicalRect self, LogicalRect clip) {
            bounds.put(index, self);
            if (repaintWindow) {
                repaintWindow = false;
                context().host().ifPresent(Host::repaint);
            }
            if (pending >= 0 && widget().actions().blockOf(pending) == index) {
                var action = pending;
                context().host().ifPresent(host -> focus(host, action, clip));
                pending = -1;
                setState(() -> {});
            }
        }

        private boolean focus(Host host, int action, LogicalRect clip) {
            var id = widget().actions().id(action);
            if (!host.focus(id, true)) {
                return false;
            }
            host.anchor(id).ifPresent(region -> reveal(region.painted(), clip));
            return true;
        }

        private void reveal(LogicalRect target, LogicalRect clip) {
            ScrollScope.enclosing(context()).ifPresent(scope -> scope.reveal(target, clip, ScrollAxis.VERTICAL));
        }
    }

    private record Page(List<Widget> children, Attributes attributes, Viewport viewport)
            implements Widget.Leaf, Styled, Paints, Located, Attributed<Page> {

        @Override
        public Page withAttributes(Attributes value) {
            return new Page(children, value, viewport);
        }

        @Override
        public String cssType() {
            return "column";
        }

        @Override
        public @Nullable String id() {
            return attributes.id();
        }

        @Override
        public Set<String> classes() {
            return attributes.classes();
        }

        @Override
        public @Nullable Object key() {
            return attributes.key();
        }

        @Override
        public void located(LogicalRect self, LogicalRect clip) {
            viewport.located(self, clip);
        }

        @Override
        public Box render(ComputedStyle style, List<Box> boxes, Context context) {
            viewport.styled(style);
            return Box.of().style(style).direction(FlexDirection.COLUMN).children(boxes.toArray(Box[]::new));
        }
    }

    private record Cell(int index, Widget block, Viewport viewport)
            implements Widget.Leaf, Paints, Measured, Located, Handles {

        @Override
        public Object key() {
            return index;
        }

        @Override
        public List<Widget> children() {
            return List.of(block);
        }

        @Override
        public void measured(Extent bounds, Extent part) {
            viewport.measured(index, bounds.height());
        }

        @Override
        public void located(LogicalRect self, LogicalRect clip) {
            viewport.cellLocated(index, self, clip);
        }

        @Override
        public void onFocusWithin(boolean within, boolean fromKeyboard) {
            viewport.focusChanged(index, within, fromKeyboard);
        }

        @Override
        public Box render(ComputedStyle style, List<Box> boxes, Context context) {
            return Box.of().direction(FlexDirection.COLUMN).children(boxes.toArray(Box[]::new));
        }
    }

    private record Spacer(double height) implements Widget.Leaf, Paints {

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of().size(Length.UNDEFINED, Length.points((float) height));
        }
    }
}
