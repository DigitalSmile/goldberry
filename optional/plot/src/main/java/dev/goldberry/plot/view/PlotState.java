package dev.goldberry.plot.view;

import java.util.Objects;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.key.Key;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;

/// Tracks viewport and inspection for one mounted plot.
public final class PlotState<W extends Widget> extends State<W> {

    private static final PlotAxis EMPTY_AXIS = PlotAxis.fit(0, 0);
    private static final double ZOOM_STEP = 1.25;
    private static final double KEY_PAN = 0.1;
    private static final double DRAG_THRESHOLD = 3;

    private final Function<W, PlotView> describe;
    private final @Nullable Function<W, ?> dataKey;
    private @Nullable PlotView view;
    private PlotAxis x = EMPTY_AXIS;
    private PlotAxis y = EMPTY_AXIS;
    private Viewport viewport = Viewport.FIT;
    private @Nullable Geometry painted;
    private @Nullable Drag drag;
    private int selected = -1;
    private boolean pointerReading;
    private boolean dragged;

    private record Drag(Viewport viewport, double x, double y, double width, double height) {}

    /// Builds the immutable plot data once per widget description.
    public PlotState(Function<W, PlotView> describe) {
        this(describe, null);
    }

    /// Uses an application data key when readings also depend on presentation labels.
    public PlotState(Function<W, PlotView> describe, @Nullable Function<W, ?> dataKey) {
        this.describe = describe;
        this.dataKey = dataKey;
    }

    @Override
    protected void initState() {
        var first = describe.apply(widget());
        view = first;
        fit(first.data());
    }

    @Override
    protected void didUpdateWidget(W previous) {
        var next = describe.apply(widget());
        var changed = dataKey == null
                ? !next.data().equals(view().data())
                : !Objects.equals(dataKey.apply(previous), dataKey.apply(widget()));
        if (changed) {
            fit(next.data());
            viewport = Viewport.FIT;
            selected = -1;
            pointerReading = false;
            painted = null;
            drag = null;
        }
        view = next;
    }

    @Override
    public Widget build(BuildContext context) {
        return new PlotSurface(
                view(), viewport, x, y, selected, geometry -> painted = geometry, this::pointer, this::key);
    }

    private PlotView view() {
        return Objects.requireNonNull(view);
    }

    private void fit(PlotData data) {
        x = PlotAxis.fit(data.minX(), data.maxX());
        y = PlotAxis.fit(data.minY(), data.maxY());
    }

    private void pointer(PointerEvent event) {
        if (event.kind() == PointerEvent.Kind.CLICKED && dragged) {
            dragged = false;
            event.consume();
            return;
        }
        var geometry = painted;
        if (geometry == null) {
            return;
        }
        var local = event.content();
        switch (event.kind()) {
            case PRESSED -> {
                if (event.button() == PointerEvent.Button.PRIMARY) {
                    dragged = false;
                    drag = null;
                    if (geometry.contains(local.x(), local.y())) {
                        drag = new Drag(viewport, local.x(), local.y(), geometry.width(), geometry.height());
                        inspect(geometry, local.x(), local.y());
                    }
                }
            }
            case RELEASED -> {
                if (event.button() == PointerEvent.Button.PRIMARY) {
                    drag = null;
                }
            }
            case MOVED -> {
                if (Float.isNaN(event.pressX())) {
                    drag = null;
                }
                var active = drag;
                if (active == null) {
                    inspect(geometry, local.x(), local.y());
                } else if (Float.isFinite(local.x()) && Float.isFinite(local.y())) {
                    var dx = local.x() - active.x();
                    var dy = local.y() - active.y();
                    if (dragged || Math.hypot(dx, dy) >= DRAG_THRESHOLD) {
                        dragged = true;
                        move(active.viewport().pan(-dx / active.width(), dy / active.height()));
                        event.consume();
                    }
                }
            }
            case EXITED -> {
                if (pointerReading) {
                    select(-1, false);
                }
            }
            case WHEEL -> {
                if (event.modifiers().control() && Float.isFinite(event.deltaY()) && event.deltaY() != 0) {
                    zoomAt(event, geometry, Math.pow(ZOOM_STEP, -event.deltaY()));
                }
            }
            case PINCH -> {
                if (event.pinchPhase() == PointerEvent.PinchPhase.CHANGED) {
                    zoomAt(event, geometry, event.scale());
                }
            }
            default -> {}
        }
    }

    private void zoomAt(PointerEvent event, Geometry geometry, double factor) {
        var local = event.content();
        if (geometry.contains(local.x(), local.y())) {
            move(viewport.zoom(factor, geometry.fractionX(local.x()), geometry.fractionY(local.y())));
            event.consume();
        }
    }

    private void inspect(Geometry geometry, double px, double py) {
        var index = geometry.nearest(view().data().samples(), px, py);
        if (index >= 0 || pointerReading) {
            select(index, index >= 0);
        }
    }

    private void key(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED || view().data().isEmpty()) {
            return;
        }
        var modifiers = event.modifiers();
        if (modifiers.control() || modifiers.alt() || modifiers.meta()) {
            return;
        }
        var key = event.key();
        if (key == Key.EQUALS || key == Key.PLUS) {
            move(viewport.zoom(ZOOM_STEP, 0.5, 0.5));
        } else if (modifiers.shift()) {
            switch (key) {
                case LEFT -> move(viewport.pan(-KEY_PAN, 0));
                case RIGHT -> move(viewport.pan(KEY_PAN, 0));
                case UP -> move(viewport.pan(0, KEY_PAN));
                case DOWN -> move(viewport.pan(0, -KEY_PAN));
                default -> {
                    return;
                }
            }
        } else {
            switch (key) {
                case MINUS -> move(viewport.zoom(1 / ZOOM_STEP, 0.5, 0.5));
                case DIGIT_0 -> move(Viewport.FIT);
                default -> {
                    if (!inspectKey(key)) {
                        return;
                    }
                }
            }
        }
        event.consume();
    }

    private boolean inspectKey(Key key) {
        var last = view().data().samples().size() - 1;
        if (last < 0) {
            return false;
        }
        int next;
        switch (key) {
            case LEFT -> next = selected < 0 ? last : Math.max(0, selected - 1);
            case RIGHT -> next = Math.min(last, selected + 1);
            case HOME -> next = 0;
            case END -> next = last;
            case ESCAPE -> {
                if (selected < 0) {
                    return false;
                }
                next = -1;
            }
            default -> {
                return false;
            }
        }
        select(next, false);
        return true;
    }

    private void move(Viewport next) {
        if (!next.equals(viewport)) {
            pointerReading = false;
            setState(() -> {
                viewport = next;
                selected = -1;
            });
        }
    }

    private void select(int next, boolean fromPointer) {
        pointerReading = fromPointer;
        if (selected != next) {
            setState(() -> {
                selected = next;
                if (next >= 0 && !fromPointer) {
                    var sample = view().data().samples().get(next);
                    viewport = viewport.reveal(
                            x.map(0, 1).at(sample.x()), y.map(0, 1).at(sample.y()));
                }
            });
        }
    }
}
