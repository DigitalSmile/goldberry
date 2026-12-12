package dev.goldberry.widgets.form.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.input.PointerRouter;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.TestHost;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.form.codeinput.CodeInput;
import dev.goldberry.widgets.form.richinput.RichInput;
import dev.goldberry.widgets.form.textarea.TextArea;
import dev.goldberry.widgets.form.textinput.TextInput;

class TextInputRoutingTest {

    @Test
    void movingBetweenEditorsKeepsTheInputMethodActiveUntilUnmount() {
        var switches = new ArrayList<Boolean>();
        var host = new TestHost() {
            @Override
            public void textInput(boolean active) {
                super.textInput(active);
                switches.add(active);
            }
        };
        var editors =
                new Column(List.of(new TextInput(), new RichInput(), new TextArea(), new CodeInput()), Attributes.NONE);
        var tree = new ElementTree(editors, host);
        var router = new PointerRouter();
        router.focusRoot(tree.root());
        router.onTextInputChange(host::textInput);

        for (var editor : tree.root().children()) {
            router.focus(editor.children().getFirst(), true);
            tree.flush();
            router.refocus();
            assertTrue(router.textInputActive());
            assertTrue(host.isTextInputActive());
        }
        tree.unmount();
        router.refocus();
        assertFalse(host.isTextInputActive());
        assertEquals(List.of(false, true, false), switches);
    }
}
