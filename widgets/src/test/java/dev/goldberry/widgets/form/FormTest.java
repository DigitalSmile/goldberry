package dev.goldberry.widgets.form;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.bind.Property;
import dev.goldberry.css.Theme;
import dev.goldberry.input.PointerRouter;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.TestHost;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.select.Select;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.form.datepicker.DatePicker;
import dev.goldberry.widgets.form.field.Field;
import dev.goldberry.widgets.form.form.Form;
import dev.goldberry.widgets.form.form.FormController;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.panel.calendar.DateSelection;

/// The form's layout contract and its validation model.
///
/// What is worth testing here is **when** a field speaks. Whether a `Validator`
/// returns the right answer is [ValidatorTest]'s, and needs no widget at all; a
/// field is silent until the user has finished with it and live from then on, and
/// a form makes every field speak at once when it submits. Those three moments
/// are the whole design.
///
/// Focus is moved through a real [PointerRouter] rather than by calling the
/// widget, because "blur" here means `onFocusWithin` — and what that reports for
/// a field with two controls in it is exactly the thing worth pinning.
///
/// Read more: [`form`](https://goldberry.dev/docs/components/forms.html#form).
class FormTest {

    private final TestHost host = new TestHost();

    private ElementTree mounted(Widget root) {
        var tree = new ElementTree(root, host);
        render(tree);
        return tree;
    }

    private void render(ElementTree tree) {
        tree.flush();
        new WidgetRenderer(List.of(Controls.baseStylesheet(), Theme.NORD_DARK.load()), TestFont.get()).render(tree);
    }

    private PointerRouter routed(ElementTree tree) {
        var router = new PointerRouter();
        router.focusRoot(tree.root());
        return router;
    }

    private static Field required(String label, Property<String> value) {
        return new Field(label, List.of(TextInput.of(value, value::set)), true, null, Attributes.NONE);
    }

    // --- reading the tree the way a stylesheet does ----------------------------

