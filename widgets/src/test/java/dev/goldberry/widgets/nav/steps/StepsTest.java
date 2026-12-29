package dev.goldberry.widgets.nav.steps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Property;
import dev.goldberry.bind.registry.ActionRegistry;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.cascade.Transitions;
import dev.goldberry.css.value.CssLength;
import dev.goldberry.css.value.Transform;
import dev.goldberry.css.value.Transform.Function.Scale;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.kdl.KdlSyntaxException;
import dev.goldberry.layout.Align;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.nav.steps.parts.StepConnector;
import dev.goldberry.widgets.nav.steps.parts.StepMarker;

/// `steps` — where a process is, as a list.
///
/// The list is a composition, so what is asserted is read off the **built**
/// tree: which step is current, which connectors are filled, and which steps
/// take a press.
class StepsTest {

    private final List<Integer> pressed = new ArrayList<>();

    private static Element listNode(Steps steps) {
        return new ElementTree(steps).root().children().getFirst();
    }

    private static List<Widget> row(Steps steps) {
        return listNode(steps).children().stream().map(Element::widget).toList();
    }

    private static Steps three(int current) {
        return new Steps(current, new Step("Account", "Who you are"), new Step("Payment"), new Step("Review"));
    }

    private static List<String> words(List<Widget> row) {
        return row.stream()
                .map(widget -> switch (widget) {
                    case Step step -> step.label() + ":" + step.state().word();
                    case StepConnector connector -> connector.done() ? "==" : "--";
                    default -> widget.getClass().getSimpleName();
                })
                .toList();
    }

    @Nested
    @DisplayName("the row")
    class TheRow {

        @Test
        @DisplayName("a connector goes between every pair, and is filled behind a done step")
        void connectorsAreInterleaved() {
            assertEquals(
                    List.of("Account:done", "==", "Payment:current", "--", "Review:upcoming"), words(row(three(1))));
        }

        @Test
        @DisplayName("a vertical list says so with a class")
        void verticalIsAClass() {
            var vertical = listNode(three(0).direction(Steps.Direction.VERTICAL));
            var horizontal = listNode(three(0));

            assertTrue(vertical.classes().contains("vertical"));
            assertFalse(horizontal.classes().contains("vertical"));
        }

        @Test
        @DisplayName("a step is a marker beside its words")
        void aStepIsAMarkerAndABody() {
            var step = listNode(three(1)).children().get(2);
            var parts = step.children().stream().map(Element::type).toList();

            assertEquals(List.of("step-marker", "step-body"), parts);
            var body = step.children().get(1);
            assertEquals(
                    List.of("step-label"),
                    body.children().stream().map(Element::type).toList());
            var resolver = new StyleResolver(Controls.stylesheets(Theme.NORD_DARK));
            var label = ComputedStyle.of(resolver.resolve(body.children().getFirst()), CssLength.Context.DEFAULT);
            assertEquals(Align.CENTER, label.alignItems(), "centre the label vertically beside the disc");
        }

        @Test
        void enlargedLabelsMarkersAndConnectorsStayCentred() {
            RendererRequirement.enforce();
            var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get()).textScale(1.5);
            for (var direction : Steps.Direction.values()) {
                var markers = new ArrayList<LogicalRect>();
                var connectors = new ArrayList<LogicalRect>();
                var labels = new ArrayList<LogicalRect>();
                try (var render = RenderTree.create()) {
                    var root = renderer.render(new ElementTree(three(1).direction(direction)));
                    render.measure(root, new DisplayScale(1), 720, Float.NaN);
                    render.forEachPlacedBox(placed -> {
                        if (placed.box().owner() instanceof Element element) {
                            switch (element.type()) {
                                case "step-marker" -> markers.add(placed.layout());
                                case "step-label" -> labels.add(placed.layout());
                                case "step-connector" -> connectors.add(placed.layout());
                            }
                        }
                    });
                }
                assertEquals(3, markers.size());
                assertEquals(2, connectors.size());
                for (int i = 0; i < markers.size(); i++) {
                    var marker = markers.get(i);
                    var label = labels.get(i);
                    assertEquals(label.top() + label.height() / 2, marker.top() + marker.height() / 2, 0.5);
                    assertEquals(marker.width(), marker.height());
                }
                var marker = markers.getFirst();
                for (var connector : connectors) {
                    if (direction == Steps.Direction.VERTICAL) {
                        assertEquals(marker.left() + marker.width() / 2, connector.left() + connector.width() / 2, 0.5);
                    } else {
                        assertEquals(marker.top() + marker.height() / 2, connector.top() + connector.height() / 2, 0.5);
                    }
                }
            }
        }

