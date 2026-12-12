package dev.goldberry.example.model.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ShellModelTest {

    @Test
    void stepsFromHomeAndWrapsInTheSuppliedOrder() {
        var names = new ArrayList<>(List.of("second", "first"));
        var shell = new ShellModel("start", names);
        var actions = new ShellModel.Actions(shell);
        names.clear();

        actions.nextScreen();
        assertEquals("second", shell.screen());
        actions.previousScreen();
        assertEquals("first", shell.screen());
        actions.nextScreen();
        assertEquals("second", shell.screen());

        actions.pickScreen("start");
        actions.previousScreen();
        assertEquals("first", shell.screen());
        assertEquals(List.of("second", "first"), shell.recentScreens());
    }

    @Test
    void rejectsAnEmptyListOfScreens() {
        assertThrows(IllegalArgumentException.class, () -> new ShellModel("start", List.of()));
    }
}
