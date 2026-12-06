package dev.goldberry.html.litehtml;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.html.litehtml.RetainedDocument.Node;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.handler.Measured;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.input.key.Key;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Overflow;
import dev.goldberry.layout.Position;
import dev.goldberry.layout.Presence.PointerEvents;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Path;
import dev.goldberry.paint.stroke.Stroke;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;

/// Projects the rehearsal's raster and measures the pane that contains it.
record DocumentView(
        @Nullable Snapshot snapshot, Consumer<Extent> measure, Consumer<LogicalPoint> pointer, Consumer<Node> activate)
        implements Widget.Stateless {

    @Override
    public Widget build(BuildContext context) {
        var children = new HashMap<String, List<Node>>();
        if (snapshot != null) {
            for (var node : snapshot.nodes()) {
                children.computeIfAbsent(node.parentId(), _ -> new ArrayList<>())
                        .add(node);
            }
        }
        return new Page(snapshot, project(children, ""), measure, pointer);
    }

    private List<Widget> project(Map<String, List<Node>> children, String parent) {
        return children.getOrDefault(parent, List.of()).stream()
                .<Widget>map(node -> switch (node.role()) {
                    case "link" -> new Link(node, bounds(node.regions()), project(children, node.id()), activate);
                    case "heading" -> new SemanticNode(node, Role.TEXT, project(children, node.id()));
                    default -> new SemanticNode(node, Role.GROUP, project(children, node.id()));
                })
                .toList();
    }

    private record Page(
            @Nullable Snapshot snapshot,
            List<Widget> children,
            Consumer<Extent> measure,
            Consumer<LogicalPoint> pointer)
            implements Widget.Leaf, Paints, Styled, Handles, Measured {

        @Override
        public void measured(Extent bounds, Extent part) {
            measure.accept(bounds);
        }

        @Override
        public void onPointer(PointerEvent event) {
            if (snapshot == null || event.kind() != PointerEvent.Kind.CLICKED) {
                return;
            }
            pointer.accept(new LogicalPoint(event.local().x(), event.local().y()));
            event.consume();
        }

        @Override
        public Box render(ComputedStyle style, List<Box> boxes, Context context) {
            var box = Box.of()
                    .style(style)
                    .size(Length.percent(100), Length.percent(100))
                    .overflow(Overflow.HIDDEN)
                    .children(boxes.toArray(Box[]::new));
            return snapshot == null ? box : box.painting((frame, _) -> frame.drawImage(snapshot.image(), 0, 0));
        }
    }

    private record SemanticNode(Node node, Role role, List<Widget> children)
            implements Widget.Leaf, Styled, Paints, Semantics {

        @Override
        public String id() {
            return node.id();
        }

        @Override
        public Object key() {
            return node.id();
        }

        @Override
        public String accessibleName() {
            return node.name();
        }

        @Override
        public Box render(ComputedStyle style, List<Box> boxes, Context context) {
            // Keep link offsets relative to the raster through semantics-only ancestors.
            return Box.of()
                    .style(style)
                    .size(Length.points(0), Length.points(0))
                    .position(Position.STATIC)
                    .presence(style.presence().pointerEvents(PointerEvents.NONE))
                    .children(boxes.toArray(Box[]::new));
        }
    }

    private record Link(Node node, LogicalRect bounds, List<Widget> children, Consumer<Node> activate)
            implements Widget.Leaf, Paints, Styled, Handles, Semantics {

        @Override
        public String cssType() {
            return "litehtml-link";
        }

        @Override
        public String id() {
            return node.id();
        }

        @Override
        public Object key() {
            return node.id();
        }

        @Override
        public Role role() {
            return Role.BUTTON;
        }

        @Override
        public String accessibleName() {
            return node.name();
        }

        @Override
        public boolean isFocusable() {
            return !node.regions().isEmpty();
        }

        @Override
        public void onKey(KeyEvent event) {
            if (event.kind() == KeyEvent.Kind.PRESSED && event.key() == Key.ENTER) {
                activate.accept(node);
                event.consume();
            }
        }

        @Override
        public Box render(ComputedStyle style, List<Box> boxes, Context context) {
            var decoration = style.decoration();
            var box = Box.of()
                    .style(style)
                    .decoration(decoration.outlineWidth(0))
                    .size(Length.points(bounds.width()), Length.points(bounds.height()))
                    .position(Position.ABSOLUTE)
                    .inset(new Insets(
                            Length.points(bounds.top()),
                            Length.UNDEFINED,
                            Length.UNDEFINED,
                            Length.points(bounds.left())))
                    .presence(style.presence().pointerEvents(PointerEvents.NONE))
                    .children(boxes.toArray(Box[]::new));
            var width = decoration.outlineWidth();
            if (width <= 0 || decoration.outlineColor() == 0) {
                return box;
            }
            return box.painting((frame, _) -> {
                for (var fragment : node.regions()) {
                    if (fragment.width() > width && fragment.height() > width) {
                        var outline = Path.rect(
                                fragment.left() - bounds.left() + width / 2,
                                fragment.top() - bounds.top() + width / 2,
                                fragment.width() - width,
                                fragment.height() - width);
                        frame.strokePath(outline, Stroke.of(width), decoration.outlineColor());
                    }
                }
            });
        }
    }

    private static LogicalRect bounds(List<LogicalRect> regions) {
        if (regions.isEmpty()) {
            return LogicalRect.of(0, 0, 0, 0);
        }
        var left = regions.stream().mapToDouble(LogicalRect::left).min().orElseThrow();
        var top = regions.stream().mapToDouble(LogicalRect::top).min().orElseThrow();
        var right = regions.stream().mapToDouble(LogicalRect::right).max().orElseThrow();
        var bottom = regions.stream().mapToDouble(LogicalRect::bottom).max().orElseThrow();
        return LogicalRect.of((float) left, (float) top, (float) (right - left), (float) (bottom - top));
    }
}
