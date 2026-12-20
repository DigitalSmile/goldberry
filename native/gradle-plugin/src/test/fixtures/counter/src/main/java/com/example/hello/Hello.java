package com.example.hello;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.Application;
import dev.goldberry.Goldberry;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.text.Text;

/// Runs the counter from the application's packaged KDL and CSS.
public final class Hello implements Application {

    private final Counter counter = new Counter();
    private final Counter.Commands commands = new Counter.Commands(counter);
    private final Stylesheet styles = Stylesheet.resource(CascadeLayer.APPLICATION, Hello.class, "hello.css");

    @Override
    public String title() {
        return "Hello, Goldberry";
    }

    @Override
    public List<Object> models() {
        return List.of(counter, commands);
    }

    @Override
    public Widget root() {
        return Widgets.inflater(models().toArray())
                .inflate(KdlParser.resource(Hello.class, "hello.kdl").getFirst());
    }

    @Override
    public List<Stylesheet> stylesheets() {
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.add(styles);
        return sheets;
    }

    public static void main(String[] args) {
        var app = new Hello();
        if (List.of(args).contains("--smoke")) {
            if (!Hello.class.getModule().isNamed()) {
                throw new AssertionError("Expected the application to launch on the module path");
            }
            app.verifyCounter();
            System.out.println("Goldberry counter smoke passed");
            return;
        }
        Goldberry.launch(app, args);
    }

    void verifyCounter() {
        verifyCounter(0xff123456, "Pressed 1 time");
    }

    void verifyCounter(int background, String pressedLabel) {
        try (var session = Offscreen.of(320, 200).stylesheets(stylesheets()).session(root())) {
            if (session.frame().argb(2, 2) != background) {
                throw new AssertionError("The counter background from hello.css was not painted");
            }
            session.click("press");
            var count = (Text) session.byId("count").orElseThrow().widget();
            if (!pressedLabel.equals(count.resolved())) {
                throw new AssertionError("The button did not update the count: " + count.resolved());
            }
            session.click("reset");
            var reset = (Text) session.byId("count").orElseThrow().widget();
            if (!"Pressed 0 times".equals(reset.resolved())) {
                throw new AssertionError("Reset did not clear the count: " + reset.resolved());
            }
        }
    }
}
