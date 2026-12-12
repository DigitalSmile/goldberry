package com.example.hello;

import dev.goldberry.bind.Action;
import dev.goldberry.bind.Bind;
import dev.goldberry.bind.Model;
import dev.goldberry.bind.runtime.Actions;

/// Stores the presses and publishes the label and commands to markup.
@Model
public final class Counter {

    @Bind("counter.label")
    private String label = "Pressed 0 times";

    private int presses;

    /// The commands named by the two buttons in the counter.
    @Actions
    public record Commands(Counter counter) {

        @Action("counter.press")
        public void press() {
            counter.presses++;
            counter.label = "Pressed " + counter.presses + (counter.presses == 1 ? " time" : " times");
        }

        @Action("counter.reset")
        public void reset() {
            counter.presses = 0;
            counter.label = "Pressed 0 times";
        }
    }
}