        @Test
        @DisplayName("a description is a second line under the label")
        void aDescriptionIsASecondLine() {
            var step = listNode(three(0)).children().getFirst();
            var body = step.children().get(1);

            assertEquals(
                    List.of("step-label", "step-description"),
                    body.children().stream().map(Element::type).toList());
        }
    }

    /// The connector fill is a `transform: scaleX` base, read off the toolkit's
    /// own stylesheet. The fill is a child that is always there, so the only
    /// thing a step changing does is move its transform, and a transform is
    /// paint rather than layout.
    @Nested
    @DisplayName("the connector's fill")
    class TheFill {

        private static ComputedStyle fillOf(Steps steps, int connector) {
            var list = new ElementTree(steps).root().children().getFirst();
            var fill = list.children().get(connector).children().getFirst();
            assertEquals("step-connector-fill", fill.type());
            var resolver = new StyleResolver(Controls.stylesheets(Theme.NORD_DARK));
            return ComputedStyle.of(resolver.resolve(fill), CssLength.Context.DEFAULT);
        }

        @Test
        @DisplayName("every connector holds one fill, done or not")
        void theFillIsAlwaysThere() {
            var list = listNode(three(1));

            for (var connector : List.of(list.children().get(1), list.children().get(3))) {
                assertEquals(
                        List.of("step-connector-fill"),
                        connector.children().stream().map(Element::type).toList());
            }
        }

        @Test
        @DisplayName("a row's fill is scaled to nothing about its left edge until the step before is done")
        void aRowGrowsFromTheLeft() {
            var steps = three(1);
            var filled = fillOf(steps, 1).transform();
            var empty = fillOf(steps, 3).transform();

            assertEquals(List.of(new Scale(1, 1)), filled.functions());
            assertEquals(List.of(new Scale(0, 1)), empty.functions());
            assertEquals(new Transform.Origin(Transform.Length.ZERO, Transform.Length.HALF), empty.origin());
            var matrix = empty.matrix(100, 2);
            assertEquals(0, matrix.mapX(100, 1), 1e-9, "the far end is drawn at the near one: it grows from the left");
        }

        @Test
        @DisplayName("a column's fill grows down, about its top")
        void aColumnGrowsDown() {
            var steps = three(1).direction(Steps.Direction.VERTICAL);
            var filled = fillOf(steps, 1).transform();
            var empty = fillOf(steps, 3).transform();

            assertEquals(List.of(new Scale(1, 1)), filled.functions());
            assertEquals(List.of(new Scale(1, 0)), empty.functions());
            assertEquals(0, empty.matrix(2, 16).mapY(1, 16), 1e-9, "the bottom is drawn at the top");
        }

        @Test
        @DisplayName("what moves is the fill's transform")
        void theTransformIsWhatTransitions() {
            var fill = fillOf(three(1), 1);

            assertNotNull(fill.transitions().get(Transitions.Animatable.TRANSFORM));
        }
    }

    @Nested
    @DisplayName("where each step stands")
    class States {

        @Test
        @DisplayName("before is done, at is current, after is upcoming")
        void fromTheIndex() {
            var steps = row(three(1)).stream()
                    .filter(Step.class::isInstance)
                    .map(Step.class::cast)
                    .toList();

            assertEquals(StepState.DONE, steps.get(0).state());
            assertEquals(StepState.CURRENT, steps.get(1).state());
            assertEquals(StepState.UPCOMING, steps.get(2).state());
            assertTrue(steps.get(1).isChecked(), "the current step is :checked");
            assertTrue(steps.get(1).classes().contains("current"), "and its state is a class");
        }

        @Test
        @DisplayName("an index off the end is a process that has not started")
        void nothingCurrent() {
            var steps = row(three(-1)).stream()
                    .filter(Step.class::isInstance)
                    .map(Step.class::cast)
                    .toList();

            assertTrue(steps.stream().allMatch(step -> step.state() == StepState.UPCOMING));
        }

        @Test
        @DisplayName("error is the step's own word and overrides the index")
        void errorOverrides() {
            var list = new Steps(2, new Step("One"), new Step("Two").error(true), new Step("Three"));

            assertEquals(List.of("One:done", "==", "Two:error", "--", "Three:current"), words(row(list)));
        }

        @Test
        @DisplayName("a passed step that says it is not complete is incomplete, and its line is not filled")
        void passedButNotComplete() {
            var list = new Steps(
                    2, new Step("GitLab").complete(false), new Step("Grafana").complete(true), new Step("Kubernetes"));

            assertEquals(
                    List.of("GitLab:incomplete", "--", "Grafana:done", "==", "Kubernetes:current"), words(row(list)));
            assertFalse(((Step) row(list).getFirst()).isChecked(), "incomplete is not current");
        }

        @Test
        @DisplayName("a step ahead that says it is complete is done, and one that says not is upcoming")
        void completeAhead() {
            var list = new Steps(0, new Step("One"), new Step("Two").complete(true), new Step("Three").complete(false));

            assertEquals(List.of("One:current", "--", "Two:done", "==", "Three:upcoming"), words(row(list)));
        }

        @Test
        @DisplayName("the current step is current whatever it says about itself, and error still wins")
        void currentAndErrorWin() {
            var list = new Steps(1, new Step("One").error(true).complete(true), new Step("Two").complete(true));

            assertEquals(List.of("One:error", "--", "Two:current"), words(row(list)));
        }

        @Test
        @DisplayName("an incomplete step says so in its name and its marker's class")
        void incompleteIsReadOut() {
            var grafana = (Step) row(new Steps(1, new Step("Grafana").complete(false), new Step("Kubernetes")))
                    .getFirst();

            assertEquals("Grafana, step 1 of 2, incomplete", grafana.accessibleName());
            assertTrue(grafana.classes().contains("incomplete"));
            var marker = (StepMarker) grafana.children().getFirst();
            assertEquals(Set.of("incomplete"), marker.classes());
        }

        @Test
        @DisplayName("a bound number is the index")
        void boundIndex() {
            var current = Property.of(2);
            var list = three(0).bound(current);

            assertEquals(2, list.resolvedCurrent());
            assertEquals(StepState.CURRENT, ((Step) row(list).get(4)).state());
        }

        @Test
        @DisplayName("the accessible name carries the position and the state")
        void accessibleName() {
            var payment = (Step) row(three(1)).get(2);

            assertEquals("Payment, step 2 of 3, current", payment.accessibleName());
            assertEquals(Role.ROW, payment.role());
        }
    }

    @Nested
    @DisplayName("pressing")
    class Pressing {

        private Steps clickable() {
            return new Steps(
                            2,
                            new Step("Account").reachable(true),
                            new Step("Payment"),
                            new Step("Review").reachable(true))
                    .clickable(pressed::add);
        }

        @Test
        @DisplayName("a read-only list takes no focus and no press")
        void readOnly() {
            var steps = row(three(1)).stream()
                    .filter(Step.class::isInstance)
                    .map(Step.class::cast)
                    .toList();

            assertTrue(steps.stream().noneMatch(Step::isFocusable));
        }

        @Test
        @DisplayName("only a reachable step in a clickable list takes a press, and reports its index")
        void reachableOnly() {
            var steps = row(clickable()).stream()
                    .filter(Step.class::isInstance)
                    .map(Step.class::cast)
                    .toList();

            assertTrue(steps.get(0).isFocusable());
            assertFalse(steps.get(1).isFocusable(), "the application did not say Payment is reachable");
            assertTrue(steps.get(2).isFocusable());

            click(steps.get(0));
            click(steps.get(1));
            assertEquals(List.of(0), pressed);
        }

        @Test
        @DisplayName("Space and Enter press it too")
        void keyboard() {
            var account = (Step) row(clickable()).getFirst();

            account.onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.ENTER, Modifiers.NONE, false, null));
            account.onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.SPACE, Modifiers.NONE, false, null));
            account.onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.A, Modifiers.NONE, false, null));

            assertEquals(List.of(0, 0), pressed);
        }

        private static void click(Step step) {
            step.onPointer(new PointerEvent(
                    PointerEvent.Kind.CLICKED, 0, 0, PointerEvent.Button.PRIMARY, 1, new ElementTree(step).root()));
        }
    }

    @Nested
    @DisplayName("markup")
    class Markup {

        @Test
        @DisplayName("a list and its steps inflate with what the document may say")
        void inflates() {
            // A numeric change crosses the registry as the string a document
            // would have written, so the handler parses it.
            var actions = ActionRegistry.strict()
                    .bind("app.go-step", (String index) -> pressed.add((int) Double.parseDouble(index)));
            var list = (Steps)
                    Widgets.inflater(actions).inflateAll(KdlParser.parse("""
                            steps current=1 direction="vertical" clickable=#true change="app.go-step" id="p" {
                                step reachable=#true "Account" description="Who you are"
                                step error=#true "Payment"
                                step "Review"
                            }
                            """)).getFirst();

            assertEquals(1, list.current());
            assertEquals(Steps.Direction.VERTICAL, list.direction());
            assertTrue(list.clickable());
            assertEquals("p", list.attributes().id());
            assertEquals(List.of("Account:done", "==", "Payment:error", "--", "Review:upcoming"), words(row(list)));

            var account = (Step) row(list).getFirst();
            assertEquals("Who you are", account.description());
            click(account);
            assertEquals(List.of(0), pressed);
        }

        @Test
        @DisplayName("complete is a flag a document may write, and leaving it out leaves it to the position")
        void complete() {
            var list =
                    (Steps) Widgets.inflater().inflateAll(KdlParser.parse("""
                            steps current=2 {
                                step complete=#false "GitLab"
                                step "Grafana"
                                step complete=#true "Kubernetes"
                            }
                            """)).getFirst();
            var steps = list.rawSteps().stream().map(Step.class::cast).toList();

            assertEquals(Boolean.FALSE, steps.get(0).complete());
            assertNull(steps.get(1).complete());
            assertEquals(
                    List.of("GitLab:incomplete", "--", "Grafana:done", "==", "Kubernetes:current"), words(row(list)));
        }

        @Test
        @DisplayName("a document cannot write a step's state")
        void stateIsNotAnAttribute() {
            // A step's state is its list's to decide; nothing reads `current`,
            // so the inflater refuses it rather than dropping it.
            var refused = assertThrows(
                    KdlSyntaxException.class,
                    () -> Widgets.inflater().inflateAll(KdlParser.parse("step current=#true \"Home\"")));

            assertTrue(refused.getMessage().startsWith("step at 1:1 ignores current=#true"), refused.getMessage());
        }

        @Test
        @DisplayName("a step needs a word")
        void aStepNeedsALabel() {
            assertThrows(IllegalArgumentException.class, () -> new Step(""));
        }

        private static void click(Step step) {
            step.onPointer(new PointerEvent(
                    PointerEvent.Kind.CLICKED, 0, 0, PointerEvent.Button.PRIMARY, 1, new ElementTree(step).root()));
        }
    }
}
