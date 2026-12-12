package dev.goldberry.widgets.form.edit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.ListResourceBundle;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.i18n.Labels;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Shortcut;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.TestHost;
import dev.goldberry.widgets.form.textarea.TextArea;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.menu.Item;
import dev.goldberry.widgets.menu.Separator;

/// The stock text menu's rows and the permissions checked when a row is chosen.
@DisplayName("the stock text menu")
class TextMenuTest {

    /// A field whose answers are set by the test and whose commands are logged.
    private static final class Field implements TextCommands {
        boolean cut;
        boolean copy;
        boolean paste;
        boolean selectAll;
        final List<String> ran = new ArrayList<>();

        @Override
        public boolean canCut() {
            return cut;
        }

        @Override
        public boolean canCopy() {
            return copy;
        }

        @Override
        public boolean canPaste() {
            return paste;
        }

        @Override
        public boolean canSelectAll() {
            return selectAll;
        }

        @Override
        public boolean cut() {
            return ran.add("cut");
        }

        @Override
        public boolean copy() {
            return ran.add("copy");
        }

        @Override
        public boolean paste() {
            return ran.add("paste");
        }

        @Override
        public boolean selectAll() {
            return ran.add("select all");
        }
    }

    @AfterEach
    void english() {
        Labels.reset();
    }

    private static List<Item> items(TextCommands field) {
        return TextMenu.menu(field).children().stream()
                .filter(Item.class::isInstance)
                .map(Item.class::cast)
                .toList();
    }

    @Test
    @DisplayName("is Cut, Copy and Paste, a separator, and Select all, with the platform's accelerators")
    void rows() {
        var children = TextMenu.menu(new Field()).children();
        var items = items(new Field());

        assertAll(
                () -> assertEquals(5, children.size()),
                () -> assertInstanceOf(Separator.class, children.get(3)),
                () -> assertEquals(
                        List.of("Cut", "Copy", "Paste", "Select all"),
                        items.stream().map(Item::label).toList()),
                () -> assertEquals(
                        List.of(
                                Shortcut.primary(Key.X).toString(),
                                Shortcut.primary(Key.C).toString(),
                                Shortcut.primary(Key.V).toString(),
                                Shortcut.primary(Key.A).toString()),
                        items.stream().map(Item::accelerator).toList()));
    }

    @Test
    @DisplayName("disables each row whose command cannot run now")
    void disabledFollowsTheAnswers() {
        var field = new Field();
        field.copy = true;
        field.selectAll = true;

        assertEquals(
                List.of(true, false, true, false),
                items(field).stream().map(Item::disabled).toList(),
                "a read-only field with a selection: Copy and Select all only");
    }

    @Test
    @DisplayName("runs the field's own command for each row")
    void runsTheCommands() {
        var field = new Field();
        field.cut = true;
        field.copy = true;
        field.paste = true;
        field.selectAll = true;

        for (var item : items(field)) {
            var press = item.onPress();
            if (press != null) {
                press.run();
            }
        }

        assertEquals(List.of("cut", "copy", "paste", "select all"), field.ran);
    }

    @Test
    @DisplayName("Cut and Paste from an open menu respect a field that has become read-only")
    void lockedAfterOpening() {
        var changes = new ArrayList<String>();
        var input = new TextInput("abc", changes::add);
        var area = new TextArea("abc", changes::add);
        checkLocked(input, input.readOnly(true));
        checkLocked(area, area.readOnly(true));
        assertEquals(List.of(), changes);
    }

    private static void checkLocked(Widget editable, Widget locked) {
        var host = new TestHost();
        host.clipboard().text("other");
        var tree = new ElementTree(editable, host);
        var field = assertInstanceOf(TextCommands.class, tree.root().state().orElseThrow());
        assertTrue(field.selectAll());
        var rows = items(field);
        var cut = rows.getFirst();
        var paste = rows.get(2);
        assertFalse(cut.disabled());
        assertFalse(paste.disabled());

        tree.update(locked);
        tree.flush();
        cut.onPress().run();
        paste.onPress().run();
        assertEquals("other", host.clipboard().text());
        tree.unmount();
    }

    @Test
    @DisplayName("asks the field again every time the rows are built")
    void asksAgain() {
        var field = new Field();
        assertEquals(true, items(field).get(2).disabled());

        field.paste = true;

        assertEquals(false, items(field).get(2).disabled(), "a copy elsewhere enables Paste");
    }

    @Test
    @DisplayName("speaks the application's language once it is given the toolkit's words")
    void translated() {
        Labels.use(new ListResourceBundle() {
            @Override
            protected Object[][] getContents() {
                return new Object[][] {
                    {"goldberry.cut", "Вырезать"},
                    {"goldberry.copy", "Копировать"},
                    {"goldberry.paste", "Вставить"},
                    {"goldberry.selectAll", "Выделить всё"}
                };
            }
        });

        assertEquals(
                List.of("Вырезать", "Копировать", "Вставить", "Выделить всё"),
                items(new Field()).stream().map(Item::label).toList());
    }
}