    private static Element find(Element element, String type) {
        if (element.widget() instanceof Styled styled && styled.cssType().equals(type)) {
            return element;
        }
        for (var child : element.children()) {
            var found = find(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Element find(ElementTree tree, String type) {
        return find(tree.root(), type);
    }

    private static List<Element> findAll(Element element, String type, List<Element> into) {
        if (element.widget() instanceof Styled styled && styled.cssType().equals(type)) {
            into.add(element);
        }
        element.children().forEach(child -> findAll(child, type, into));
        return into;
    }

    /// Whether the `field` node matches `:invalid` — the pseudo-class a field
    /// exposes for its message, read off the node a stylesheet sees.
    private static boolean invalid(ElementTree tree) {
        return find(tree, "field").widget() instanceof Styled styled && styled.isInvalid();
    }

    @Test
    @DisplayName("a visited field updates its errors when its binding or validation changes")
    void revalidatesWhenTheFieldChanges() {
        var controller = new FormController();
        var blank = Property.of("");
        var filled = Property.of("Jane");
        var tree = new ElementTree(new Form(required("Name", blank)).controller(controller));
        assertFalse(controller.submit());
        assertFalse(controller.errors().isEmpty());

        tree.update(new Form(required("Name", filled)).controller(controller));
        assertTrue(controller.isValid());
        assertTrue(controller.errors().isEmpty());

        var rejected = required("Name", filled).validate(_ -> Validator.Result.invalid("Choose another name"));
        tree.update(new Form(rejected).controller(controller));
        assertFalse(controller.isValid());
        assertEquals(List.of("Choose another name"), controller.errors());

        tree.update(new Form(new Field("Name", new TextInput())).controller(controller));
        assertTrue(controller.isValid());
        assertTrue(controller.errors().isEmpty());
    }

    @Nested
    @DisplayName("when a field speaks")
    class Timing {

        @Test
        @DisplayName("a required field says nothing before anyone has been near it")
        void silentUntilVisited() {
            var name = Property.of("");
            var tree = mounted(required("Name", name));

            // Empty, required, and saying nothing — which is the difference
            // between a form that helps and one that shouts at a blank screen.
            assertFalse(invalid(tree));
        }

        @Test
        @DisplayName("it complains when the keyboard leaves it")
        void complainsOnBlur() {
            var name = Property.of("");
            var tree = mounted(required("Name", name));
            var router = routed(tree);

            router.focus(find(tree, "text-input"), true);
            router.focus(null, true);
            render(tree);

            assertTrue(invalid(tree));
        }

        @Test
        @DisplayName("once it has complained it forgives on the next keystroke")
        void livesAfterComplaining() {
            var name = Property.of("");
            var tree = mounted(required("Name", name));
            var router = routed(tree);
            router.focus(find(tree, "text-input"), true);
            router.focus(null, true);
            render(tree);
            assertTrue(invalid(tree));

            name.set("Jane");
            render(tree);

            // Not at the next blur: a field you have to leave and come back to
            // before it stops being red is a field that feels broken.
            assertFalse(invalid(tree));
        }

        @Test
        @DisplayName("moving between two controls in one field is not leaving it")
        void movingInsideIsNotBlur() {
            var first = Property.of("");
            var field = new Field(
                    "Range",
                    List.of(TextInput.of(first, first::set), new TextInput("", null)),
                    true,
                    null,
                    Attributes.NONE);
            var tree = mounted(field);
            var router = routed(tree);
            var inputs = findAll(tree.root(), "text-input", new ArrayList<>());

            router.focus(inputs.get(0), true);
            router.focus(inputs.get(1), true);
            render(tree);

            // `onFocusWithin` reports the subtree, so a field with two controls
            // behaves like a field with one — which is the whole reason blur is
            // defined that way.
            assertFalse(invalid(tree));
        }

        @Test
        @DisplayName("a field with no bound control validates nothing")
        void unboundIsLayoutOnly() {
            var tree = mounted(new Field("Name", List.of(new TextInput("", null)), true, null, Attributes.NONE));
            var router = routed(tree);

            router.focus(find(tree, "text-input"), true);
            router.focus(null, true);
            render(tree);

            // `field label="…"` around something unbound is a perfectly good way
            // to lay out a read-only row, and a toolkit that refused it would be
            // refusing a use it has no argument against.
            assertFalse(invalid(tree));
        }
    }

    @Nested
    @DisplayName("what a form does")
    class Submitting {

        private final FormController controller = new FormController();

        @Test
        @DisplayName("required dates and multiple choices need a selection before the application rule runs")
        void requiredSelections() {
            var date = Property.of(DateSelection.NONE);
            var choices = Property.of(List.<String>of());
            var picker = DatePicker.of(date, null, YearMonth.of(2026, 12));
            var select = new Select(new Option("Bree")).multiple(true).bound(choices);
            var form = new Form(
                            new Field("Date", picker).required(true),
                            new Field("Cities", select)
                                    .required(true)
                                    .validate(Validator.of("[Bree]"::equals, "Pick Bree")))
                    .controller(controller);
            var tree = new ElementTree(form);

            assertFalse(controller.submit());
            assertEquals(List.of(Field.REQUIRED_MESSAGE, Field.REQUIRED_MESSAGE), controller.errors());
            date.set(DateSelection.of(LocalDate.of(2026, 12, 12)));
            assertEquals(List.of(Field.REQUIRED_MESSAGE), controller.errors());
            choices.set(List.of("Bree"));
            assertTrue(controller.submit());
            choices.set(List.of());
            assertFalse(controller.isValid());
            assertEquals(List.of(Field.REQUIRED_MESSAGE), controller.errors());
            tree.unmount();
        }

        private Form twoFields(Property<String> name, Property<String> port, Runnable onSave) {
            return new Form(
                    List.of(required("Name", name), required("Port", port)), onSave, controller, Attributes.NONE);
        }

        @Test
        @DisplayName("a controller with no form yet does nothing and reports nothing wrong")
        void detachedIsInert() {
            var loose = new FormController();

            assertFalse(loose.isAttached());
            assertFalse(loose.submit());
            assertTrue(loose.isValid(), "or a Save button would disable itself on the first frame of every window");
            assertEquals(List.of(), loose.errors());
        }

        @Test
        @DisplayName("the fields find the form rather than the other way round")
        void fieldsRegister() {
            mounted(twoFields(Property.of(""), Property.of(""), null));

            assertTrue(controller.isAttached());
            assertEquals(2, controller.fieldCount());
        }

        @Test
        @DisplayName("a field nested in rows and columns still finds it")
        void findsThroughNesting() {
            var name = Property.of("");
            mounted(new Form(
                    List.of(new Column(
                            List.of(new Column(List.of(required("Name", name)), Attributes.NONE)), Attributes.NONE)),
                    null,
                    controller,
                    Attributes.NONE));

            // `findAncestorState` walks to the root, so how deep a document
            // nested its fields is not the form's problem.
            assertEquals(1, controller.fieldCount());
        }

        @Test
        @DisplayName("submitting refuses while anything is wrong, and lists all of it")
        void gatesOnValidity() {
            var saved = new boolean[1];
            var tree = mounted(twoFields(Property.of(""), Property.of(""), () -> saved[0] = true));

            var submitted = controller.submit();
            render(tree);

            assertFalse(submitted);
            assertFalse(saved[0]);
            // Every field, not just the first: a summary with one entry when two
            // things are wrong sends somebody round the form twice.
            assertEquals(List.of(Field.REQUIRED_MESSAGE, Field.REQUIRED_MESSAGE), controller.errors());
        }

        @Test
        @DisplayName("submitting makes an untouched field speak")
        void checksTheUnvisited() {
            var tree = mounted(twoFields(Property.of(""), Property.of(""), null));

            controller.submit();
            render(tree);

            // The one moment a field complains without having been left first.
            // Otherwise a form submits with an untouched required field empty.
            assertTrue(invalid(tree));
        }

        @Test
        @DisplayName("it runs the handler once everything passes")
        void submitsWhenValid() {
            var saved = new boolean[1];
            mounted(twoFields(Property.of("Jane"), Property.of("8080"), () -> saved[0] = true));

            assertTrue(controller.submit());
            assertTrue(saved[0]);
            assertEquals(List.of(), controller.errors());
        }

        @Test
        @DisplayName("asking whether it is valid reddens nothing")
        void isValidIsSilent() {
            var tree = mounted(twoFields(Property.of(""), Property.of(""), null));

            assertFalse(controller.isValid());
            render(tree);

            // A Save button asks this to decide whether it is available, and a
            // form that reddened itself to answer would redden before anyone had
            // typed a character.
            assertFalse(invalid(tree));
        }

        @Test
        @DisplayName("resetting forgets the complaints")
        void resets() {
            var tree = mounted(twoFields(Property.of(""), Property.of(""), null));
            controller.submit();
            render(tree);
            assertTrue(invalid(tree));

            controller.reset();
            render(tree);

            assertFalse(invalid(tree));
            assertEquals(List.of(), controller.errors());
        }

        @Test
        @DisplayName("a form going away leaves its controller inert")
        void detachesOnUnmount() {
            var tree = mounted(twoFields(Property.of(""), Property.of(""), null));

            tree.unmount();

            // A controller outlives its form — an application holds it — so one
            // still pointing at a dead tree would submit something nobody can
            // see.
            assertFalse(controller.isAttached());
            assertFalse(controller.submit());
        }
    }

    @Nested
    @DisplayName("clicking a label")
    class ClickToFocus {

        /// What a press on `target` focuses — the router's own rule, asked
        /// directly rather than by painting a frame and synthesizing a press.
        private void pressOn(PointerRouter router, Element target) {
            router.focusFromPress(target);
        }

        @Test
        @DisplayName("a press on the label focuses the control beside it")
        void labelFocusesTheControl() {
            var tree = mounted(required("Name", Property.of("")));
            var router = routed(tree);

            pressOn(router, find(tree, "field-label"));

            // A label is the control's *sibling*, so the router's walk up from
            // what was pressed cannot reach it — `delegatesFocus` is what makes
            // the walk turn round and go down.
            assertEquals(find(tree, "text-input"), router.focused());
        }

        @Test
        @DisplayName("a press on the control itself still focuses the control")
        void controlWins() {
            var tree = mounted(required("Name", Property.of("")));
            var router = routed(tree);

            pressOn(router, find(tree, "text-input"));

            assertEquals(find(tree, "text-input"), router.focused());
        }

        @Test
        @DisplayName("a field with nothing focusable in it focuses nothing")
        void nothingToDelegateTo() {
            var tree = mounted(new Field(
                    "Name", List.of(new dev.goldberry.widgets.text.Text("read only")), false, null, Attributes.NONE));
            var router = routed(tree);

            pressOn(router, find(tree, "field-label"));

            assertEquals(null, router.focused());
        }
    }

    /// What the Forms document names, and the shape an application uses: a
    /// `@Model` for the values, a [dev.goldberry.widgets.markup.Named]
    /// registry for the objects.
    @dev.goldberry.bind.Model
    public static final class PortModel {

        @dev.goldberry.bind.Bind("app.port")
        String port = "";
    }

    @Nested
    @DisplayName("markup")
    class Markup {

        private final PortModel model = new PortModel();
        private final FormController signup = new FormController();
        private final Validator<String> portRule =
                Validator.matching(java.util.regex.Pattern.compile("\\d+"), "Ports are numbers");

        /// An inflater over both: the model's `@Bind` values, and the objects the
        /// document names.
        ///
        /// Two registries because they hold two kinds of thing, and the binding
        /// machinery is what said so — it refuses a `final` `@Bind` field with
        /// "a value that cannot change is not something to subscribe to", which
        /// is exactly what a controller and a validator are.
        private dev.goldberry.kdl.KdlInflater<Widget> wired() {
            var named = dev.goldberry.widgets.markup.Named.strict()
                    .bind("app.form", signup)
                    .bind("app.port-rule", portRule);
            return Widgets.inflater(named, dev.goldberry.widgets.Icons.none(), model);
        }

        @Test
        @DisplayName("a document writes a form, its fields and their attributes")
        void inflates() {
            var widgets = Widgets.inflater().inflateAll(KdlParser.parse("""
                    form {
                        field label="Name" required=#true {
                            text-input placeholder="Jane Doe"
                        }
                    }
                    """));
            var form = (Form) widgets.getFirst();
            var field = (Field) form.children().getFirst();

            assertEquals("Name", field.label());
            assertTrue(field.required());
            assertEquals(1, field.children().size());
        }

        @Test
        @DisplayName("a document names a validator; it does not describe one")
        void namesAValidator() {
            var field = (Field) wired().inflateAll(KdlParser.parse("field label=\"Port\" validator=\"app.port-rule\""))
                    .getFirst();

            // Markup is data and a validator is a function, so a document says
            // *which* rule and not what the rule is — the same thing `press=`
            // does for an action.
            assertFalse(field.rule().check("nonsense").isValid());
            assertEquals("Ports are numbers", field.rule().check("nonsense").message());
            assertTrue(field.rule().check("8080").isValid());
        }

        @Test
        @DisplayName("a document names its form's controller too")
        void namesAController() {
            var form = wired().inflateAll(KdlParser.parse("""
                    form controller="app.form" {
                        field label="Port" required=#true { text-input bind="app.port" }
                    }
                    """)).getFirst();

            mounted(form);

            // Without this a document could declare a form and nothing could
            // ever submit it.
            assertTrue(signup.isAttached());
            assertEquals(1, signup.fieldCount());
            assertFalse(signup.submit(), "and it gates on the empty required field");
        }

        @Test
        @DisplayName("a named validator and a named required flag compose")
        void validatorComposesWithRequired() {
            var field = (Field) wired().inflateAll(
                            KdlParser.parse("field label=\"Port\" required=#true validator=\"app.port-rule\""))
                    .getFirst();

            // Required runs first, so an empty value reports "this is required"
            // rather than "that is not a number" — the more useful of two things
            // that are both true.
            assertEquals(Field.REQUIRED_MESSAGE, field.rule().check("").message());
            assertEquals("Ports are numbers", field.rule().check("x").message());
        }

        @Test
        @DisplayName("naming something of the wrong kind is refused where it is written")
        void refusesTheWrongKind() {
            // A form whose controller silently resolved to nothing would be a
            // form that cannot be submitted and says so nowhere.
            var thrown = org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> wired().inflateAll(KdlParser.parse("form controller=\"app.port-rule\"")));

            assertTrue(thrown.getMessage().contains("FormController"), thrown.getMessage());
        }

        @Test
        @DisplayName("an unknown name is refused by a strict registry")
        void refusesAnUnknownName() {
            // `controller="signip"` is a typo, and a form that silently cannot be
            // submitted is the hardest kind of bug to notice.
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> wired().inflateAll(KdlParser.parse("form controller=\"app.signip\"")));
        }

        @Test
        @DisplayName("required is still a flag, because it is the one rule that is data")
        void requiredIsAFlag() {
            var field = (Field) Widgets.inflater()
                    .inflateAll(KdlParser.parse("field label=\"Name\" required=#true"))
                    .getFirst();

            assertTrue(field.validator() == null);
            assertFalse(field.rule().check("").isValid());
        }

        @Test
        @DisplayName("the node a stylesheet sees is `field`, once")
        void oneNode() {
            var tree = mounted(required("Name", Property.of("")));

            // The stateful widget styles nothing, or every rule would apply
            // twice — `scroll`'s and `tabs`' arrangement.
            assertEquals("field", ((Styled) find(tree, "field").widget()).cssType());
            assertFalse(tree.root().widget() instanceof Styled);
        }
    }
}
