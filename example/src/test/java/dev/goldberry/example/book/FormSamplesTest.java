package dev.goldberry.example.book;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.bind.Property;
import dev.goldberry.bind.registry.ActionRegistry;
import dev.goldberry.bind.registry.BindingRegistry;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widgets.Icons;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.form.field.Field;
import dev.goldberry.widgets.form.form.Form;
import dev.goldberry.widgets.form.form.FormController;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.markup.Named;
import dev.goldberry.widgets.markup.Wiring;

class FormSamplesTest {

    private static final Path ROOT = BookSamples.source().getParent().getParent();

    private static String sample(String start) {
        return Stream.of("docs/snapshot", "book/src")
                .map(dir -> ROOT.resolve(dir).resolve("components/forms.md"))
                .filter(Files::isRegularFile)
                .flatMap(page -> BookSamples.samples(page).stream())
                .map(BookSamples.Sample::text)
                .filter(text -> text.startsWith(start))
                .findFirst()
                .orElseThrow();
    }

    private final FormController controller = new FormController();
    private final Property<String> name = Property.of("");
    private final AtomicInteger submissions = new AtomicInteger();
    private final Runnable enlist = submissions::incrementAndGet;

    @Test
    void guideAndDictionaryExamplesCompileAndTheJavaFormValidates(@TempDir Path dir) throws Exception {
        var save = sample("public static Subscription saveWords");
        var source = ROOT.resolve("core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java");
        var javadoc = Files.readString(source).replace("\r\n", "\n").replace("/// ", "");
        assertTrue(javadoc.contains(save), "PersonalDictionary and the guide should show the same example");
        var file = Files.writeString(
                dir.resolve("Examples.java"), """
                import module java.base;

                import dev.goldberry.bind.Property;
                import dev.goldberry.bind.Subscription;
                import dev.goldberry.text.spell.SpellCheckers;
                import dev.goldberry.widgets.form.field.Field;
                import dev.goldberry.widgets.form.form.Form;
                import dev.goldberry.widgets.form.form.FormController;
                import dev.goldberry.widgets.form.textinput.TextFilter;
                import dev.goldberry.widgets.form.textinput.TextInput;

                public class Examples {
                    %s
                    %s
                }
                """.formatted(save, sample("public static Form signup")));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, file.toString()));
        try (var loader =
                new URLClassLoader(new URL[] {dir.toUri().toURL()}, getClass().getClassLoader())) {
            var signup = loader.loadClass("Examples")
                    .getMethod("signup", FormController.class, Property.class, Runnable.class);
            checkSubmission((Form) signup.invoke(null, controller, name, enlist));
        }
    }

    @Test
    void markupFormValidates() {
        var actions =
                ActionRegistry.strict().bind("signup.set-full-name", name::set).bind("signup.enlist", enlist);
        var bindings = BindingRegistry.strict().bind("signup.full-name", name);
        var named = Named.strict().bind("signup.form", controller);
        var inflater = Widgets.inflater(new Wiring(actions, Icons.none(), bindings, named));
        var nodes = KdlParser.parse(sample("form controller=\"signup.form\""));
        checkSubmission(assertInstanceOf(Form.class, inflater.inflateAll(nodes).getFirst()));
    }

    private void checkSubmission(Form form) {
        var tree = new ElementTree(form);
        try {
            assertFalse(controller.submit());
            assertEquals(1, controller.errors().size());
            assertEquals(0, submissions.get());
            var field = assertInstanceOf(Field.class, form.children().getFirst());
            var input = assertInstanceOf(TextInput.class, field.children().getFirst());
            input.onChange().accept("Peregrin Took");
            assertEquals("Peregrin Took", name.get());
            assertTrue(controller.submit());
            assertEquals(1, submissions.get());
        } finally {
            tree.unmount();
        }
    }
}
